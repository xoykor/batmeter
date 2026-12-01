package com.xoykor.batmeter.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build

data class KnownBatteryProfile(
    val displayName: String,
    val partCode: String,
    val typicalMah: Int,
    val ratedMah: Int
)

object DeviceBatteryCatalog {

    private fun lookupKnownProfile(model: String, device: String): KnownBatteryProfile? {
        val m = model.uppercase()
        val d = device.lowercase()
        return when {
            // Samsung Galaxy A13 4G (Exynos 850: SM-A135F, SM-A135M, SM-A135U, SM-A135N)
            m.startsWith("SM-A135") || d == "a13" || d == "a13ve" -> KnownBatteryProfile(
                displayName = "Samsung Galaxy A13 4G ($model)",
                partCode = "EB-BA135ABY",
                typicalMah = 5000,
                ratedMah = 4900
            )
            // Samsung Galaxy A13 5G (SM-A136*)
            m.startsWith("SM-A136") || d == "a13x" -> KnownBatteryProfile(
                displayName = "Samsung Galaxy A13 5G ($model)",
                partCode = "EB-BA136ABY",
                typicalMah = 5000,
                ratedMah = 4900
            )
            // Samsung Galaxy A50 (SM-A505*)
            m.startsWith("SM-A505") || d == "a50" || d == "a50dtvvj" -> KnownBatteryProfile(
                displayName = "Samsung Galaxy A50 ($model)",
                partCode = "EB-BA505ABU",
                typicalMah = 4000,
                ratedMah = 3900
            )
            // Samsung Galaxy A14 / A15 / A23 / A24 / A34 / A54 common capacities
            m.startsWith("SM-A145") || m.startsWith("SM-A146") ||
                m.startsWith("SM-A155") || m.startsWith("SM-A156") ||
                m.startsWith("SM-A235") || m.startsWith("SM-A245") ||
                m.startsWith("SM-A346") || m.startsWith("SM-A546") -> KnownBatteryProfile(
                displayName = "Samsung Galaxy ($model)",
                partCode = "Li-Po 5000 mAh",
                typicalMah = 5000,
                ratedMah = 4900
            )
            else -> null
        }
    }

    @SuppressLint("PrivateApi")
    fun readPowerProfileCapacityMah(context: Context): Int? {
        return runCatching {
            val clazz = Class.forName("com.android.internal.os.PowerProfile")
            val ctor = clazz.getConstructor(Context::class.java)
            val profile = ctor.newInstance(context)
            val method = clazz.getMethod("getBatteryCapacity")
            val cap = (method.invoke(profile) as? Double) ?: return null
            val rounded = kotlin.math.round(cap).toInt()
            if (rounded in 800..15000) rounded else null
        }.getOrNull()
    }

    fun resolveDeviceDefaults(context: Context): Triple<String, KnownBatteryProfile?, Int?> {
        val model = Build.MODEL ?: "Android"
        val device = Build.DEVICE ?: ""
        val known = lookupKnownProfile(model, device)
        val powerProfile = readPowerProfileCapacityMah(context)
        val label = known?.displayName ?: "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} $model"
        return Triple(label, known, powerProfile)
    }
}
