package com.xoykor.batmeter.engine

import com.xoykor.batmeter.model.BatterySample
import com.xoykor.batmeter.model.BatterySessionRecord
import com.xoykor.batmeter.model.MeasurementMethod
import com.xoykor.batmeter.model.SessionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryMathEngineTest {

    @Test
    fun normalizeCurrentMa_avoidsMisclassifyingLowStandbyMicroAmpsAsMilliAmps() {
        // 8 mA em µA (8000) com tela apagada nunca deve virar 8000 mA
        val (standbyMa, scale) = BatteryMathEngine.normalizeCurrentMa(
            rawValue = -8_000,
            isCharging = false,
            levelPct = 60,
            knownIsMicroAmps = null
        )
        assertEquals(-8f, standbyMa, 0.01f)
        assertNull(scale)

        // Leitura > 15_000 trava em µA
        val (activeMa, lockedScale) = BatteryMathEngine.normalizeCurrentMa(
            rawValue = 1_850_000,
            isCharging = true,
            levelPct = 50,
            knownIsMicroAmps = null
        )
        assertEquals(1850f, activeMa, 0.01f)
        assertEquals(true, lockedScale)
    }

    @Test
    fun activeSessionTracker_measuresPartialChargeWithZeroEdgeBiasAndSavesLinearCheckpoint() {
        val committed = mutableListOf<BatterySessionRecord>()
        val tracker = ActiveSessionTracker(
            nominalMahProvider = { 5000 },
            onSessionCommitted = { committed += it }
        )

        var elapsed = 0L
        var wall = 1_000_000L

        // Conecta em 39% (em algum ponto fracionário de 39.x% — deve aguardar virar 40%)
        val s0 = BatterySample(wall, elapsed, 39, 2000f, 2000f, 3950, 29f, true, 1, 1_950_000L, true)
        val st0 = tracker.onSample(s0)
        assertTrue(st0.waitingFirstTick)

        // Vira para 40%: trava âncora exata em 40.0%
        elapsed += 30_000L
        wall += 30_000L
        val st1 = tracker.onSample(BatterySample(wall, elapsed, 40, 2000f, 2000f, 3980, 30f, true, 1, 1_800_000L, true))
        assertTrue(!st1.waitingFirstTick)
        assertEquals(40, st1.anchorPct)

        // Simula carga de 40% até 93% (+53%) de bateria degradada para 4500 mAh reais:
        // Carga necessária = 0.53 * 4500 = 2385 mAh -> a 2000 mA constantes = 1.1925 h = 4293 s
        val steps = 53
        val dtPerStepMs = (4_293_000L / steps)
        for (pct in 41..93) {
            elapsed += dtPerStepMs
            wall += dtPerStepMs
            tracker.onSample(
                BatterySample(wall, elapsed, pct, 2000f, 2000f, 4150, 31f, true, 1, 1_800_000L + (pct - 40) * 45_000L, false)
            )
        }

        // Continua plugado até 98% com corrente caindo na fase CV (não deve poluir a amostra!)
        for (pct in 94..98) {
            elapsed += 240_000L
            wall += 240_000L
            tracker.onSample(
                BatterySample(wall, elapsed, pct, 450f, 500f, 4380, 32f, true, 1, 4_200_000L, false)
            )
        }

        // Desconecta carregador -> finaliza sessão usando checkpoint linear (40% -> 93%, antes da fase CV >=94%)
        tracker.onSample(
            BatterySample(wall + 2000L, elapsed + 2000L, 98, -250f, -200f, 4310, 32f, false, 0, 4_200_000L, true)
        )

        assertEquals(1, committed.size)
        val rec = committed.first()
        assertEquals(40, rec.startPct)
        assertEquals(93, rec.endPct)
        assertEquals(53, rec.deltaPct)
        assertTrue(rec.isCleanLinearWindow)
        assertEquals(MeasurementMethod.COULOMB_CURRENT, rec.method)
        assertEquals(4500.0, rec.impliedCapacityMah, 60.0)
    }

    @Test
    fun estimateHealth_convergesOverPartialSessionsAndFiltersOutliers() {
        val now = 1_700_000_000_000L
        val normalSessions = listOf(
            makeChargeSession(startPct = 22, endPct = 78, impliedMah = 4520.0, endTimeMs = now - 3 * 86_400_000L),
            makeChargeSession(startPct = 35, endPct = 82, impliedMah = 4480.0, endTimeMs = now - 2 * 86_400_000L),
            makeChargeSession(startPct = 18, endPct = 65, impliedMah = 4510.0, endTimeMs = now - 1 * 86_400_000L),
            makeChargeSession(startPct = 40, endPct = 90, impliedMah = 4490.0, endTimeMs = now - 4 * 3_600_000L),
            // Anomalia extrema simulando falha de leitura ou reinício
            makeChargeSession(startPct = 50, endPct = 62, impliedMah = 6200.0, endTimeMs = now - 2 * 3_600_000L)
        )

        val est = BatteryMathEngine.estimateHealth(
            sessions = normalSessions,
            nominalMah = 5000,
            resistanceSamples = emptyList(),
            activeAccumulatedDeltaPct = 0,
            nowMs = now
        )

        assertNotNull(est.estimatedCapacityMah)
        assertNotNull(est.healthPercent)
        // Mediana robusta deve ignorar a anomalia de 6200 mAh e cravar perto de 4500 mAh (90%)
        assertEquals(4500.0, est.estimatedCapacityMah!!.toDouble(), 55.0)
        assertEquals(90.0f, est.healthPercent!!, 1.5f)
        assertTrue(est.confidencePercent >= 75)
    }

    @Test
    fun computeResistanceStep_calculatesMohmFromVoltageDeltaOverCurrentStep() {
        val p1 = BatterySample(1000L, 1000L, 50, -200f, -200f, 3850, 28f, false, 0, 2_500_000L, true)
        val p2 = BatterySample(2500L, 2500L, 50, -1200f, -250f, 3740, 28f, false, 0, 2_500_000L, true)
        val r = BatteryMathEngine.computeResistanceStep(p1, p2)
        assertNotNull(r)
        // dV = 110 mV, dI = 1000 mA -> 110 mOhm
        assertEquals(110f, r!!.resistanceMohm, 0.5f)
    }

    private fun makeChargeSession(
        startPct: Int,
        endPct: Int,
        impliedMah: Double,
        endTimeMs: Long
    ): BatterySessionRecord {
        val delta = endPct - startPct
        val q = impliedMah * (delta / 100.0)
        val (w, label) = BatteryMathEngine.computeSessionWeight(
            type = SessionType.CHARGE,
            startPct = startPct,
            endPct = endPct,
            avgTempC = 29f,
            medianDtSec = 2.5f,
            ageDays = 0.0,
            isCleanLinearWindow = true
        )
        return BatterySessionRecord(
            type = SessionType.CHARGE,
            startTimeMs = endTimeMs - 3_600_000L,
            endTimeMs = endTimeMs,
            startPct = startPct,
            endPct = endPct,
            deltaPct = delta,
            integratedMah = q,
            counterDeltaMah = q,
            impliedCapacityMah = impliedMah,
            method = MeasurementMethod.COULOMB_CURRENT,
            weight = w,
            qualityLabel = label,
            avgTempC = 29f,
            avgCurrentMa = 1800f,
            sampleCount = 800,
            medianDtSec = 2.5f,
            isCleanLinearWindow = true
        )
    }
}
