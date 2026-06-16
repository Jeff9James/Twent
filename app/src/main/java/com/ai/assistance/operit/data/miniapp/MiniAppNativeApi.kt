package com.ai.assistance.operit.data.miniapp

import android.Manifest
import kotlinx.serialization.Serializable

/**
 * Catalog of every Android API that a mini-app can request.
 *
 * This is the **single source of truth** for:
 * - The list of native APIs exposed to the LLM (via `create_mini_app.native_apis` and
 *   `refine_mini_app.add_native_apis` parameters)
 * - The list of native APIs surfaced to the mini-app's JavaScript runtime
 *   (via `window.OperitMiniApp.native.<namespace>.<method>`)
 * - The mapping from a friendly API id (`HEALTH_STEPS`, `LOCATION_FINE`, ...) to the
 *   Android `Manifest.permission` constants needed to use it
 * - The mapping from a friendly API id to the WebView `PermissionRequest.RESOURCE_*`
 *   web permission name (when one exists)
 *
 * Adding a new API to the catalog automatically:
 * - Makes it available to the LLM (it appears in the system prompt)
 * - Adds the corresponding permission(s) to the mini-app manifest when requested
 * - Adds a JavaScript method under `OperitMiniApp.native.<jsNamespace>` (when the
 *   matching native bridge method is implemented in `MiniAppNativeBridge.kt`)
 *
 * The LLM-facing ids are stable strings (NOT localized) — do not rename them
 * without a migration plan, since the agent may have stored mini-apps that
 * reference them.
 */
