package com.twent.core.tools.defaultTool.standard

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.twent.core.tools.StringResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class StandardDeviceControlTools(private val context: Context) {

    companion object {
        private const val TAG = "DeviceControlTools"
    }

    suspend fun getBatteryStatus(tool: AITool): ToolResult {
        return withContext(Dispatchers.IO) {
            try {
                val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?: return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Unable to retrieve battery information"
                    )

                val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val batteryLevel = if (scale > 0) (level * 100 / scale.toFloat()).toInt() else -1

                val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL

                val health = batteryIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
                val healthText = when (health) {
                    BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
                    BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
                    BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
                    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
                    BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
                    else -> "Unknown"
                }

                val temperature = batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10.0
                val voltage = batteryIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)

                val chargingSource = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
                val chargingSourceText = when (chargingSource) {
                    BatteryManager.BATTERY_PLUGGED_AC -> "AC"
                    BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                    BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
                    else -> "None"
                }

                val resultText = buildString {
                    appendLine("Battery Status Information:")
                    appendLine("Level: $batteryLevel%")
                    appendLine("Charging: $isCharging")
                    appendLine("Charging Source: $chargingSourceText")
                    appendLine("Health: $healthText")
                    appendLine("Temperature: ${temperature}°C")
                    appendLine("Voltage: $voltage mV")
                }

                ToolResult(toolName = tool.name, success = true, result = StringResultData(resultText))
            } catch (e: Exception) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error reading battery status: ${e.message}"
                )
            }
        }
    }
}
