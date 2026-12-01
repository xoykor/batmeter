package com.xoykor.batmeter.engine

import com.xoykor.batmeter.model.BatterySample
import com.xoykor.batmeter.model.BatterySessionRecord
import com.xoykor.batmeter.model.HealthEstimate
import com.xoykor.batmeter.model.ResistanceSample
import com.xoykor.batmeter.model.SessionType
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

object BatteryMathEngine {

    /**
     * Normaliza leituras de BATTERY_PROPERTY_CURRENT_NOW / CURRENT_AVERAGE para mA.
     * - Padrão AOSP retorna µA (+ carregando, - descarregando).
     * - Alguns drivers OEM antigos retornam mA direto; detecta sem confundir standby de 8 mA (8000 µA) com 8000 mA.
     */
    fun normalizeCurrentMa(
        rawValue: Int,
        isCharging: Boolean,
        levelPct: Int,
        knownIsMicroAmps: Boolean?
    ): Pair<Float, Boolean?> {
        if (rawValue == Int.MIN_VALUE || rawValue == 0) {
            return 0f to knownIsMicroAmps
        }
        val absRaw = abs(rawValue)
        val detectedScale = when {
            absRaw > 15_000 -> true
            knownIsMicroAmps != null -> knownIsMicroAmps
            // Só trava em escala mA pura se estiver carregando forte (<85%) com valor típico de carregador em mA (200..6000)
            isCharging && levelPct in 1..85 && absRaw in 200..6_000 -> false
            else -> null // Assume µA temporariamente até observar uma corrente maior
        }

        val magnitudeAdjusted = if (detectedScale == false) {
            rawValue.toFloat()
        } else {
            rawValue / 1000f
        }

        // Garante coerência básica de sinal quando o driver inverte convenção AOSP
        val signedMa = when {
            isCharging && magnitudeAdjusted < -80f -> abs(magnitudeAdjusted)
            !isCharging && magnitudeAdjusted > 80f -> -magnitudeAdjusted
            else -> magnitudeAdjusted
        }
        return signedMa to detectedScale
    }

    /**
     * Calcula o peso estatístico da sessão parcial considerando:
     * - Amplitude Δ% quadrática (sessões maiores diluem o ruído residual de ±0.5%)
     * - Região de carga linear vs saturação CV (>94%)
     * - Qualidade térmica (15..38 °C é ideal)
     * - Densidade de amostragem temporal
     * - Decaimento temporal exponencial para acompanhar envelhecimento real
     */
    fun computeSessionWeight(
        type: SessionType,
        startPct: Int,
        endPct: Int,
        avgTempC: Float,
        medianDtSec: Float,
        ageDays: Double,
        isCleanLinearWindow: Boolean
    ): Pair<Double, String> {
        val delta = abs(endPct - startPct).coerceAtLeast(1)
        val spanFactor = (delta / 20.0).pow(2.0).coerceAtLeast(0.10)

        val rangeFactor = when {
            type == SessionType.CHARGE && endPct <= 94 && isCleanLinearWindow -> 1.0
            type == SessionType.CHARGE && endPct <= 95 -> 0.90
            type == SessionType.CHARGE && startPct >= 85 -> 0.35 // Apenas topo CV curto
            type == SessionType.CHARGE -> 0.65
            else -> 0.55 // Descarga via contador HW tem peso menor que carga controlada
        }

        val tempFactor = when {
            avgTempC in 15f..38f -> 1.0
            avgTempC in 10f..42f -> 0.75
            else -> 0.45
        }

        val samplingFactor = when {
            type == SessionType.DISCHARGE -> 0.85
            medianDtSec <= 10f -> 1.0
            medianDtSec <= 35f -> 0.75
            else -> 0.45
        }

        val recencyFactor = exp(-0.012 * ageDays.coerceAtLeast(0.0)).coerceIn(0.20, 1.0)
        val totalWeight = spanFactor * rangeFactor * tempFactor * samplingFactor * recencyFactor

        val qualityLabel = when {
            delta >= 30 && rangeFactor >= 0.90 && samplingFactor >= 0.95 -> "Alta"
            delta >= 15 && samplingFactor >= 0.70 -> "Média"
            else -> "Baixa"
        }

        return totalWeight to qualityLabel
    }

