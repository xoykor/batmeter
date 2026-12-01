package com.xoykor.batmeter.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xoykor.batmeter.data.PrefsStore
import com.xoykor.batmeter.service.BatteryMonitorService

class BootAndPowerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val prefs = PrefsStore(context)
        if (!prefs.isAutoStartEnabled()) return

        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_POWER_CONNECTED -> {
                runCatching { BatteryMonitorService.start(context) }
            }
        }
    }
}
