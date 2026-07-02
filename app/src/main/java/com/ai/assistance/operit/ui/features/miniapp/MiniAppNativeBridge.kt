package com.ai.assistance.operit.ui.features.miniapp

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.data.miniapp.MiniAppNativeApi
import com.ai.assistance.operit.util.AppLogger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Native Android API bridge exposed to mini-app WebViews.
 *
 * Every mini-app's JavaScript runtime can call any of the methods below via
 * `window.OperitMiniApp.native.<namespace>.<method>(...)`. Each method:
 *
 * 1. Checks the required Android permission(s) via [PermissionMapper]
 * 2. If granted, invokes the underlying Android API and returns a JSON object
 *    with `success: true` and a payload
 * 3. If not granted, returns `{success: false, error: "PERMISSION_DENIED",
 *    requiredPermissions: [...]}`. The mini-app can then call
 *    [requestPermission] to trigger the runtime permission flow
 *
 * The LLM agent declares which APIs the mini-app will use via
 * `create_mini_app.native_apis` (CSV of [MiniAppNativeApi.id] values). The
 * WebView host passes the resulting [enabledApis] set to this bridge so
 * that only declared methods are callable from JS — even though every method
 * is `@JavascriptInterface`-exposed, methods that are not in [enabledApis]
 * will short-circuit with `error: "API_NOT_DECLARED"`.
 *
 * NOTE: This is a *big* file. Each subsystem (location, contacts, health, ...)
 * is kept as a self-contained `@JavascriptInterface` method to make audit
 * straightforward.
 */
