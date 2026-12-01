package com.xoykor.batmeter.data

import android.content.Context

class PrefsStore(context: Context) {

    private val prefs = context.getSharedPreferences("batmeter_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_NOMINAL_MAH = "nominal_capacity_mah"
        private const val KEY_AUTO_START = "auto_start_enabled"
        private const val KEY_IS_MICRO_AMPS = "known_is_micro_amps"
    }

    fun getConfiguredNominalMah(defaultMah: Int): Int {
        val saved = prefs.getInt(KEY_NOMINAL_MAH, -1)
        return if (saved in 800..15000) saved else defaultMah
    }

    fun setConfiguredNominalMah(mah: Int) {
        prefs.edit().putInt(KEY_NOMINAL_MAH, mah.coerceIn(800, 15000)).apply()
    }

    fun isAutoStartEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_START, true)

    fun setAutoStartEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_START, enabled).apply()
    }

    fun getKnownIsMicroAmps(): Boolean? {
        return when (prefs.getInt(KEY_IS_MICRO_AMPS, -1)) {
            1 -> true
            0 -> false
            else -> null
        }
    }

    fun setKnownIsMicroAmps(isMicroAmps: Boolean?) {
        val v = when (isMicroAmps) {
            true -> 1
            false -> 0
            null -> -1
        }
        prefs.edit().putInt(KEY_IS_MICRO_AMPS, v).apply()
    }
}
