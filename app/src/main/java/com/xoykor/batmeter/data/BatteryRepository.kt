package com.xoykor.batmeter.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.xoykor.batmeter.engine.ActiveSessionTracker
import com.xoykor.batmeter.engine.BatteryMathEngine
import com.xoykor.batmeter.model.BatterySample
import com.xoykor.batmeter.model.DeviceBatterySpec
import com.xoykor.batmeter.model.LiveBatteryState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class BatteryRepository private constructor(private val appContext: Context) {

    companion object {
        @Volatile
        private var instance: BatteryRepository? = null

        fun get(context: Context): BatteryRepository {
            return instance ?: synchronized(this) {
                instance ?: BatteryRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val db = BatteryDatabaseHelper(appContext)
    private val prefs = PrefsStore(appContext)

    private val lock = Any()
    private val _state = MutableStateFlow(LiveBatteryState())
    val state: StateFlow<LiveBatteryState> = _state.asStateFlow()

    private val currentHistory = ArrayDeque<Float>(64)
    private var prevSampleForResistance: BatterySample? = null
    private var knownIsMicroAmps: Boolean? = prefs.getKnownIsMicroAmps()
    private var supportsHwCounter = false

    private val resolvedName: String
    private val knownProfile: KnownBatteryProfile?
    private val powerProfileMah: Int?
    private val defaultTypicalMah: Int

    private val tracker = ActiveSessionTracker(
        nominalMahProvider = { _state.value.deviceSpec.configuredNominalMah },
        onSessionCommitted = { record ->
            db.insertSession(record)
        }
    )

    init {
        val (name, known, pp) = DeviceBatteryCatalog.resolveDeviceDefaults(appContext)
        resolvedName = name
        knownProfile = known
        powerProfileMah = pp
        defaultTypicalMah = known?.typicalMah ?: pp ?: 5000
        reloadDatabaseAndSpec()
        sampleNow(null)
    }

    fun reloadDatabaseAndSpec() {
        synchronized(lock) {
            val sessions = db.getAllSessions()
            val resistance = db.getRecentResistanceSamples()
            val nominal = prefs.getConfiguredNominalMah(defaultTypicalMah)
            val estimate = BatteryMathEngine.estimateHealth(
                sessions = sessions,
                nominalMah = nominal,
                resistanceSamples = resistance,
                activeAccumulatedDeltaPct = _state.value.activeSession.let {
                    if (it.isTracking && !it.waitingFirstTick) abs(it.currentPct - it.anchorPct) else 0
                },
                nowMs = System.currentTimeMillis()
            )
            _state.update { cur ->
                cur.copy(
                    sessions = sessions,
                    resistanceSamples = resistance,
                    healthEstimate = estimate,
                    deviceSpec = buildSpec(nominal),
                    ignoringBatteryOptimizations = pm.isIgnoringBatteryOptimizations(appContext.packageName),
                    autoStartEnabled = prefs.isAutoStartEnabled()
                )
            }
        }
    }

    fun sampleNow(batteryIntent: Intent? = null): LiveBatteryState {
        val intent = batteryIntent ?: runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val rawLevel = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val rawScale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val levelPct = if (rawLevel >= 0 && rawScale > 0) {
            ((rawLevel * 100f) / rawScale).roundToInt().coerceIn(0, 100)
        } else {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }

        val statusInt = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val pluggedInt = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val healthInt = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_GOOD)
            ?: BatteryManager.BATTERY_HEALTH_GOOD
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 250) ?: 250

        val isCharging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING ||
            (pluggedInt != 0 && statusInt == BatteryManager.BATTERY_STATUS_FULL)

        val rawNow = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val rawAvg = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)

        val (currentMa, updatedScale) = BatteryMathEngine.normalizeCurrentMa(
            rawValue = rawNow,
            isCharging = isCharging,
            levelPct = levelPct,
            knownIsMicroAmps = knownIsMicroAmps
        )
        if (updatedScale != knownIsMicroAmps && updatedScale != null) {
            knownIsMicroAmps = updatedScale
            prefs.setKnownIsMicroAmps(updatedScale)
        }

        val (avgMa, _) = BatteryMathEngine.normalizeCurrentMa(
            rawValue = rawAvg,
            isCharging = isCharging,
            levelPct = levelPct,
            knownIsMicroAmps = knownIsMicroAmps
        )

        val counterUah = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            .let { if (it == Long.MIN_VALUE || it <= 0L) 0L else it }
        if (counterUah > 50_000L) supportsHwCounter = true

        val voltageV = if (voltageMv > 1000) voltageMv / 1000f else voltageMv.toFloat()
        val tempC = tempTenths / 10f
        val powerW = (currentMa / 1000f) * voltageV

        val sample = BatterySample(
            wallTimeMs = System.currentTimeMillis(),
            elapsedTimeMs = SystemClock.elapsedRealtime(),
            levelPct = levelPct,
            currentMa = currentMa,
            avgCurrentMa = avgMa,
            voltageMv = voltageMv,
            tempCelsius = tempC,
            isCharging = isCharging,
            pluggedType = pluggedInt,
            counterUah = counterUah,
            screenOn = pm.isInteractive
        )

        synchronized(lock) {
            val prevResSample = prevSampleForResistance
            var resAdded = false
            if (prevResSample != null) {
                val res = BatteryMathEngine.computeResistanceStep(prevResSample, sample)
                if (res != null) {
                    db.insertResistance(res)
                    resAdded = true
                }
            }
            prevSampleForResistance = sample

            val prevSessionCount = _state.value.sessions.size
            val activeState = tracker.onSample(sample)

            val sessions = if (resAdded || dbNeedsReload(prevSessionCount)) {
                db.getAllSessions()
            } else {
                _state.value.sessions
            }
            val resistance = if (resAdded) db.getRecentResistanceSamples() else _state.value.resistanceSamples

            if (currentHistory.size >= 60) currentHistory.removeFirst()
            currentHistory.addLast(currentMa)

            val nominal = _state.value.deviceSpec.configuredNominalMah
            val activeDelta = if (activeState.isTracking && !activeState.waitingFirstTick) {
                abs(activeState.currentPct - activeState.anchorPct)
            } else {
                0
            }

            val estimate = BatteryMathEngine.estimateHealth(
                sessions = sessions,
                nominalMah = nominal,
                resistanceSamples = resistance,
                activeAccumulatedDeltaPct = activeDelta,
                nowMs = sample.wallTimeMs
            )

            val counterMah = if (counterUah > 0L) (counterUah / 1000L).toInt() else 0
            val instantChipEst = if (counterMah > 100 && levelPct in 15..96) {
                ((counterMah.toFloat() / levelPct.toFloat()) * 100f).roundToInt()
                    .coerceIn((nominal * 0.35f).toInt(), (nominal * 1.25f).toInt())
            } else {
                null
            }

            val timeEstimate = computeRemainingTimeText(
                isCharging = isCharging,
                levelPct = levelPct,
                currentMa = currentMa,
                estimatedCapacityMah = estimate.estimatedCapacityMah ?: nominal
            )

            val newState = LiveBatteryState(
                levelPct = levelPct,
                isCharging = isCharging,
                statusText = when (statusInt) {
                    BatteryManager.BATTERY_STATUS_CHARGING -> "Carregando"
                    BatteryManager.BATTERY_STATUS_FULL -> "Carga Completa"
                    BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Conectado (em espera)"
                    else -> "Descarregando"
                },
                sourceText = when {
                    pluggedInt and BatteryManager.BATTERY_PLUGGED_AC != 0 -> "Tomada (AC)"
                    pluggedInt and BatteryManager.BATTERY_PLUGGED_USB != 0 -> "USB"
                    pluggedInt and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> "Sem fio"
                    else -> "Bateria"
                },
                healthStatusText = when (healthInt) {
                    BatteryManager.BATTERY_HEALTH_GOOD -> "Normal"
                    BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Superaquecida"
                    BatteryManager.BATTERY_HEALTH_DEAD -> "Degradada"
                    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Sobretensão"
                    BatteryManager.BATTERY_HEALTH_COLD -> "Fria"
                    else -> "Indisponível"
                },
                currentMa = currentMa,
                avgCurrentMa = avgMa,
                powerWatts = powerW,
                voltageVolts = voltageV,
                tempCelsius = tempC,
                hardwareCounterMah = counterMah,
                instantHardwareEstimatedMah = instantChipEst,
                timeEstimateText = timeEstimate,
                currentHistoryMa = currentHistory.toList(),
                activeSession = activeState,
                healthEstimate = estimate,
                sessions = sessions,
                resistanceSamples = resistance,
                deviceSpec = buildSpec(nominal),
                serviceRunning = _state.value.serviceRunning,
                ignoringBatteryOptimizations = pm.isIgnoringBatteryOptimizations(appContext.packageName),
                autoStartEnabled = prefs.isAutoStartEnabled()
            )
            _state.value = newState
            return newState
        }
    }

    private fun dbNeedsReload(prevCount: Int): Boolean {
        return db.getAllSessions(1).size != (if (prevCount > 0) 1 else 0) ||
            db.getAllSessions().size != prevCount
    }

    fun setServiceRunning(running: Boolean) {
        _state.update { it.copy(serviceRunning = running) }
    }

    fun flushActiveSessionOnStop() {
        synchronized(lock) {
            tracker.flushCurrentSession()
            reloadDatabaseAndSpec()
        }
    }

    fun setConfiguredNominalMah(mah: Int) {
        prefs.setConfiguredNominalMah(mah)
        reloadDatabaseAndSpec()
    }

    fun setAutoStartEnabled(enabled: Boolean) {
        prefs.setAutoStartEnabled(enabled)
        _state.update { it.copy(autoStartEnabled = enabled) }
    }

    fun deleteSession(id: Long) {
        synchronized(lock) {
            db.deleteSession(id)
            reloadDatabaseAndSpec()
        }
    }

    fun resetAllHistory() {
        synchronized(lock) {
            db.clearAllData()
            tracker.reset()
            currentHistory.clear()
            reloadDatabaseAndSpec()
        }
        sampleNow(null)
    }

    fun exportJsonReport(): String {
        return db.exportAsJson(resolvedName, _state.value.deviceSpec.configuredNominalMah)
    }

    private fun buildSpec(nominalMah: Int): DeviceBatterySpec {
        val unitLabel = when (knownIsMicroAmps) {
            true -> "µA → mA (Padrão)"
            false -> "mA nativo (OEM)"
            null -> "Auto-detecção"
        }
        return DeviceBatterySpec(
            modelName = resolvedName,
            deviceCode = Build.DEVICE ?: "android",
            batteryPartCode = knownProfile?.partCode,
            typicalCapacityMah = defaultTypicalMah,
            ratedCapacityMah = knownProfile?.ratedMah,
            powerProfileCapacityMah = powerProfileMah,
            configuredNominalMah = nominalMah,
            supportsHardwareCounter = supportsHwCounter,
            unitDetectedLabel = unitLabel
        )
    }

    private fun computeRemainingTimeText(
        isCharging: Boolean,
        levelPct: Int,
        currentMa: Float,
        estimatedCapacityMah: Int
    ): String? {
        val absMa = abs(currentMa)
        if (absMa < 60f) return null
        val targetHours = if (isCharging) {
            if (levelPct >= 99) return "Quase concluída"
            val missingMah = estimatedCapacityMah * ((100 - levelPct) / 100f)
            missingMah / absMa
        } else {
            val remainingMah = estimatedCapacityMah * (levelPct / 100f)
            remainingMah / absMa
        }
        if (targetHours !in 0.05f..96f) return null
        val totalMinutes = (targetHours * 60f).roundToInt()
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return if (isCharging) {
            if (h > 0) String.format(Locale.US, "~%dh %02dm até 100%%", h, m)
            else String.format(Locale.US, "~%d min até 100%%", m)
        } else {
            if (h > 0) String.format(Locale.US, "~%dh %02dm restantes", h, m)
            else String.format(Locale.US, "~%d min restantes", m)
        }
    }
}