class MiniAppNativeBridge(
    private val context: Context,
    private val enabledApis: Set<String> = emptySet()
) {

    companion object {
        private const val TAG = "MiniAppNativeBridge"

        /** Channel id used for mini-app-triggered notifications. */
        const val NOTIFICATION_CHANNEL_ID = "mini_app_notifications"

        /**
         * Build a success JSON response with the given payload fields.
         * Convenience to keep the call sites short.
         */
        internal fun okJson(vararg fields: Pair<String, Any?>): String {
            val obj = JSONObject()
            obj.put("success", true)
            for ((k, v) in fields) obj.put(k, v)
            return obj.toString()
        }

        internal fun errJson(error: String, vararg fields: Pair<String, Any?>): String {
            val obj = JSONObject()
            obj.put("success", false)
            obj.put("error", error)
            for ((k, v) in fields) obj.put(k, v)
            return obj.toString()
        }
    }

    init {
        // Ensure the notification channel exists so [showNotification] works
        // even if the host activity hasn't set one up.
        ensureNotificationChannel()
    }

    // ============================================================================
    // Gate
    // ============================================================================

    /**
     * Check if a given native API id is enabled for this mini-app. Returns
     * a JSON `{success, enabled}` pair for use from JS.
     */
    @JavascriptInterface
    fun isApiEnabled(apiId: String): String {
        val enabled = enabledApis.contains(apiId.trim().uppercase())
        return if (enabled) {
            okJson("enabled" to true, "apiId" to apiId)
        } else {
            errJson("API_NOT_DECLARED", "enabled" to false, "apiId" to apiId)
        }
    }

    /**
     * List the native API ids enabled for this mini-app.
     */
    @JavascriptInterface
    fun listEnabledApis(): String {
        val arr = JSONArray()
        enabledApis.sorted().forEach { arr.put(it) }
        return okJson("apis" to arr)
    }

    /**
     * Trigger the runtime permission flow for a given native API id. The host
     * activity is responsible for actually calling
     * `ActivityCompat.requestPermissions(...)`. The bridge just records the
     * request; the caller is expected to retry the API call after the user
     * responds. Returns a JSON object describing which permissions are needed.
     */
    @JavascriptInterface
    fun requestPermission(apiId: String): String {
        val api = MiniAppNativeApi.BY_ID[apiId.trim().uppercase()]
            ?: return errJson("UNKNOWN_API", "apiId" to apiId)
        if (api.androidPermissions.isEmpty()) {
            return okJson("apiId" to apiId, "permissions" to JSONArray(), "note" to "no runtime permissions required")
        }
        val missing = api.androidPermissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            return okJson("apiId" to apiId, "permissions" to JSONArray(), "note" to "already granted")
        }
        // We can't directly start the permission request from the WebView (it
        // needs the Activity). The host is expected to have set up a listener
        // that observes this call via the JS bridge; the simplest path is for
        // the mini-app to call requestApiPermission() and then re-attempt the
        // operation. We document the required permissions in the response so
        // the JS layer (or the host UI) can show a useful message.
        val arr = JSONArray()
        for (p in missing) arr.put(p)
        return okJson("apiId" to apiId, "requiredPermissions" to arr, "note" to "host activity must call ActivityCompat.requestPermissions")
    }

    // ============================================================================
    // Location
    // ============================================================================

    /**
     * Get the device's last known location. Returns `{success, lat, lng, accuracy, ...}`.
     * The caller is expected to have already requested location permission via
     * [requestPermission] or the system WebView flow.
     */
    @SuppressLint("MissingPermission")
    @JavascriptInterface
    fun getCurrentLocation(highAccuracy: Boolean = true): String {
        if (!isDeclared(MiniAppNativeApi.LOCATION_FINE) && !isDeclared(MiniAppNativeApi.LOCATION_COARSE)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("LOCATION_FINE", "LOCATION_COARSE"))
        }
        val required = mutableListOf<String>()
        if (highAccuracy) {
            if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) required.add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (!hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) required.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        } else {
            if (!hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION) &&
                !hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            ) required.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (required.isNotEmpty()) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to required)
        }
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return errJson("LOCATION_SERVICE_UNAVAILABLE")
            val providers = lm.getProviders(true)
            var best: Location? = null
            for (provider in providers) {
                @SuppressLint("MissingPermission")
                val loc = lm.getLastKnownLocation(provider) ?: continue
                if (best == null || loc.accuracy < best.accuracy) best = loc
            }
            if (best == null) {
                return errJson("NO_LOCATION_AVAILABLE", "note" to "Try waiting for a GPS fix or moving to an open area")
            }
            okJson(
                "lat" to best.latitude,
                "lng" to best.longitude,
                "accuracy" to best.accuracy.toDouble(),
                "altitude" to (best.altitude ?: 0.0),
                "bearing" to best.bearing.toDouble(),
                "speed" to best.speed.toDouble(),
                "provider" to (best.provider ?: "unknown"),
                "time" to best.time
            )
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("LOCATION_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Battery
    // ============================================================================

    @JavascriptInterface
    fun getBatteryLevel(): String {
        if (!isDeclared(MiniAppNativeApi.BATTERY)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("BATTERY"))
        }
        return try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                ?: return errJson("BATTERY_SERVICE_UNAVAILABLE")
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val isCharging = bm.isCharging
            okJson(
                "level" to level,
                "isCharging" to isCharging,
                "scale" to 100
            )
        } catch (e: Throwable) {
            errJson("BATTERY_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Network
    // ============================================================================

    @JavascriptInterface
    fun getNetworkInfo(): String {
        if (!isDeclared(MiniAppNativeApi.NETWORK_STATE)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("NETWORK_STATE"))
        }
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return errJson("CONNECTIVITY_SERVICE_UNAVAILABLE")
            val network = cm.activeNetwork
            val caps = network?.let { cm.getNetworkCapabilities(it) }
            val isOnline = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            val isEthernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
            val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            okJson(
                "isOnline" to isOnline,
                "isWifi" to isWifi,
                "isCellular" to isCellular,
                "isEthernet" to isEthernet,
                "isVpn" to isVpn,
                "validated" to (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
            )
        } catch (e: Throwable) {
            errJson("NETWORK_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    @SuppressLint("MissingPermission")
    @JavascriptInterface
    fun getWifiInfo(): String {
        if (!isDeclared(MiniAppNativeApi.WIFI_INFO)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("WIFI_INFO"))
        }
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return errJson("WIFI_SERVICE_UNAVAILABLE")
            val info = wm.connectionInfo
            okJson(
                "ssid" to (info.ssid ?: "").removeSurrounding("\""),
                "bssid" to (info.bssid ?: ""),
                "rssi" to info.rssi,
                "linkSpeedMbps" to info.linkSpeed,
                "frequencyMHz" to info.frequency,
                "ipAddress" to info.ipAddress,
                "networkId" to info.networkId
            )
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("WIFI_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Contacts
    // ============================================================================

    @SuppressLint("InlinedApi")
    @JavascriptInterface
    fun readContacts(limit: Int = 100): String {
        if (!isDeclared(MiniAppNativeApi.CONTACTS_READ)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("CONTACTS_READ"))
        }
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(Manifest.permission.READ_CONTACTS))
        }
        return try {
            val resolver = context.contentResolver
            val cursor = resolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.DISPLAY_NAME,
                    ContactsContract.Contacts.HAS_PHONE_NUMBER
                ),
                null, null,
                ContactsContract.Contacts.DISPLAY_NAME + " ASC LIMIT $limit"
            ) ?: return errJson("CONTACTS_QUERY_FAILED")
            val arr = JSONArray()
            cursor.use { c ->
                val idIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
                val nameIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME)
                val phoneIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts.HAS_PHONE_NUMBER)
                while (c.moveToNext()) {
                    val id = c.getString(idIdx)
                    val name = c.getString(nameIdx) ?: continue
                    val obj = JSONObject()
                    obj.put("id", id)
                    obj.put("name", name)
                    if (c.getInt(phoneIdx) > 0) {
                        val phones = JSONArray()
                        resolver.query(
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                            arrayOf(id), null
                        )?.use { pc ->
                            val numIdx = pc.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                            while (pc.moveToNext()) {
                                pc.getString(numIdx)?.let { phones.put(it) }
                            }
                        }
                        obj.put("phones", phones)
                    }
                    arr.put(obj)
                }
            }
            okJson("contacts" to arr, "count" to arr.length())
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("CONTACTS_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Calendar
    // ============================================================================

    @SuppressLint("InlinedApi")
    @JavascriptInterface
    fun readCalendarEvents(beginMs: Long = System.currentTimeMillis() - 7L * 24 * 3600 * 1000, endMs: Long = System.currentTimeMillis() + 30L * 24 * 3600 * 1000, limit: Int = 100): String {
        if (!isDeclared(MiniAppNativeApi.CALENDAR_READ)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("CALENDAR_READ"))
        }
        if (!hasPermission(Manifest.permission.READ_CALENDAR)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(Manifest.permission.READ_CALENDAR))
        }
        return try {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                .appendPath(beginMs.toString())
                .appendPath(endMs.toString())
                .build()
            val cursor = context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.DESCRIPTION,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.EVENT_LOCATION
                ),
                null, null,
                "${CalendarContract.Instances.BEGIN} ASC LIMIT $limit"
            ) ?: return errJson("CALENDAR_QUERY_FAILED")
            val arr = JSONArray()
            cursor.use { c ->
                while (c.moveToNext()) {
                    val obj = JSONObject()
                    obj.put("id", c.getString(0))
                    obj.put("title", c.getString(1) ?: "")
                    obj.put("description", c.getString(2) ?: "")
                    obj.put("begin", c.getLong(3))
                    obj.put("end", c.getLong(4))
                    obj.put("location", c.getString(5) ?: "")
                    arr.put(obj)
                }
            }
            okJson("events" to arr, "count" to arr.length())
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("CALENDAR_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Media (read-only — file picker flows live in the WebView itself)
    // ============================================================================

    @JavascriptInterface
    fun listImagesJson(limit: Int = 50): String {
        if (!isDeclared(MiniAppNativeApi.MEDIA_IMAGES)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("MEDIA_IMAGES"))
        }
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (!hasPermission(permission)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(permission))
        }
        return try {
            val arr = JSONArray()
            val projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.SIZE
            )
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC LIMIT $limit"
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null, sortOrder
            )?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                while (c.moveToNext()) {
                    val obj = JSONObject()
                    obj.put("id", c.getLong(idIdx))
                    obj.put("name", c.getString(nameIdx) ?: "")
                    obj.put("mime", c.getString(mimeIdx) ?: "")
                    obj.put("size", c.getLong(sizeIdx))
                    obj.put("uri", MediaStore.Images.Media.EXTERNAL_CONTENT_URI.buildUpon().appendPath(c.getLong(idIdx).toString()).build().toString())
                    arr.put(obj)
                }
            }
            okJson("images" to arr, "count" to arr.length())
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("MEDIA_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Notifications
    // ============================================================================

    @JavascriptInterface
    fun showNotification(title: String, body: String, channelId: String = NOTIFICATION_CHANNEL_ID): String {
        if (!isDeclared(MiniAppNativeApi.NOTIFICATIONS)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("NOTIFICATIONS"))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(Manifest.permission.POST_NOTIFICATIONS))
        }
        return try {
            ensureNotificationChannel(channelId)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return errJson("NOTIFICATION_SERVICE_UNAVAILABLE")
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .build()
            val id = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
            nm.notify(id, notification)
            okJson("notificationId" to id)
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("NOTIFICATION_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    private fun ensureNotificationChannel(channelId: String = NOTIFICATION_CHANNEL_ID) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(channelId) != null) return
        val channel = NotificationChannel(
            channelId,
            "Mini-App Notifications",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications from mini-apps"
        }
        nm.createNotificationChannel(channel)
    }

    // ============================================================================
    // System: vibrate, flashlight, alarm
    // ============================================================================

    @JavascriptInterface
    fun vibrate(durationMs: Long): String {
        if (!isDeclared(MiniAppNativeApi.VIBRATE)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("VIBRATE"))
        }
        if (!hasPermission(Manifest.permission.VIBRATE)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(Manifest.permission.VIBRATE))
        }
        return try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) {
                return errJson("VIBRATOR_UNAVAILABLE")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
            okJson("durationMs" to durationMs)
        } catch (e: Throwable) {
            errJson("VIBRATE_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    @JavascriptInterface
    fun setFlashlight(on: Boolean): String {
        if (!isDeclared(MiniAppNativeApi.FLASHLIGHT)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("FLASHLIGHT"))
        }
        if (!hasPermission(Manifest.permission.CAMERA)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(Manifest.permission.CAMERA))
        }
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return errJson("CAMERA_SERVICE_UNAVAILABLE")
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                val characteristics = cm.getCameraCharacteristics(id)
                characteristics.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return errJson("NO_FLASH_AVAILABLE")
            cm.setTorchMode(cameraId, on)
            okJson("on" to on, "cameraId" to cameraId)
        } catch (e: Throwable) {
            errJson("FLASHLIGHT_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    @JavascriptInterface
    fun setAlarm(triggerAtMillis: Long, label: String? = null): String {
        if (!isDeclared(MiniAppNativeApi.ALARM_SET)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("ALARM_SET"))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasPermission(Manifest.permission.SCHEDULE_EXACT_ALARM)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(Manifest.permission.SCHEDULE_EXACT_ALARM))
        }
        return try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                ?: return errJson("ALARM_SERVICE_UNAVAILABLE")
            val intent = Intent("com.ai.assistance.operit.MINIAPP_ALARM").apply {
                putExtra("label", label ?: "")
                putExtra("triggerAt", triggerAtMillis)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                ("miniapp_alarm_$triggerAtMillis").hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            okJson("triggerAt" to triggerAtMillis, "label" to (label ?: ""))
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("ALARM_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Communication: SMS, call log, phone state
    // ============================================================================

    @JavascriptInterface
    fun sendSms(to: String, body: String): String {
        if (!isDeclared(MiniAppNativeApi.SMS_SEND)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("SMS_SEND"))
        }
        if (!hasPermission(Manifest.permission.SEND_SMS)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(Manifest.permission.SEND_SMS))
        }
        return try {
            // SECURITY: Open the SMS app with pre-filled message instead of sending
            // silently via SmsManager. This ensures the user sees and confirms the
            // message before it is sent — prevents malicious mini-apps from sending
            // SMS without consent.
            val uri = Uri.parse("smsto:${Uri.encode(to)}")
            val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                putExtra("sms_body", body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            okJson("to" to to, "bodyLength" to body.length, "note" to "Opened SMS app for user confirmation")
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("SMS_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * Initiate a phone call via the system dialer. The user must press the
     * call button to actually start the call. For a fully automated call, a
     * separate CALL_PHONE permission would be needed — the user can add it
     * to [MiniAppNativeApi] later if needed.
     */
    @JavascriptInterface
    fun dialNumber(number: String): String {
        if (!isDeclared(MiniAppNativeApi.SMS_SEND)) {
            // Reuse the SMS_SEND gate for phone calls — both are communication APIs.
            // If the mini-app hasn't declared communication permissions, block it.
            return errJson("API_NOT_DECLARED", "required" to listOf("SMS_SEND"))
        }
        return try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            okJson("number" to number)
        } catch (e: Throwable) {
            errJson("DIAL_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Sensors
    // ============================================================================

    /**
     * Read a single value from a sensor. Supports: light, proximity, pressure,
     * step_counter, accelerometer, gyroscope. Blocks up to [timeoutMs] for the
     * first reading, then returns the captured value.
     *
     * For step counter, returns the cumulative step count since device boot.
     */
    @JavascriptInterface
    fun getSensorReading(sensorType: String, timeoutMs: Int = 500): String {
        val required: MiniAppNativeApi = when (sensorType.lowercase().trim()) {
            "light" -> MiniAppNativeApi.SENSOR_LIGHT
            "proximity" -> MiniAppNativeApi.SENSOR_PROXIMITY
            "pressure", "barometer" -> MiniAppNativeApi.SENSOR_BAROMETER
            "step_counter", "steps" -> MiniAppNativeApi.SENSOR_STEP_COUNTER
            "accelerometer" -> MiniAppNativeApi.SENSOR_ACCELEROMETER
            "gyroscope" -> MiniAppNativeApi.SENSOR_GYROSCOPE
            else -> return errJson("UNKNOWN_SENSOR", "supported" to listOf("light", "proximity", "pressure", "step_counter", "accelerometer", "gyroscope"))
        }
        if (!isDeclared(required)) {
            return errJson("API_NOT_DECLARED", "required" to listOf(required.id))
        }
        if (required.androidPermissions.isNotEmpty() &&
            required.androidPermissions.any { !hasPermission(it) }
        ) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to required.androidPermissions.toList())
        }
        return try {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                ?: return errJson("SENSOR_SERVICE_UNAVAILABLE")
            val sensor: Sensor? = when (sensorType.lowercase().trim()) {
                "light" -> sm.getDefaultSensor(Sensor.TYPE_LIGHT)
                "proximity" -> sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
                "pressure", "barometer" -> sm.getDefaultSensor(Sensor.TYPE_PRESSURE)
                "step_counter", "steps" -> sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
                "accelerometer" -> sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                "gyroscope" -> sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
                else -> null
            } ?: return errJson("SENSOR_NOT_PRESENT", "sensor" to sensorType)
            val latch = CountDownLatch(1)
            val ref = arrayOfNulls<FloatArray>(1)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    if (event != null) {
                        ref[0] = event.values.copyOf()
                        latch.countDown()
                    }
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            try {
                latch.await(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            } finally {
                sm.unregisterListener(listener)
            }
            val values = ref[0]
                ?: return errJson("SENSOR_TIMEOUT", "sensor" to sensorType, "timeoutMs" to timeoutMs)
            okJson(
                "sensor" to sensorType,
                "values" to JSONArray(values.toList()),
                "accuracy" to (sensor?.name ?: sensorType)
            )
        } catch (e: Throwable) {
            errJson("SENSOR_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Health: step count (uses built-in step counter sensor as the simple
    // primary path; Health Connect can be added later by extending the
    // permission and adding a HealthConnectClient integration)
    // ============================================================================

    @JavascriptInterface
    fun getSteps(sinceMs: Long? = null): String {
        if (!isDeclared(MiniAppNativeApi.HEALTH_STEPS) && !isDeclared(MiniAppNativeApi.SENSOR_STEP_COUNTER)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("HEALTH_STEPS", "SENSOR_STEP_COUNTER"))
        }
        if (!hasPermission(Manifest.permission.ACTIVITY_RECOGNITION)) {
            return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(Manifest.permission.ACTIVITY_RECOGNITION))
        }
        // Same implementation as getSensorReading("step_counter")
        return getSensorReading("step_counter")
    }

    // ============================================================================
    // Bluetooth (basic info; full BLE scan requires runtime permissions and
    // longer-lived ScanCallback setup, which can be added later)
    // ============================================================================

    @SuppressLint("MissingPermission")
    @JavascriptInterface
    fun getBluetoothInfo(): String {
        if (!isDeclared(MiniAppNativeApi.BLUETOOTH) && !isDeclared(MiniAppNativeApi.BLUETOOTH_LE)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("BLUETOOTH", "BLUETOOTH_LE"))
        }
        return try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                ?: return errJson("BLUETOOTH_SERVICE_UNAVAILABLE")
            val adapter: BluetoothAdapter? = bm.adapter
            if (adapter == null) {
                return errJson("BLUETOOTH_UNAVAILABLE")
            }
            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Manifest.permission.BLUETOOTH_CONNECT
            } else {
                Manifest.permission.BLUETOOTH
            }
            if (!hasPermission(perm)) {
                return errJson("PERMISSION_DENIED", "requiredPermissions" to listOf(perm))
            }
            okJson(
                "isEnabled" to adapter.isEnabled,
                "name" to (adapter.name ?: ""),
                "address" to (adapter.address ?: ""),
                "isDiscovering" to adapter.isDiscovering,
                "scanMode" to adapter.scanMode
            )
        } catch (e: SecurityException) {
            errJson("PERMISSION_DENIED", "note" to e.message)
        } catch (e: Throwable) {
            errJson("BLUETOOTH_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // NFC
    // ============================================================================

    @JavascriptInterface
    fun isNfcAvailable(): String {
        if (!isDeclared(MiniAppNativeApi.NFC)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("NFC"))
        }
        val adapter = NfcAdapter.getDefaultAdapter(context)
        return okJson(
            "available" to (adapter != null),
            "enabled" to (adapter?.isEnabled == true)
        )
    }

    // ============================================================================
    // Storage (within the app's private files dir — full SAF/SAF-bookmark
    // flows are handled by separate tools and the WebView can already
    // access http://localhost:8095/mini_app/...)
    // ============================================================================

    @JavascriptInterface
    fun writePrivateFile(fileName: String, contentBase64: String, mimeType: String = "text/plain"): String {
        if (!isDeclared(MiniAppNativeApi.STORAGE_WRITE)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("STORAGE_WRITE"))
        }
        if (fileName.contains("/") || fileName.contains("..") || fileName.startsWith(".")) {
            return errJson("INVALID_FILENAME", "note" to "fileName must be a plain basename (no path separators or leading dot)")
        }
        return try {
            val bytes = Base64.decode(contentBase64, Base64.DEFAULT)
            val file = File(context.filesDir, fileName)
            file.writeBytes(bytes)
            okJson("fileName" to fileName, "size" to bytes.size, "mime" to mimeType)
        } catch (e: Throwable) {
            errJson("WRITE_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    @JavascriptInterface
    fun readPrivateFile(fileName: String): String {
        if (!isDeclared(MiniAppNativeApi.STORAGE_READ)) {
            return errJson("API_NOT_DECLARED", "required" to listOf("STORAGE_READ"))
        }
        if (fileName.contains("/") || fileName.contains("..") || fileName.startsWith(".")) {
            return errJson("INVALID_FILENAME")
        }
        return try {
            val file = File(context.filesDir, fileName)
            if (!file.exists()) return errJson("FILE_NOT_FOUND", "fileName" to fileName)
            val bytes = file.readBytes()
            okJson(
                "fileName" to fileName,
                "contentBase64" to Base64.encodeToString(bytes, Base64.NO_WRAP),
                "size" to bytes.size
            )
        } catch (e: Throwable) {
            errJson("READ_ERROR", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private fun isDeclared(api: MiniAppNativeApi): Boolean = enabledApis.contains(api.id)

    private fun hasPermission(androidPermission: String): Boolean =
        ContextCompat.checkSelfPermission(context, androidPermission) == PackageManager.PERMISSION_GRANTED
}
