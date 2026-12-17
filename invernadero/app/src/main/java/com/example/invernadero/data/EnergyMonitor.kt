package com.example.invernadero.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import kotlin.math.abs

data class PhoneEnergyInfo(
    val batteryPct: Int? = null,
    val isCharging: Boolean = false,
    val currentMa: Double? = null,
    val powerMw: Double? = null,
    val batteryTempC: Double? = null,
    val powerSaveMode: Boolean = false,
    val ecoPollingActive: Boolean = false,
    val refreshIntervalSec: Long = Limits.NORMAL_REFRESH_SEC,
)

/**
 * Lee métricas reales de batería y PMIC del teléfono (`BatteryManager` + `PowerManager`)
 * sin hardware externo, y determina si activar el modo de refresco adaptativo (eco).
 */
class EnergyMonitor(private val appContext: Context) {

    fun sample(): PhoneEnergyInfo {
        val bm = appContext.getSystemService(BatteryManager::class.java)
        val pm = appContext.getSystemService(PowerManager::class.java)
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else null

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?: Int.MIN_VALUE
        val batteryTempC = if (tempTenths != Int.MIN_VALUE && tempTenths > -500) {
            tempTenths / 10.0
        } else {
            null
        }

        val rawUa = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?.takeIf { it != Int.MIN_VALUE && it != 0 }
            ?: bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
                ?.takeIf { it != Int.MIN_VALUE && it != 0 }

        val currentMa = rawUa?.let { abs(it) / 1000.0 }
        val powerMw = if (currentMa != null && voltageMv > 0) {
            currentMa * (voltageMv / 1000.0)
        } else {
            null
        }

        val powerSaveMode = pm?.isPowerSaveMode == true
        val eco = shouldUseEcoRefresh(
            powerSaveMode = powerSaveMode,
            isCharging = isCharging,
            batteryPct = batteryPct,
        )

        return PhoneEnergyInfo(
            batteryPct = batteryPct,
            isCharging = isCharging,
            currentMa = currentMa,
            powerMw = powerMw,
            batteryTempC = batteryTempC,
            powerSaveMode = powerSaveMode,
            ecoPollingActive = eco,
            refreshIntervalSec = if (eco) Limits.ECO_REFRESH_SEC else Limits.NORMAL_REFRESH_SEC,
        )
    }

    companion object {
        fun shouldUseEcoRefresh(
            powerSaveMode: Boolean,
            isCharging: Boolean,
            batteryPct: Int?,
        ): Boolean = powerSaveMode || (!isCharging && batteryPct != null && batteryPct <= Limits.LOW_BATTERY_PCT)
    }
}
