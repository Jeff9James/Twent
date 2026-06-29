package com.ai.assistance.operit.core.tools.defaultTool.standard
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import android.os.BatteryManager
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Device control tools providing access to phone hardware and system features.
 * Includes battery info, camera, SMS, calls, call logs, and clipboard operations.
 */
class StandardDeviceControlTools(private val context: Context) {

    companion object {
        private const val TAG = "DeviceControlTools"
    }

    /**
     * Get battery status information including level, charging state, health, temperature, and voltage.
     */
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
                    appendLine("Voltage: ${voltage}mV")
                }

                ToolResult(toolName = tool.name, success = true, result = StringResultData(resultText))
            } catch (e: Exception) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error getting battery status: ${e.message}"
                )
            }
        }
    }



    /**
     * Send an SMS message.
     * Params: phone_number (required), message (required)
     */
    suspend fun sendSms(tool: AITool): ToolResult {
        return withContext(Dispatchers.IO) {
            try {
                val phoneNumber = tool.parameters.find { it.name == "phone_number" }?.value
                if (phoneNumber.isNullOrBlank()) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Missing required parameter: phone_number"
                    )
                }

                val message = tool.parameters.find { it.name == "message" }?.value
                if (message.isNullOrBlank()) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Missing required parameter: message"
                    )
                }

                val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }

                val parts = smsManager.divideMessage(message)
                smsManager.sendMultipartTextMessage(phoneNumber, null, parts, null, null)

                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData("SMS sent to $phoneNumber: $message")
                )
            } catch (e: SecurityException) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Missing permission to send SMS: ${e.message}"
                )
            } catch (e: Exception) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error sending SMS: ${e.message}"
                )
            }
        }
    }

    /**
     * Read SMS messages from the device.
     * Params: limit (default 10), filter_address
     */
    suspend fun readSms(tool: AITool): ToolResult {
        return withContext(Dispatchers.IO) {
            try {
                val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull() ?: 10
                val filterAddress = tool.parameters.find { it.name == "filter_address" }?.value

                val projection = arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE
                )

                val selection = if (!filterAddress.isNullOrBlank()) {
                    "${Telephony.Sms.ADDRESS} = ?"
                } else {
                    null
                }

                val selectionArgs = if (!filterAddress.isNullOrBlank()) {
                    arrayOf(filterAddress)
                } else {
                    null
                }

                val sortOrder = "${Telephony.Sms.DATE} DESC"

                val cursor: Cursor? = context.contentResolver.query(
                    Telephony.Sms.CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )

                val smsList = mutableListOf<String>()
                cursor?.use {
                    val addressIndex = it.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                    val bodyIndex = it.getColumnIndexOrThrow(Telephony.Sms.BODY)
                    val dateIndex = it.getColumnIndexOrThrow(Telephony.Sms.DATE)
                    val typeIndex = it.getColumnIndexOrThrow(Telephony.Sms.TYPE)

                    while (it.moveToNext()) {
                        if (smsList.size >= limit) break
                        val address = it.getString(addressIndex) ?: "Unknown"
                        val body = it.getString(bodyIndex) ?: ""
                        val date = it.getLong(dateIndex)
                        val type = it.getInt(typeIndex)

                        val typeText = when (type) {
                            Telephony.Sms.MESSAGE_TYPE_INBOX -> "Received"
                            Telephony.Sms.MESSAGE_TYPE_SENT -> "Sent"
                            Telephony.Sms.MESSAGE_TYPE_DRAFT -> "Draft"
                            else -> "Unknown"
                        }

                        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                        val dateStr = dateFormat.format(Date(date))

                        smsList.add("[$typeText] $dateStr - $address: $body")
                    }
                }

                val resultText = if (smsList.isEmpty()) {
                    "No SMS messages found"
                } else {
                    "SMS Messages (showing ${smsList.size}):\n${smsList.joinToString("\n")}"
                }

                ToolResult(toolName = tool.name, success = true, result = StringResultData(resultText))
            } catch (e: SecurityException) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Missing permission to read SMS: ${e.message}"
                )
            } catch (e: Exception) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error reading SMS: ${e.message}"
                )
            }
        }
    }

    /**
     * Open the dialer to make a phone call.
     * Params: phone_number (required)
     */
    suspend fun makeCall(tool: AITool): ToolResult {
        return withContext(Dispatchers.IO) {
            try {
                val phoneNumber = tool.parameters.find { it.name == "phone_number" }?.value
                if (phoneNumber.isNullOrBlank()) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Missing required parameter: phone_number"
                    )
                }

                val intent = Intent(Intent.ACTION_DIAL).apply {
                    data = android.net.Uri.parse("tel:$phoneNumber")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)

                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData("Dialer opened for $phoneNumber")
                )
            } catch (e: Exception) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error opening dialer: ${e.message}"
                )
            }
        }
    }

    /**
     * Read call log entries.
     * Params: limit (default 20), filter_type
     */
    suspend fun readCallLog(tool: AITool): ToolResult {
        return withContext(Dispatchers.IO) {
            try {
                val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull() ?: 20
                val filterType = tool.parameters.find { it.name == "filter_type" }?.value

                val projection = arrayOf(
                    CallLog.Calls._ID,
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.DATE,
                    CallLog.Calls.DURATION,
                    CallLog.Calls.TYPE
                )

                val selection = if (!filterType.isNullOrBlank()) {
                    "${CallLog.Calls.TYPE} = ?"
                } else {
                    null
                }

                val selectionArgs = if (!filterType.isNullOrBlank()) {
                    val typeValue = when (filterType.lowercase()) {
                        "incoming", "received" -> CallLog.Calls.INCOMING_TYPE.toString()
                        "outgoing", "dialed" -> CallLog.Calls.OUTGOING_TYPE.toString()
                        "missed" -> CallLog.Calls.MISSED_TYPE.toString()
                        "rejected", "blocked" -> CallLog.Calls.REJECTED_TYPE.toString()
                        else -> filterType
                    }
                    arrayOf(typeValue)
                } else {
                    null
                }

                val sortOrder = "${CallLog.Calls.DATE} DESC"

                val cursor: Cursor? = context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )

                val callList = mutableListOf<String>()
                cursor?.use {
                    val numberIndex = it.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                    val nameIndex = it.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
                    val dateIndex = it.getColumnIndexOrThrow(CallLog.Calls.DATE)
                    val durationIndex = it.getColumnIndexOrThrow(CallLog.Calls.DURATION)
                    val typeIndex = it.getColumnIndexOrThrow(CallLog.Calls.TYPE)
                    while (it.moveToNext()) {
                        if (callList.size >= limit) break
                        val number = it.getString(numberIndex) ?: "Unknown"
                        val name = it.getString(nameIndex) ?: "Unknown"
                        val date = it.getLong(dateIndex)
                        val duration = it.getInt(durationIndex)
                        val type = it.getInt(typeIndex)

                        val typeText = when (type) {
                            CallLog.Calls.INCOMING_TYPE -> "Incoming"
                            CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                            CallLog.Calls.MISSED_TYPE -> "Missed"
                            CallLog.Calls.REJECTED_TYPE -> "Rejected"
                            else -> "Unknown"
                        }

                        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                        val dateStr = dateFormat.format(Date(date))

                        callList.add("[$typeText] $dateStr - $name ($number) - Duration: ${duration}s")
                    }
                }

                val resultText = if (callList.isEmpty()) {
                    "No call log entries found"
                } else {
                    "Call Log (showing ${callList.size}):\n${callList.joinToString("\n")}"
                }

                ToolResult(toolName = tool.name, success = true, result = StringResultData(resultText))
            } catch (e: SecurityException) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Missing permission to read call log: ${e.message}"
                )
            } catch (e: Exception) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error reading call log: ${e.message}"
                )
            }
        }
    }

    /**
     * Search contacts by name and return matching phone numbers.
     * Params: query (required), limit (default 10)
     */
    suspend fun searchContacts(tool: AITool): ToolResult {
        return withContext(Dispatchers.IO) {
            try {
                val query = tool.parameters.find { it.name == "query" }?.value
                if (query.isNullOrBlank()) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Missing required parameter: query"
                    )
                }

                val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull() ?: 10

                val projection = arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE
                )

                val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
                val selectionArgs = arrayOf("%$query%")
                val sortOrder = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"

                val cursor: Cursor? = context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )

                val contactsList = mutableListOf<String>()
                cursor?.use {
                    val nameIndex = it.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numberIndex = it.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val typeIndex = it.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)

                    while (it.moveToNext()) {
                        if (contactsList.size >= limit) break
                        val name = it.getString(nameIndex) ?: "Unknown"
                        val number = it.getString(numberIndex) ?: "No number"
                        val type = it.getInt(typeIndex)

                        val typeText = when (type) {
                            ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "Mobile"
                            ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Home"
                            ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "Work"
                            else -> "Other"
                        }

                        contactsList.add("$name ($typeText): $number")
                    }
                }

                val resultText = if (contactsList.isEmpty()) {
                    "No contacts found matching '$query'"
                } else {
                    "Contacts matching '$query' (${contactsList.size}):\n${contactsList.joinToString("\n")}"
                }

                ToolResult(toolName = tool.name, success = true, result = StringResultData(resultText))
            } catch (e: SecurityException) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Missing permission to read contacts: ${e.message}"
                )
            } catch (e: Exception) {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error searching contacts: ${e.message}"
                )
            }
        }
    }
}
