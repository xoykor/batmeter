package com.xoykor.batmeter.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.xoykor.batmeter.MainActivity
import com.xoykor.batmeter.data.BatteryRepository
import com.xoykor.batmeter.model.LiveBatteryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class BatteryMonitorService : Service() {

    companion object {
        private const val CHANNEL_ID = "batmeter_monitor_channel"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_START = "com.xoykor.batmeter.action.START"
        const val ACTION_STOP = "com.xoykor.batmeter.action.STOP"

        @Volatile
        var uiActiveCount: Int = 0

        fun start(context: Context) {
            val intent = Intent(context, BatteryMonitorService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BatteryMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private lateinit var repo: BatteryRepository
    private lateinit var notifManager: NotificationManager
    private var chargeWakeLock: PowerManager.WakeLock? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pollJob: Job? = null
    private var lastNotificationUpdateMs = 0L

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val state = repo.sampleNow(intent)
                    syncChargeWakeLock(state.isCharging)
                    maybeUpdateNotification(state, force = false)
                }
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> {
                    val state = repo.sampleNow(null)
                    syncChargeWakeLock(state.isCharging)
                    maybeUpdateNotification(state, force = true)
                }
                Intent.ACTION_SHUTDOWN -> {
                    repo.flushActiveSessionOnStop()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repo = BatteryRepository.get(this)
        notifManager = getSystemService(NotificationManager::class.java)
        createNotificationChannel()

        val initialState = repo.sampleNow(null)
        startForegroundCompat(buildNotification(initialState))
        repo.setServiceRunning(true)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SHUTDOWN)
        }
        registerReceiver(batteryReceiver, filter)

        syncChargeWakeLock(initialState.isCharging)
        startAdaptiveSampler()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            repo.flushActiveSessionOnStop()
            stopSelf()
            return START_NOT_STICKY
        }
        val state = repo.sampleNow(null)
        syncChargeWakeLock(state.isCharging)
        maybeUpdateNotification(state, force = true)
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(batteryReceiver) }
        pollJob?.cancel()
        releaseChargeWakeLock()
        repo.flushActiveSessionOnStop()
        repo.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAdaptiveSampler() {
        pollJob?.cancel()
        pollJob = serviceScope.launch {
            while (isActive) {
                val cur = repo.state.value
                val intervalMs = when {
                    cur.isCharging -> 2500L // Amostragem densa na tomada para ∫I·dt preciso (custo 0 de bateria)
                    uiActiveCount > 0 -> 3000L // Tela do app aberta em primeiro plano
                    else -> 60_000L // Descarregando em standby: escuta passivamente broadcasts (0 wakelock!)
                }
                delay(intervalMs)
                val updated = repo.sampleNow(null)
                syncChargeWakeLock(updated.isCharging)
                if (updated.isCharging || uiActiveCount > 0) {
                    maybeUpdateNotification(updated, force = false)
                }
            }
        }
    }

    private fun syncChargeWakeLock(isCharging: Boolean) {
        if (isCharging) {
            if (chargeWakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                chargeWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BatMeter:ChargeIntegrator").apply {
                    setReferenceCounted(false)
                }
            }
            if (chargeWakeLock?.isHeld == false) {
                // Limite de segurança de 6h caso fique plugado de madrugada
                chargeWakeLock?.acquire(6L * 3600L * 1000L)
            }
        } else {
            releaseChargeWakeLock()
        }
    }

    private fun releaseChargeWakeLock() {
        runCatching {
            if (chargeWakeLock?.isHeld == true) {
                chargeWakeLock?.release()
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Monitoramento Contínuo de Bateria",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Coleta cargas parciais em segundo plano para calcular a saúde real sem precisar descarregar de 0 a 100%."
            setShowBadge(false)
        }
        notifManager.createNotificationChannel(channel)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun maybeUpdateNotification(state: LiveBatteryState, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotificationUpdateMs < 5000L) return
        lastNotificationUpdateMs = now
        notifManager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: LiveBatteryState): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val est = state.healthEstimate
        val currentSign = if (state.currentMa >= 0f) "+" else ""
        val title = String.format(
            Locale.US,
            "%d%% • %s%.0f mA (%.2f W) • %.1f°C",
            state.levelPct,
            currentSign,
            state.currentMa,
            kotlin.math.abs(state.powerWatts),
            state.tempCelsius
        )

        val text = if (est.estimatedCapacityMah != null && est.healthPercent != null) {
            String.format(
                Locale.US,
                "Saúde: %.1f%% (%d mAh) • Confiança: %d%%",
                est.healthPercent,
                est.estimatedCapacityMah,
                est.confidencePercent
            )
        } else {
            val active = state.activeSession
            if (active.isTracking && !active.waitingFirstTick) {
                val d = kotlin.math.abs(active.currentPct - active.anchorPct)
                val sign = if (active.type == com.xoykor.batmeter.model.SessionType.CHARGE) "+" else "-"
                String.format(
                    Locale.US,
                    "Medindo %s: %d%% → %d%% (%s%d%%) • %.0f mAh",
                    active.type.label.lowercase(),
                    active.anchorPct,
                    active.currentPct,
                    sign,
                    d,
                    active.accumulatedMah
                )
            } else {
                "Aprendendo saúde automaticamente nas cargas diárias"
            }
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }
}
