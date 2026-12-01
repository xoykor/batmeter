package com.xoykor.batmeter.engine

import com.xoykor.batmeter.model.ActiveSessionState
import com.xoykor.batmeter.model.BatterySample
import com.xoykor.batmeter.model.BatterySessionRecord
import com.xoykor.batmeter.model.MeasurementMethod
import com.xoykor.batmeter.model.SessionType
import kotlin.math.abs

/**
 * Máquina de estados que transforma amostras brutas contínuas em sessões parciais
 * alinhadas às transições exatas de porcentagem inteira (eliminando erro de quantização no início/fim).
 */
class ActiveSessionTracker(
    private val nominalMahProvider: () -> Int,
    private val onSessionCommitted: (BatterySessionRecord) -> Unit
) {
    private var lastSample: BatterySample? = null

    private var currentType: SessionType? = null
    private var initialPct: Int = 0
    private var waitingFirstTick: Boolean = false

    private var anchorPct: Int = 0
    private var anchorTimeMs: Long = 0L
    private var anchorElapsedMs: Long = 0L
    private var anchorCounterUah: Long = 0L

    private var integratedMah: Double = 0.0
    private var prevSampleForInt: BatterySample? = null
    private var dtListSec = mutableListOf<Float>()
    private var tempSum = 0.0
    private var currentSum = 0.0
    private var sampleCount = 0

    // Snapshot da janela linear CC (até 93% antes da saturação CV)
    private var linearCheckpointPct: Int = -1
    private var linearCheckpointTimeMs: Long = 0L
    private var linearCheckpointMah: Double = 0.0
    private var linearCheckpointCounterMah: Double? = null
    private var linearCheckpointAvgTemp: Float = 25f
    private var linearCheckpointAvgCurrent: Float = 0f
    private var linearCheckpointCount: Int = 0
    private var linearCheckpointMedianDt: Float = 5f

    fun onSample(sample: BatterySample): ActiveSessionState {
        val sampleType = if (sample.isCharging) SessionType.CHARGE else SessionType.DISCHARGE
        val existingType = currentType

        if (existingType == null) {
            beginTracking(sampleType, sample)
            lastSample = sample
            return snapshot(sample)
        }

        if (sampleType != existingType) {
            // Mudou de carga -> descarga ou vice-versa: finaliza sessão anterior se válida
            finalizeIfValid(lastSample ?: sample)
            beginTracking(sampleType, sample)
            lastSample = sample
            return snapshot(sample)
        }

        if (waitingFirstTick) {
            val tickedForward = if (existingType == SessionType.CHARGE) {
                sample.levelPct > initialPct
            } else {
                sample.levelPct < initialPct
            }
            if (tickedForward) {
                // Travou exatamente na borda inteira de transição (zero viés fracionário!)
                waitingFirstTick = false
                anchorPct = sample.levelPct
                anchorTimeMs = sample.wallTimeMs
                anchorElapsedMs = sample.elapsedTimeMs
                anchorCounterUah = sample.counterUah
                integratedMah = 0.0
                prevSampleForInt = sample
                dtListSec.clear()
                tempSum = sample.tempCelsius.toDouble()
                currentSum = abs(sample.currentMa).toDouble()
                sampleCount = 1
                clearLinearCheckpoint()
            }
            lastSample = sample
            return snapshot(sample)
        }

        // Já estamos medindo dentro da janela limpa ancorada em borda de %
        val prev = prevSampleForInt ?: sample
        val dtSec = ((sample.elapsedTimeMs - prev.elapsedTimeMs) / 1000.0).coerceAtLeast(0.0)
        if (dtSec in 0.1..1800.0) {
            val avgMa = ((abs(prev.currentMa) + abs(sample.currentMa)) / 2.0)
            integratedMah += avgMa * (dtSec / 3600.0)
            dtListSec += dtSec.toFloat()
        }
        prevSampleForInt = sample
        tempSum += sample.tempCelsius
        currentSum += abs(sample.currentMa)
        sampleCount++

        // Quando carregando e cruzando 91%..93% com >= 8% acumulados, salva checkpoint da janela CC linear
        val currentDelta = abs(sample.levelPct - anchorPct)
        if (existingType == SessionType.CHARGE &&
            sample.levelPct in 91..93 &&
            currentDelta >= 8 &&
            linearCheckpointPct < sample.levelPct
        ) {
            linearCheckpointPct = sample.levelPct
            linearCheckpointTimeMs = sample.wallTimeMs
            linearCheckpointMah = integratedMah
            linearCheckpointCounterMah = validCounterDelta(anchorCounterUah, sample.counterUah)
            linearCheckpointAvgTemp = (tempSum / sampleCount.coerceAtLeast(1)).toFloat()
            linearCheckpointAvgCurrent = (currentSum / sampleCount.coerceAtLeast(1)).toFloat()
            linearCheckpointCount = sampleCount
            linearCheckpointMedianDt = medianFloat(dtListSec)
        }

        lastSample = sample
        return snapshot(sample)
    }

    fun flushCurrentSession(): BatterySessionRecord? {
        val sample = lastSample ?: return null
        val committed = finalizeIfValid(sample)
        if (committed != null) {
            beginTracking(if (sample.isCharging) SessionType.CHARGE else SessionType.DISCHARGE, sample)
        }
        return committed
    }

    fun reset() {
        lastSample = null
        currentType = null
        waitingFirstTick = false
        clearLinearCheckpoint()
    }

    private fun beginTracking(type: SessionType, sample: BatterySample) {
        currentType = type
        initialPct = sample.levelPct
        waitingFirstTick = true
        anchorPct = sample.levelPct
        anchorTimeMs = sample.wallTimeMs
        anchorElapsedMs = sample.elapsedTimeMs
        anchorCounterUah = sample.counterUah
        integratedMah = 0.0
        prevSampleForInt = null
        dtListSec.clear()
        tempSum = 0.0
        currentSum = 0.0
        sampleCount = 0
        clearLinearCheckpoint()
    }

    private fun clearLinearCheckpoint() {
        linearCheckpointPct = -1
        linearCheckpointTimeMs = 0L
        linearCheckpointMah = 0.0
        linearCheckpointCounterMah = null
        linearCheckpointCount = 0
    }

    private fun finalizeIfValid(endSample: BatterySample): BatterySessionRecord? {
        val type = currentType ?: return null
        if (waitingFirstTick) return null

        val useLinearCheckpoint = type == SessionType.CHARGE &&
            endSample.levelPct >= 96 &&
            linearCheckpointPct in 91..93 &&
            (linearCheckpointPct - anchorPct) >= 8

        val finalEndPct = if (useLinearCheckpoint) linearCheckpointPct else endSample.levelPct
        val finalEndTime = if (useLinearCheckpoint) linearCheckpointTimeMs else endSample.wallTimeMs
        val deltaPct = if (type == SessionType.CHARGE) {
            finalEndPct - anchorPct
        } else {
            anchorPct - finalEndPct
        }

        if (deltaPct < 8) return null
        val durationMs = finalEndTime - anchorTimeMs
        if (durationMs < 120_000L) return null // Ignora glitches < 2 min

        val finalIntMah = if (useLinearCheckpoint) linearCheckpointMah else integratedMah
        val finalCounterMah = if (useLinearCheckpoint) {
            linearCheckpointCounterMah
        } else {
            validCounterDelta(anchorCounterUah, endSample.counterUah)
        }
        val avgTemp = if (useLinearCheckpoint) {
            linearCheckpointAvgTemp
        } else {
            (tempSum / sampleCount.coerceAtLeast(1)).toFloat()
        }
        val avgCurr = if (useLinearCheckpoint) {
            linearCheckpointAvgCurrent
        } else {
            (currentSum / sampleCount.coerceAtLeast(1)).toFloat()
        }
        val count = if (useLinearCheckpoint) linearCheckpointCount else sampleCount
        val medDt = if (useLinearCheckpoint) linearCheckpointMedianDt else medianFloat(dtListSec)

        // Escolhe o método mais confiável para esta sessão:
        // - Carga ativa com amostragem densa (medDt <= 30s) -> Integração Coulomb I*dt (independente do fuel gauge!)
        // - Descarga passiva -> usa delta do Contador de Hardware apenas se válido e não trivialmente espelhado
        val nominal = nominalMahProvider()
        val (chosenQ, method) = when {
            type == SessionType.CHARGE && finalIntMah > 20.0 && medDt <= 180f -> {
                finalIntMah to MeasurementMethod.COULOMB_CURRENT
            }
            finalCounterMah != null && finalCounterMah > 30.0 -> {
                finalCounterMah to MeasurementMethod.HARDWARE_COUNTER
            }
            type == SessionType.CHARGE && finalIntMah > 20.0 -> {
                finalIntMah to MeasurementMethod.COULOMB_CURRENT
            }
            else -> return null
        }

        val implied = (chosenQ / (deltaPct / 100.0))
        if (implied !in (nominal * 0.25)..(nominal * 1.35)) {
            return null
        }

        val isCleanLinear = type == SessionType.CHARGE && finalEndPct <= 95
        val (weight, qualityLabel) = BatteryMathEngine.computeSessionWeight(
            type = type,
            startPct = anchorPct,
            endPct = finalEndPct,
            avgTempC = avgTemp,
            medianDtSec = medDt,
            ageDays = 0.0,
            isCleanLinearWindow = isCleanLinear
        )

        val record = BatterySessionRecord(
            type = type,
            startTimeMs = anchorTimeMs,
            endTimeMs = finalEndTime,
            startPct = anchorPct,
            endPct = finalEndPct,
            deltaPct = deltaPct,
            integratedMah = finalIntMah,
            counterDeltaMah = finalCounterMah,
            impliedCapacityMah = implied,
            method = method,
            weight = weight,
            qualityLabel = qualityLabel,
            avgTempC = avgTemp,
            avgCurrentMa = avgCurr,
            sampleCount = count,
            medianDtSec = medDt,
            isCleanLinearWindow = isCleanLinear
        )
        onSessionCommitted(record)
        return record
    }

    private fun snapshot(sample: BatterySample): ActiveSessionState {
        val type = currentType ?: SessionType.CHARGE
        val delta = if (waitingFirstTick) {
            0
        } else if (type == SessionType.CHARGE) {
            (sample.levelPct - anchorPct).coerceAtLeast(0)
        } else {
            (anchorPct - sample.levelPct).coerceAtLeast(0)
        }
        val counterDelta = if (waitingFirstTick) null else validCounterDelta(anchorCounterUah, sample.counterUah)
        val liveQ = when {
            type == SessionType.CHARGE && integratedMah > 10.0 -> integratedMah
            counterDelta != null && counterDelta > 10.0 -> counterDelta
            else -> null
        }
        val liveImplied = if (delta >= 3 && liveQ != null) {
            (liveQ / (delta / 100.0)).toInt().coerceIn(500, 12000)
        } else {
            null
        }
        return ActiveSessionState(
            isTracking = true,
            type = type,
            waitingFirstTick = waitingFirstTick,
            initialPct = initialPct,
            anchorPct = anchorPct,
            currentPct = sample.levelPct,
            startTimeMs = if (waitingFirstTick) sample.wallTimeMs else anchorTimeMs,
            accumulatedMah = integratedMah,
            counterDeltaMah = counterDelta,
            liveImpliedCapacityMah = liveImplied,
            sampleCount = sampleCount,
            hasLockedLinearWindow = linearCheckpointPct >= 92
        )
    }

    private fun validCounterDelta(startUah: Long, endUah: Long): Double? {
        if (startUah <= 50_000L || endUah <= 50_000L) return null
        val diffMah = abs(endUah - startUah) / 1000.0
        return if (diffMah > 5.0) diffMah else null
    }

    private fun medianFloat(values: List<Float>): Float {
        if (values.isEmpty()) return 5f
        val s = values.sorted()
        return s[s.size / 2]
    }
}