    /**
     * Estima capacidade real, saúde (%), erro ±mAh e nível de confiança acumulado
     * a partir de sessões parciais acumuladas, com rejeição de outliers via MAD.
     */
    fun estimateHealth(
        sessions: List<BatterySessionRecord>,
        nominalMah: Int,
        resistanceSamples: List<ResistanceSample>,
        activeAccumulatedDeltaPct: Int,
        nowMs: Long
    ): HealthEstimate {
        val minSane = nominalMah * 0.25
        val maxSane = nominalMah * 1.35

        val valid = sessions.filter {
            it.deltaPct >= 8 &&
                it.impliedCapacityMah in minSane..maxSane &&
                it.weight > 0.0
        }

        val medianMohm = computeMedianResistance(resistanceSamples)
        val resistanceStatus = classifyResistance(medianMohm, nominalMah)

        if (valid.isEmpty()) {
            val teaserProgress = (activeAccumulatedDeltaPct * 2).coerceIn(0, 14)
            return HealthEstimate(
                estimatedCapacityMah = null,
                healthPercent = null,
                uncertaintyMah = null,
                confidencePercent = teaserProgress,
                confidenceLabel = if (activeAccumulatedDeltaPct > 0) {
                    "Coletando 1ª sessão (${activeAccumulatedDeltaPct}%)"
                } else {
                    "Aguardando 1ª sessão parcial (≥ 8%)"
                },
                effectiveCycles = activeAccumulatedDeltaPct / 100.0,
                usedSessionCount = 0,
                medianResistanceMohm = medianMohm,
                resistanceStatus = resistanceStatus
            )
        }

        // Recalcula pesos atualizados pelo tempo decorrido até agora
        val weightedItems = valid.map { rec ->
            val ageDays = max(0.0, (nowMs - rec.endTimeMs) / 86_400_000.0)
            val (w, _) = computeSessionWeight(
                type = rec.type,
                startPct = rec.startPct,
                endPct = rec.endPct,
                avgTempC = rec.avgTempC,
                medianDtSec = rec.medianDtSec,
                ageDays = ageDays,
                isCleanLinearWindow = rec.isCleanLinearWindow
            )
            rec.impliedCapacityMah to w
        }

        val wMedian = weightedMedian(weightedItems)

        // Filtro robusto de outliers (Huber/Tukey) quando há >= 4 sessões
        val robustItems = if (weightedItems.size >= 4) {
            val deviations = weightedItems.map { abs(it.first - wMedian) to it.second }
            val wMad = weightedMedian(deviations).coerceAtLeast(nominalMah * 0.015)
            weightedItems.map { (cap, w) ->
                val z = abs(cap - wMedian) / (1.4826 * wMad)
                val robustScale = when {
                    z <= 2.2 -> 1.0
                    z >= 4.0 -> 0.05
                    else -> {
                        val u = (z - 2.2) / 1.8
                        (1.0 - u * u).pow(2.0).coerceAtLeast(0.05)
                    }
                }
                cap to (w * robustScale)
            }
        } else {
            weightedItems
        }

        val sumW = robustItems.sumOf { it.second }.coerceAtLeast(1e-6)
        val weightedMean = robustItems.sumOf { it.first * it.second } / sumW

        // Cobertura efetiva em ciclos completos equivalentes (Δ% ponderado pela qualidade)
        val effectiveCycles = valid.sumOf { rec ->
            val q = if (rec.qualityLabel == "Alta") 1.0 else if (rec.qualityLabel == "Média") 0.75 else 0.45
            (rec.deltaPct / 100.0) * q
        } + (activeAccumulatedDeltaPct / 100.0) * 0.3

        // Erro padrão ponderado com piso realista quando há poucas amostras
        val sumW2 = robustItems.sumOf { it.second * it.second }
        val neff = ((sumW * sumW) / sumW2.coerceAtLeast(1e-9)).coerceAtLeast(1.0)
        val weightedVar = robustItems.sumOf { it.second * (it.first - weightedMean).pow(2.0) } / sumW
        val empiricalSe = sqrt(weightedVar / neff)
        val modelFloorSe = nominalMah * (0.035 / sqrt(effectiveCycles.coerceAtLeast(0.15) + 0.35))
        val combinedSe = max(empiricalSe, modelFloorSe)
        val uncertaintyMah = (1.64 * combinedSe).roundToInt().coerceIn(25, (nominalMah * 0.18).roundToInt())

        // Confiança combinada (0..99%): cresce conforme ciclos parciais acumulam e SE cai
        val cycleScore = 1.0 - exp(-0.90 * effectiveCycles)
        val consistencyScore = (1.0 - (uncertaintyMah.toDouble() / (nominalMah * 0.12))).coerceIn(0.2, 1.0)
        val rawConf = (cycleScore * 0.78 + consistencyScore * 0.22) * 100.0
        val confidencePct = rawConf.roundToInt().coerceIn(15, 99)

        val confidenceLabel = when {
            confidencePct >= 88 -> "Precisão Muito Alta"
            confidencePct >= 70 -> "Precisão Alta"
            confidencePct >= 45 -> "Precisão Média (aprendendo)"
            else -> "Calibração Inicial (use normalmente)"
        }

        val estMah = weightedMean.roundToInt()
        val healthPct = ((estMah.toDouble() / nominalMah.toDouble()) * 100.0)
            .toFloat()
            .coerceIn(10f, 115f)

        return HealthEstimate(
            estimatedCapacityMah = estMah,
            healthPercent = healthPct,
            uncertaintyMah = uncertaintyMah,
            confidencePercent = confidencePct,
            confidenceLabel = confidenceLabel,
            effectiveCycles = effectiveCycles,
            usedSessionCount = valid.size,
            medianResistanceMohm = medianMohm,
            resistanceStatus = resistanceStatus
        )
    }

