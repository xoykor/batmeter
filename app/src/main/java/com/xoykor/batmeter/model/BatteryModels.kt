package com.xoykor.batmeter.model

enum class SessionType(val label: String) {
    CHARGE("Carga"),
    DISCHARGE("Descarga")
}

enum class MeasurementMethod(val label: String) {
    COULOMB_CURRENT("Integração I·dt"),
    HARDWARE_COUNTER("Coulomb HW")
}

data class BatterySample(
    val wallTimeMs: Long,
    val elapsedTimeMs: Long,
    val levelPct: Int,
    val currentMa: Float,
    val avgCurrentMa: Float,
    val voltageMv: Int,
    val tempCelsius: Float,
    val isCharging: Boolean,
    val pluggedType: Int,
    val counterUah: Long,
    val screenOn: Boolean
)

data class BatterySessionRecord(
    val id: Long = 0L,
    val type: SessionType,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val startPct: Int,
    val endPct: Int,
    val deltaPct: Int,
    val integratedMah: Double,
    val counterDeltaMah: Double?,
    val impliedCapacityMah: Double,
    val method: MeasurementMethod,
    val weight: Double,
    val qualityLabel: String,
    val avgTempC: Float,
    val avgCurrentMa: Float,
    val sampleCount: Int,
    val medianDtSec: Float,
    val isCleanLinearWindow: Boolean
)

data class ResistanceSample(
    val id: Long = 0L,
    val timestampMs: Long,
    val resistanceMohm: Float,
    val deltaCurrentMa: Float,
    val deltaVoltageMv: Int,
    val levelPct: Int,
    val tempCelsius: Float
)

data class HealthEstimate(
    val estimatedCapacityMah: Int?,
    val healthPercent: Float?,
    val uncertaintyMah: Int?,
    val confidencePercent: Int,
    val confidenceLabel: String,
    val effectiveCycles: Double,
    val usedSessionCount: Int,
    val medianResistanceMohm: Int?,
    val resistanceStatus: String
)

data class ActiveSessionState(
    val isTracking: Boolean = false,
    val type: SessionType = SessionType.CHARGE,
    val waitingFirstTick: Boolean = false,
    val initialPct: Int = 0,
    val anchorPct: Int = 0,
    val currentPct: Int = 0,
    val startTimeMs: Long = 0L,
    val accumulatedMah: Double = 0.0,
    val counterDeltaMah: Double? = null,
    val liveImpliedCapacityMah: Int? = null,
    val sampleCount: Int = 0,
    val hasLockedLinearWindow: Boolean = false
)

data class DeviceBatterySpec(
    val modelName: String,
    val deviceCode: String,
    val batteryPartCode: String?,
    val typicalCapacityMah: Int,
    val ratedCapacityMah: Int?,
    val powerProfileCapacityMah: Int?,
    val configuredNominalMah: Int,
    val supportsHardwareCounter: Boolean,
    val unitDetectedLabel: String
)

data class LiveBatteryState(
    val levelPct: Int = 0,
    val isCharging: Boolean = false,
    val statusText: String = "Descarregando",
    val sourceText: String = "Bateria",
    val healthStatusText: String = "Boa",
    val currentMa: Float = 0f,
    val avgCurrentMa: Float = 0f,
    val powerWatts: Float = 0f,
    val voltageVolts: Float = 0f,
    val tempCelsius: Float = 0f,
    val hardwareCounterMah: Int = 0,
    val instantHardwareEstimatedMah: Int? = null,
    val timeEstimateText: String? = null,
    val currentHistoryMa: List<Float> = emptyList(),
    val activeSession: ActiveSessionState = ActiveSessionState(),
    val healthEstimate: HealthEstimate = HealthEstimate(
        estimatedCapacityMah = null,
        healthPercent = null,
        uncertaintyMah = null,
        confidencePercent = 0,
        confidenceLabel = "Aguardando dados",
        effectiveCycles = 0.0,
        usedSessionCount = 0,
        medianResistanceMohm = null,
        resistanceStatus = "Aguardando variação de carga"
    ),
    val sessions: List<BatterySessionRecord> = emptyList(),
    val resistanceSamples: List<ResistanceSample> = emptyList(),
    val deviceSpec: DeviceBatterySpec = DeviceBatterySpec(
        modelName = "",
        deviceCode = "",
        batteryPartCode = null,
        typicalCapacityMah = 5000,
        ratedCapacityMah = 4900,
        powerProfileCapacityMah = null,
        configuredNominalMah = 5000,
        supportsHardwareCounter = false,
        unitDetectedLabel = "Auto (µA)"
    ),
    val serviceRunning: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val autoStartEnabled: Boolean = true
)
