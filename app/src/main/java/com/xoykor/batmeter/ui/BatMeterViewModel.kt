package com.xoykor.batmeter.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import com.xoykor.batmeter.data.BatteryRepository
import com.xoykor.batmeter.model.LiveBatteryState
import com.xoykor.batmeter.service.BatteryMonitorService
import kotlinx.coroutines.flow.StateFlow

class BatMeterViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repo = BatteryRepository.get(appContext)
    val state: StateFlow<LiveBatteryState> = repo.state

    fun refreshNow() {
        repo.sampleNow(null)
    }

    fun startMonitoringService() {
        BatteryMonitorService.start(appContext)
    }

    fun stopMonitoringService() {
        BatteryMonitorService.stop(appContext)
    }

    fun setConfiguredNominalMah(mah: Int) {
        repo.setConfiguredNominalMah(mah)
    }

    fun setAutoStartEnabled(enabled: Boolean) {
        repo.setAutoStartEnabled(enabled)
    }

    fun deleteSession(id: Long) {
        repo.deleteSession(id)
    }

    fun resetHistory() {
        repo.resetAllHistory()
    }

    fun copyExportJson(): String {
        val json = repo.exportJsonReport()
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("BatMeter Export", json))
        return json
    }
}