@Serializable
enum class MiniAppNativeApi(
    val id: String,
    val displayName: String,
    val description: String,
    val category: NativeApiCategory,
    val androidPermissions: Set<String>,
    val webPermission: String? = null,
    val jsNamespace: String,
    val jsMethod: String
) {
    // ─── Location ────────────────────────────────────────────────────────────
    LOCATION_FINE(
        id = "LOCATION_FINE",
        displayName = "Precise Location (GPS)",
        description = "Access the device's precise GPS location. Requires foreground permission grant.",
        category = NativeApiCategory.LOCATION,
        androidPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
        webPermission = "geolocation",
        jsNamespace = "location",
        jsMethod = "getCurrent"
    ),
    LOCATION_COARSE(
        id = "LOCATION_COARSE",
        displayName = "Coarse Location",
        description = "Access the device's approximate (network-based) location.",
        category = NativeApiCategory.LOCATION,
        androidPermissions = setOf(Manifest.permission.ACCESS_COARSE_LOCATION),
        webPermission = "geolocation",
        jsNamespace = "location",
        jsMethod = "getCurrent"
    ),

    // ─── Camera / Microphone ─────────────────────────────────────────────────
    CAMERA(
        id = "CAMERA",
        displayName = "Camera",
        description = "Take photos and record video via the device camera.",
        category = NativeApiCategory.CAMERA,
        androidPermissions = setOf(Manifest.permission.CAMERA),
        webPermission = "camera",
        jsNamespace = "camera",
        jsMethod = "takePhoto"
    ),
    MICROPHONE(
        id = "MICROPHONE",
        displayName = "Microphone",
        description = "Record audio from the device microphone.",
        category = NativeApiCategory.AUDIO,
        androidPermissions = setOf(Manifest.permission.RECORD_AUDIO),
        webPermission = "microphone",
        jsNamespace = "microphone",
        jsMethod = "record"
    ),

    // ─── Storage ─────────────────────────────────────────────────────────────
    STORAGE_READ(
        id = "STORAGE_READ",
        displayName = "Read Storage",
        description = "Read files from device storage (scoped storage on Android 10+).",
        category = NativeApiCategory.STORAGE,
        androidPermissions = setOf(Manifest.permission.READ_EXTERNAL_STORAGE),
        jsNamespace = "storage",
        jsMethod = "readFile"
    ),
    STORAGE_WRITE(
        id = "STORAGE_WRITE",
        displayName = "Write Storage",
        description = "Write files to device storage (scoped storage on Android 10+).",
        category = NativeApiCategory.STORAGE,
        androidPermissions = setOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
        jsNamespace = "storage",
        jsMethod = "writeFile"
    ),
    STORAGE_MANAGE(
        id = "STORAGE_MANAGE",
        displayName = "Manage All Storage",
        description = "Full access to device storage (MANAGE_EXTERNAL_STORAGE — restricted by Play Store).",
        category = NativeApiCategory.STORAGE,
        androidPermissions = setOf(Manifest.permission.MANAGE_EXTERNAL_STORAGE),
        jsNamespace = "storage",
        jsMethod = "listFiles"
    ),

    // ─── Media (Android 13+ scoped) ──────────────────────────────────────────
    MEDIA_IMAGES(
        id = "MEDIA_IMAGES",
        displayName = "Photos (MediaStore)",
        description = "Read the user's photo library via MediaStore.Images.",
        category = NativeApiCategory.MEDIA,
        androidPermissions = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            setOf(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            setOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        },
        jsNamespace = "media",
        jsMethod = "pickImage"
    ),
    MEDIA_VIDEO(
        id = "MEDIA_VIDEO",
        displayName = "Videos (MediaStore)",
        description = "Read the user's video library via MediaStore.Video.",
        category = NativeApiCategory.MEDIA,
        androidPermissions = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            setOf(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            setOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        },
        jsNamespace = "media",
        jsMethod = "pickVideo"
    ),
    MEDIA_AUDIO(
        id = "MEDIA_AUDIO",
        displayName = "Audio (MediaStore)",
        description = "Read the user's audio library via MediaStore.Audio.",
        category = NativeApiCategory.MEDIA,
        androidPermissions = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            setOf(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            setOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        },
        jsNamespace = "media",
        jsMethod = "pickAudio"
    ),

    // ─── Contacts ────────────────────────────────────────────────────────────
    CONTACTS_READ(
        id = "CONTACTS_READ",
        displayName = "Read Contacts",
        description = "Read the device's contact list (name, phone, email).",
        category = NativeApiCategory.COMMUNICATION,
        androidPermissions = setOf(Manifest.permission.READ_CONTACTS),
        jsNamespace = "contacts",
        jsMethod = "read"
    ),
    CONTACTS_WRITE(
        id = "CONTACTS_WRITE",
        displayName = "Write Contacts",
        description = "Add or update entries in the device's contact list.",
        category = NativeApiCategory.COMMUNICATION,
        androidPermissions = setOf(Manifest.permission.WRITE_CONTACTS),
        jsNamespace = "contacts",
        jsMethod = "add"
    ),

    // ─── Calendar ────────────────────────────────────────────────────────────
    CALENDAR_READ(
        id = "CALENDAR_READ",
        displayName = "Read Calendar",
        description = "Read calendar events from the device's calendar provider.",
        category = NativeApiCategory.COMMUNICATION,
        androidPermissions = setOf(Manifest.permission.READ_CALENDAR),
        jsNamespace = "calendar",
        jsMethod = "read"
    ),
    CALENDAR_WRITE(
        id = "CALENDAR_WRITE",
        displayName = "Write Calendar",
        description = "Add, modify, or delete calendar events.",
        category = NativeApiCategory.COMMUNICATION,
        androidPermissions = setOf(Manifest.permission.WRITE_CALENDAR),
        jsNamespace = "calendar",
        jsMethod = "add"
    ),

    // ─── SMS / Call ──────────────────────────────────────────────────────────
    SMS_READ(
        id = "SMS_READ",
        displayName = "Read SMS",
        description = "Read SMS messages from the device inbox.",
        category = NativeApiCategory.COMMUNICATION,
        androidPermissions = setOf(Manifest.permission.READ_SMS),
        jsNamespace = "communication",
        jsMethod = "readSms"
    ),
    SMS_SEND(
        id = "SMS_SEND",
        displayName = "Send SMS",
        description = "Send an SMS message from the device.",
        category = NativeApiCategory.COMMUNICATION,
        androidPermissions = setOf(Manifest.permission.SEND_SMS),
        jsNamespace = "communication",
        jsMethod = "sendSms"
    ),
    CALL_LOG(
        id = "CALL_LOG",
        displayName = "Call Log",
        description = "Read recent call history.",
        category = NativeApiCategory.COMMUNICATION,
        androidPermissions = setOf(Manifest.permission.READ_CALL_LOG),
        jsNamespace = "communication",
        jsMethod = "readCallLog"
    ),
    PHONE_STATE(
        id = "PHONE_STATE",
        displayName = "Phone State",
        description = "Read phone state (IMEI, subscriber ID, signal, call state).",
        category = NativeApiCategory.COMMUNICATION,
        androidPermissions = setOf(Manifest.permission.READ_PHONE_STATE),
        jsNamespace = "communication",
        jsMethod = "getPhoneState"
    ),

    // ─── Notifications ───────────────────────────────────────────────────────
    NOTIFICATIONS(
        id = "NOTIFICATIONS",
        displayName = "Notifications",
        description = "Show system notifications in the notification tray.",
        category = NativeApiCategory.SYSTEM,
        androidPermissions = setOf(Manifest.permission.POST_NOTIFICATIONS),
        webPermission = "notifications",
        jsNamespace = "notifications",
        jsMethod = "show"
    ),

    // ─── Battery ─────────────────────────────────────────────────────────────
    BATTERY(
        id = "BATTERY",
        displayName = "Battery",
        description = "Read battery level, charging state, and battery health.",
        category = NativeApiCategory.DEVICE,
        androidPermissions = emptySet(),
        jsNamespace = "battery",
        jsMethod = "getLevel"
    ),

    // ─── Network / Wi-Fi ─────────────────────────────────────────────────────
    NETWORK_STATE(
        id = "NETWORK_STATE",
        displayName = "Network State",
        description = "Read connectivity info (online/offline, type, signal).",
        category = NativeApiCategory.DEVICE,
        androidPermissions = setOf(Manifest.permission.ACCESS_NETWORK_STATE),
        jsNamespace = "network",
        jsMethod = "getInfo"
    ),
    WIFI_INFO(
        id = "WIFI_INFO",
        displayName = "Wi-Fi Info",
        description = "Read Wi-Fi SSID, BSSID, link speed, and signal strength.",
        category = NativeApiCategory.DEVICE,
        androidPermissions = setOf(
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.ACCESS_WIFI_STATE
        ),
        jsNamespace = "network",
        jsMethod = "getWifi"
    ),

    // ─── Bluetooth / NFC ─────────────────────────────────────────────────────
    BLUETOOTH(
        id = "BLUETOOTH",
        displayName = "Bluetooth (Classic)",
        description = "Discover and pair with classic Bluetooth devices.",
        category = NativeApiCategory.CONNECTIVITY,
        androidPermissions = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            setOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            setOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
        },
        jsNamespace = "bluetooth",
        jsMethod = "getDevices"
    ),
    BLUETOOTH_LE(
        id = "BLUETOOTH_LE",
        displayName = "Bluetooth Low Energy",
        description = "Scan and connect to BLE peripherals (heart-rate monitors, beacons, etc.).",
        category = NativeApiCategory.CONNECTIVITY,
        androidPermissions = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            setOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            setOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
        },
        jsNamespace = "bluetooth",
        jsMethod = "scanLe"
    ),
    NFC(
        id = "NFC",
        displayName = "NFC",
        description = "Read NFC tags and HCE data.",
        category = NativeApiCategory.CONNECTIVITY,
        androidPermissions = emptySet(), // NFC permission is declared as <uses-feature>
        jsNamespace = "nfc",
        jsMethod = "readTag"
    ),

    // ─── Sensors ─────────────────────────────────────────────────────────────
    SENSOR_ACCELEROMETER(
        id = "SENSOR_ACCELEROMETER",
        displayName = "Accelerometer",
        description = "Read accelerometer (linear acceleration + gravity).",
        category = NativeApiCategory.SENSORS,
        androidPermissions = setOf(Manifest.permission.HIGH_SAMPLING_RATE_SENSORS),
        jsNamespace = "sensors",
        jsMethod = "getReading"
    ),
    SENSOR_GYROSCOPE(
        id = "SENSOR_GYROSCOPE",
        displayName = "Gyroscope",
        description = "Read gyroscope (rotation rate).",
        category = NativeApiCategory.SENSORS,
        androidPermissions = setOf(Manifest.permission.HIGH_SAMPLING_RATE_SENSORS),
        jsNamespace = "sensors",
        jsMethod = "getReading"
    ),
    SENSOR_LIGHT(
        id = "SENSOR_LIGHT",
        displayName = "Ambient Light",
        description = "Read ambient light sensor (lux).",
        category = NativeApiCategory.SENSORS,
        androidPermissions = emptySet(),
        jsNamespace = "sensors",
        jsMethod = "getReading"
    ),
    SENSOR_PROXIMITY(
        id = "SENSOR_PROXIMITY",
        displayName = "Proximity",
        description = "Read proximity sensor (distance in cm).",
        category = NativeApiCategory.SENSORS,
        androidPermissions = emptySet(),
        jsNamespace = "sensors",
        jsMethod = "getReading"
    ),
    SENSOR_BAROMETER(
        id = "SENSOR_BAROMETER",
        displayName = "Barometer (Pressure)",
        description = "Read barometric pressure sensor (hPa).",
        category = NativeApiCategory.SENSORS,
        androidPermissions = emptySet(),
        jsNamespace = "sensors",
        jsMethod = "getReading"
    ),
    SENSOR_STEP_COUNTER(
        id = "SENSOR_STEP_COUNTER",
        displayName = "Step Counter (built-in)",
        description = "Read the device's built-in step counter sensor. Works without Health Connect on devices that have the sensor.",
        category = NativeApiCategory.HEALTH,
        androidPermissions = setOf(Manifest.permission.ACTIVITY_RECOGNITION),
        jsNamespace = "health",
        jsMethod = "getStepsFromSensor"
    ),

    // ─── Health Connect / Google Fit ─────────────────────────────────────────
    HEALTH_STEPS(
        id = "HEALTH_STEPS",
        displayName = "Health: Steps",
        description = "Read step count from Health Connect (or step counter sensor fallback).",
        category = NativeApiCategory.HEALTH,
        androidPermissions = setOf(Manifest.permission.ACTIVITY_RECOGNITION),
        jsNamespace = "health",
        jsMethod = "getSteps"
    ),
    HEALTH_HEARTRATE(
        id = "HEALTH_HEARTRATE",
        displayName = "Health: Heart Rate",
        description = "Read heart rate samples from Health Connect / BLE heart-rate monitors.",
        category = NativeApiCategory.HEALTH,
        androidPermissions = setOf(Manifest.permission.BODY_SENSORS),
        jsNamespace = "health",
        jsMethod = "getHeartRate"
    ),
    HEALTH_SLEEP(
        id = "HEALTH_SLEEP",
        displayName = "Health: Sleep",
        description = "Read sleep session data from Health Connect.",
        category = NativeApiCategory.HEALTH,
        androidPermissions = setOf(Manifest.permission.ACTIVITY_RECOGNITION),
        jsNamespace = "health",
        jsMethod = "getSleep"
    ),
    HEALTH_DISTANCE(
        id = "HEALTH_DISTANCE",
        displayName = "Health: Distance",
        description = "Read distance walked/run from Health Connect.",
        category = NativeApiCategory.HEALTH,
        androidPermissions = setOf(Manifest.permission.ACTIVITY_RECOGNITION),
        jsNamespace = "health",
        jsMethod = "getDistance"
    ),
    HEALTH_CALORIES(
        id = "HEALTH_CALORIES",
        displayName = "Health: Calories",
        description = "Read active calories burned from Health Connect.",
        category = NativeApiCategory.HEALTH,
        androidPermissions = setOf(Manifest.permission.ACTIVITY_RECOGNITION),
        jsNamespace = "health",
        jsMethod = "getCalories"
    ),

    // ─── System-level ────────────────────────────────────────────────────────
    VIBRATE(
        id = "VIBRATE",
        displayName = "Vibrate",
        description = "Trigger the device's vibrator for a specified duration.",
        category = NativeApiCategory.SYSTEM,
        androidPermissions = setOf(Manifest.permission.VIBRATE),
        jsNamespace = "system",
        jsMethod = "vibrate"
    ),
    FLASHLIGHT(
        id = "FLASHLIGHT",
        displayName = "Flashlight",
        description = "Turn the device's camera flash on or off as a flashlight.",
        category = NativeApiCategory.SYSTEM,
        androidPermissions = setOf(Manifest.permission.CAMERA),
        jsNamespace = "system",
        jsMethod = "setFlashlight"
    ),
    ALARM_SET(
        id = "ALARM_SET",
        displayName = "Set Alarm",
        description = "Schedule a system alarm or exact alarm.",
        category = NativeApiCategory.SYSTEM,
        androidPermissions = setOf(Manifest.permission.SCHEDULE_EXACT_ALARM),
        jsNamespace = "system",
        jsMethod = "setAlarm"
    );

    companion object {
        /** Lookup by LLM-facing id. */
        val BY_ID: Map<String, MiniAppNativeApi> = entries.associateBy { it.id }

        /** Lookup by web permission name (used by WebChromeClient.onPermissionRequest). */
        val BY_WEB_PERMISSION: Map<String, List<MiniAppNativeApi>> = entries
            .filter { it.webPermission != null }
            .groupBy { it.webPermission!! }

        /**
         * Resolve a CSV of api ids (e.g. from a tool parameter) to the set of
         * MiniAppNativeApi entries. Unknown ids are silently dropped.
         */
        fun fromCsv(csv: String?): Set<MiniAppNativeApi> {
            if (csv.isNullOrBlank()) return emptySet()
            return csv.split(",", ";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { BY_ID[it] }
                .toSet()
        }

        /**
         * Union the Android permissions required by a set of API ids.
         */
        fun resolveAndroidPermissions(apiIds: Set<MiniAppNativeApi>): Set<String> {
            return apiIds.flatMap { it.androidPermissions }.toSet()
        }
    }
}

/**
 * High-level category for the LLM-facing docs and for UI grouping.
 */
@Serializable
enum class NativeApiCategory {
    LOCATION,
    CAMERA,
    AUDIO,
    STORAGE,
    MEDIA,
    COMMUNICATION,
    HEALTH,
    SENSORS,
    DEVICE,
    CONNECTIVITY,
    SYSTEM
}