    /**
     * Calcula resistência interna (mΩ) a partir de um degrau rápido de corrente (>= 350 mA em <= 8s).
     */
    fun computeResistanceStep(prev: BatterySample, curr: BatterySample): ResistanceSample? {
        val dt = curr.elapsedTimeMs - prev.elapsedTimeMs
        if (dt !in 100L..8_000L) return null
        val dI = abs(curr.currentMa - prev.currentMa)
        if (dI < 350f) return null
        val dV = abs(curr.voltageMv - prev.voltageMv)
        if (dV <= 5) return null
        val mohm = (dV.toFloat() / dI) * 1000f
        if (mohm !in 15f..700f) return null
        return ResistanceSample(
            timestampMs = curr.wallTimeMs,
            resistanceMohm = mohm,
            deltaCurrentMa = curr.currentMa - prev.currentMa,
            deltaVoltageMv = curr.voltageMv - prev.voltageMv,
            levelPct = curr.levelPct,
            tempCelsius = curr.tempCelsius
        )
    }

    private fun computeMedianResistance(samples: List<ResistanceSample>): Int? {
        if (samples.isEmpty()) return null
        val sorted = samples.map { it.resistanceMohm }.sorted()
        val mid = sorted.size / 2
        val med = if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2f
        } else {
            sorted[mid]
        }
        return med.roundToInt()
    }

    private fun classifyResistance(mohm: Int?, nominalMah: Int): String {
        if (mohm == null) return "Aguardando variação de carga"
        // Células de ~5000 mAh têm Ri ligeiramente menor que células de 3000 mAh
        val refScale = (5000f / nominalMah.coerceIn(2000, 7000)).coerceIn(0.75f, 1.5f)
        val norm = mohm / refScale
        return when {
            norm < 165f -> "Saudável ($mohm mΩ)"
            norm < 260f -> "Moderada ($mohm mΩ)"
            else -> "Elevada / Envelhecida ($mohm mΩ)"
        }
    }

    private fun weightedMedian(items: List<Pair<Double, Double>>): Double {
        if (items.isEmpty()) return 0.0
        val sorted = items.sortedBy { it.first }
        val halfWeight = sorted.sumOf { it.second } / 2.0
        var cum = 0.0
        for ((value, w) in sorted) {
            cum += w
            if (cum >= halfWeight) return value
        }
        return sorted.last().first
    }
}
