package com.twent.core.tools.defaultTool.standard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import androidx.core.app.NotificationCompat
import com.twent.util.AppLogger
import com.twent.core.tools.AppListData
import com.twent.core.tools.AppOperationData
import com.twent.core.tools.LocationData
import com.twent.core.tools.NotificationData
import com.twent.core.tools.StringResultData
import com.twent.core.tools.SystemSettingData
import com.twent.core.tools.system.AndroidShellExecutor
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.content.pm.PackageManager
import android.content.pm.ApplicationInfo
import android.app.ActivityManager
import android.content.ComponentName
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import java.io.File
import com.twent.services.notification.OperitNotificationStore
import com.twent.R

open class StandardSystemOperationTools(private val context: Context) {

    companion object {
        private const val TAG = "SystemOperationTools"

        private const val AI_REPLY_CHANNEL_ID = "AI_REPLY_CHANNEL"
        private const val AI_REPLY_CHANNEL_NAME = "Chat Completion Reminder"
    }

    open suspend fun toast(tool: AITool): ToolResult {
        val message = tool.parameters.find { it.name == "message" }?.value
        if (message.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide message parameter"
            )
        }

        return try {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
            }
            ToolResult(toolName = tool.name, success = true, result = StringResultData("OK"))
        } catch (e: Exception) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Toast failed: ${e.message}"
            )
        }
    }

    open suspend fun sendNotification(tool: AITool): ToolResult {
        val title = tool.parameters.find { it.name == "title" }?.value?.takeIf { it.isNotBlank() } ?: "Notification"
        val message = tool.parameters.find { it.name == "message" }?.value
        if (message.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide message parameter"
            )
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = NotificationChannel(
                    AI_REPLY_CHANNEL_ID,
                    AI_REPLY_CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                )
                manager.createNotificationChannel(channel)
            }

            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            val pendingIntent = if (launchIntent != null) {
                PendingIntent.getActivity(
                    context,
                    0,
                    launchIntent,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    } else {
                        PendingIntent.FLAG_UPDATE_CURRENT
                    }
                )
            } else {
                null
            }

            val builder =
                NotificationCompat.Builder(context, AI_REPLY_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(title)
                    .setContentText(message.take(100))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setAutoCancel(true)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))

            if (pendingIntent != null) {
                builder.setContentIntent(pendingIntent)
            }

            val notification = builder.build()
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val id = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
            manager.notify(id, notification)

            ToolResult(toolName = tool.name, success = true, result = StringResultData("OK"))
        } catch (e: SecurityException) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to send notification (missing permission): ${e.message}"
            )
        } catch (e: Exception) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to send notification: ${e.message}"
            )
        }
    }

    open suspend fun modifySystemSetting(tool: AITool): ToolResult {
        val setting = tool.parameters.find { it.name == "setting" }?.value ?: ""
        val value = tool.parameters.find { it.name == "value" }?.value ?: ""
        val namespace = tool.parameters.find { it.name == "namespace" }?.value ?: "system"

        if (setting.isBlank() || value.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide setting and value parameters"
            )
        }

        val validNamespaces = listOf("system", "secure", "global")
        if (!validNamespaces.contains(namespace)) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Namespace must be one of: ${validNamespaces.joinToString(", ")}"
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "No permission to modify system settings. Settings page opened for you, please grant WRITE_SETTINGS permission and retry."
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "opensettingsfailed", e)
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "No permission to modify system settings and cannot open settings page: ${e.message}"
                )
            }
        }

        return try {
            when (namespace) {
                "system" -> Settings.System.putString(context.contentResolver, setting, value)
                "secure" -> Settings.Secure.putString(context.contentResolver, setting, value)
                "global" -> Settings.Global.putString(context.contentResolver, setting, value)
            }
            val resultData = SystemSettingData(namespace = namespace, setting = setting, value = value)
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "systemsettingswhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Security exception when modifying system settings: ${e.message}. This may require higher permissions."
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "systemsettingswhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error modifying system settings: ${e.message}"
            )
        }
    }

    open suspend fun getSystemSetting(tool: AITool): ToolResult {
        val setting = tool.parameters.find { it.name == "setting" }?.value ?: ""
        val namespace = tool.parameters.find { it.name == "namespace" }?.value ?: "system"

        if (setting.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide setting parameter"
            )
        }

        val validNamespaces = listOf("system", "secure", "global")
        if (!validNamespaces.contains(namespace)) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Namespace must be one of: ${validNamespaces.joinToString(", ")}"
            )
        }

        return try {
            val value = when (namespace) {
                "system" -> Settings.System.getString(context.contentResolver, setting)
                "secure" -> Settings.Secure.getString(context.contentResolver, setting)
                "global" -> Settings.Global.getString(context.contentResolver, setting)
                else -> null
            }

            if (value != null) {
                val resultData = SystemSettingData(namespace = namespace, setting = setting, value = value)
                ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
            } else {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to get setting: setting '$setting' not found in namespace '$namespace'."
                )
            }
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "getsystemsettingswhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Security exception when getting system settings: ${e.message}. This may require higher permissions."
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "getsystemsettingswhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error getting system settings: ${e.message}"
            )
        }
    }

    open suspend fun installApp(tool: AITool): ToolResult {
        val apkPath = tool.parameters.find { it.name == "path" }?.value ?: ""

        if (apkPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = context.getString(R.string.sys_op_must_provide_apk_path)
            )
        }

        val file = File(apkPath)
        if (!file.exists()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "APK file does not exist: $apkPath"
            )
        }

        return try {
            val intent = Intent(Intent.ACTION_VIEW)
            val uri = Uri.fromFile(file)
            intent.setDataAndType(uri, "application/vnd.android.package-archive")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(intent)

            val resultData = AppOperationData(
                operationType = "install_request",
                packageName = apkPath,
                success = true,
                details = context.getString(R.string.sys_op_install_request_sent)
            )
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: Exception) {
            AppLogger.e(TAG, "requestinstallappwhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error requesting app installation: ${e.message}"
            )
        }
    }

    open suspend fun uninstallApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        try {
            context.packageManager.getPackageInfo(packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "App not installed: $packageName"
            )
        }

        return try {
            val intent = Intent(Intent.ACTION_DELETE)
            intent.data = Uri.parse("package:$packageName")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)

            val resultData = AppOperationData(
                operationType = "uninstall_request",
                packageName = packageName,
                success = true,
                details = context.getString(R.string.sys_op_uninstall_request_sent)
            )
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: Exception) {
            AppLogger.e(TAG, "requestuninstallappwhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error requesting app uninstallation: ${e.message}"
            )
        }
    }

    suspend fun listInstalledApps(tool: AITool): ToolResult {
        val includeSystemApps =
                tool.parameters.find { it.name == "include_system_apps" }?.value?.toBoolean()
                        ?: false
        return try {
            val pm = context.packageManager
            val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            val appDetails = mutableListOf<String>()

            apps.forEach { appInfo ->
                val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (includeSystemApps || !isSystemApp) {
                    val packageName = appInfo.packageName
                    val appName =
                            try {
                                appInfo.loadLabel(pm).toString()
                            } catch (e: Exception) {
                                AppLogger.w(
                                        TAG,
                                        "Failed to load application label for $packageName",
                                        e
                                )
                                packageName
                            }
                    appDetails.add("$appName ($packageName)")
                }
            }

            val sortedAppDetails = appDetails.sorted()
            val resultData = AppListData(
                includesSystemApps = includeSystemApps, 
                packages = sortedAppDetails
            )
            
            ToolResult(toolName = tool.name, success = true, result = resultData)
        } catch (e: Exception) {
            AppLogger.e(TAG, "getinstalledapplistwhenoutwrong", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to get app list: ${e.message}"
            )
        }
    }

    open suspend fun startApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
        val activityName = tool.parameters.find { it.name == "activity" }?.value ?: ""

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        return try {
            val intent: Intent? = if (activityName.isBlank()) {
                context.packageManager.getLaunchIntentForPackage(packageName)
            } else {
                Intent(Intent.ACTION_MAIN).also {
                    it.addCategory(Intent.CATEGORY_LAUNCHER)
                    it.component = ComponentName(packageName, activityName)
                }
            }

            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                val details = if (activityName.isNotBlank()) "Activity: $activityName" else ""
                val resultData = AppOperationData(
                    operationType = "start",
                    packageName = packageName,
                    success = true,
                    details = details
                )
                ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
            } else {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to start app: Cannot find app launch Intent. Please check package name or Activity name."
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "startappwhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error starting app: ${e.message}"
            )
        }
    }

    /** stopappprogram */
    open suspend fun stopApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        return try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            activityManager.killBackgroundProcesses(packageName)
            val resultData = AppOperationData(
                operationType = "stop",
                packageName = packageName,
                success = true,
                details = context.getString(R.string.sys_op_stop_app_requested)
            )
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "stopappwhenoutnowsafeexception", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to stop app: ${e.message}. Requires KILL_BACKGROUND_PROCESSES permission."
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "stopappwhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error stopping app: ${e.message}"
            )
        }
    }

    open suspend fun getNotifications(tool: AITool): ToolResult {
        val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull() ?: 10
        val includeOngoing =
            tool.parameters.find { it.name == "include_ongoing" }?.value?.toBoolean() ?: false

        val enabledListeners =
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: ""
        val myPackageName = context.packageName

        val hasNotificationAccess = enabledListeners
            .split(":")
            .asSequence()
            .mapNotNull { ComponentName.unflattenFromString(it) }
            .any { it.packageName == myPackageName }

        if (!hasNotificationAccess) {
            try {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                AppLogger.e(TAG, "opennotifyusingsettingsfailed", e)
            }

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Cannot read notifications. This app needs to be authorized as a Notification Listener Service."
            )
        }

        return try {
            val notifications = OperitNotificationStore.snapshot(
                limit = limit,
                includeOngoing = includeOngoing
            )
            val resultData = NotificationData(
                notifications = notifications,
                timestamp = System.currentTimeMillis()
            )
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: Exception) {
            AppLogger.e(TAG, "getnotifywhenoutwrong", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error getting notifications: ${e.message}"
            )
        }
    }

    suspend fun getDeviceLocation(tool: AITool): ToolResult {
        val timeout = tool.parameters.find { it.name == "timeout" }?.value?.toIntOrNull() ?: 10
        val highAccuracy =
                tool.parameters.find { it.name == "high_accuracy" }?.value?.toBoolean() ?: false
        val includeAddress =
                tool.parameters.find { it.name == "include_address" }?.value?.toBoolean() ?: true

        return try {
            val hasFineLocationPermission =
                    context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED

            val hasCoarseLocationPermission =
                    context.checkSelfPermission(
                            android.Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

            if (!hasFineLocationPermission && !hasCoarseLocationPermission) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = context.getString(R.string.sys_op_location_permission_not_granted)
                )
            }

            val actualHighAccuracy = highAccuracy && hasFineLocationPermission

            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            val locationResult =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        kotlinx.coroutines.suspendCancellableCoroutine<Location?> { continuation ->
                            val locationManager =
                                    context.getSystemService(Context.LOCATION_SERVICE) as
                                            LocationManager

                            val provider =
                                    when {
                                        actualHighAccuracy &&
                                                locationManager.isProviderEnabled(
                                                        LocationManager.GPS_PROVIDER
                                                ) -> LocationManager.GPS_PROVIDER
                                        locationManager.isProviderEnabled(
                                                LocationManager.NETWORK_PROVIDER
                                        ) -> LocationManager.NETWORK_PROVIDER
                                        locationManager.isProviderEnabled(
                                                LocationManager.PASSIVE_PROVIDER
                                        ) -> LocationManager.PASSIVE_PROVIDER
                                        else -> null
                                    }

                            if (provider == null) {
                                continuation.resume(null) { AppLogger.e(TAG, "requestcancel", it) }
                                return@suspendCancellableCoroutine
                            }

                            val lastKnownLocation =
                                    try {
                                        if (actualHighAccuracy && hasFineLocationPermission) {
                                            locationManager.getLastKnownLocation(
                                                    LocationManager.GPS_PROVIDER
                                            )
                                                    ?: locationManager.getLastKnownLocation(
                                                            LocationManager.NETWORK_PROVIDER
                                                    )
                                        } else if (hasCoarseLocationPermission) {
                                            locationManager.getLastKnownLocation(
                                                    LocationManager.NETWORK_PROVIDER
                                            )
                                                    ?: locationManager.getLastKnownLocation(
                                                            LocationManager.PASSIVE_PROVIDER
                                                    )
                                        } else {
                                            null
                                        }
                                    } catch (e: SecurityException) {
                                        AppLogger.e(TAG, "getfinallyalreadyknowfailed", e)
                                        null
                                    }

                            if (lastKnownLocation != null &&
                                            System.currentTimeMillis() - lastKnownLocation.time <
                                                    10 * 60 * 1000
                            ) {
                                continuation.resume(lastKnownLocation) { AppLogger.e(TAG, "requestcancel", it) }
                                return@suspendCancellableCoroutine
                            }

                            val locationListener =
                                    object : android.location.LocationListener {
                                        override fun onLocationChanged(location: Location) {
                                            locationManager.removeUpdates(this)
                                            continuation.resume(location) {
                                                AppLogger.e(TAG, "requestcancel", it)
                                            }
                                        }

                                        override fun onProviderDisabled(provider: String) {
                                            if (!continuation.isCompleted) {
                                                if (lastKnownLocation != null) {
                                                    continuation.resume(lastKnownLocation) {
                                                        AppLogger.e(TAG, "requestcancel", it)
                                                    }
                                                } else {
                                                    continuation.resume(null) {
                                                        AppLogger.e(TAG, "requestcancel", it)
                                                    }
                                                }
                                            }
                                        }

                                        override fun onProviderEnabled(provider: String) {
                                        }

                                        @Deprecated("Deprecated in Java")
                                        override fun onStatusChanged(
                                                provider: String,
                                                status: Int,
                                                extras: android.os.Bundle
                                        ) {
                                        }
                                    }

                            try {
                                locationManager.requestLocationUpdates(
                                        provider,
                                        0, // mostsmallwhenbetweenbetween
                                        0f, // mostsmall
                                        locationListener
                                )

                                // settingstimeout
                                kotlinx.coroutines.GlobalScope.launch {
                                    delay(timeout * 1000L)
                                    kotlinx.coroutines.withContext(
                                            kotlinx.coroutines.Dispatchers.Main
                                    ) {
                                        if (!continuation.isCompleted) {
                                            locationManager.removeUpdates(locationListener)
                                            continuation.resume(lastKnownLocation) {
                                                AppLogger.e(TAG, "requestcancel", it)
                                            }
                                        }
                                    }
                                }

                                continuation.invokeOnCancellation {
                                    try {
                                        kotlinx.coroutines.runBlocking(
                                                kotlinx.coroutines.Dispatchers.Main
                                        ) { locationManager.removeUpdates(locationListener) }
                                    } catch (e: Exception) {
                                        AppLogger.e(TAG, "updatefailed", e)
                                    }
                                }
                            } catch (e: SecurityException) {
                                continuation.resume(lastKnownLocation) { AppLogger.e(TAG, "requestcancel", it) }
                                AppLogger.e(TAG, "requestupdatefailed", e)
                            }
                        }
                    }

            if (locationResult == null) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = context.getString(R.string.sys_op_cannot_get_location)
                )
            }

            val resultData =
                    if (includeAddress) {
                        // getaddressinformation
                        val addressInfo =
                                getAddressFromLocation(
                                        locationResult.latitude,
                                        locationResult.longitude
                                )

                        LocationData(
                                latitude = locationResult.latitude,
                                longitude = locationResult.longitude,
                                accuracy = locationResult.accuracy,
                                provider = locationResult.provider ?: "unknown",
                                timestamp = locationResult.time,
                                rawData = locationResult.toString(),
                                city = addressInfo.city,
                                address = addressInfo.address,
                                country = addressInfo.country,
                                province = addressInfo.province
                        )
                    } else {
                        LocationData(
                                latitude = locationResult.latitude,
                                longitude = locationResult.longitude,
                                accuracy = locationResult.accuracy,
                                provider = locationResult.provider ?: "unknown",
                                timestamp = locationResult.time,
                                rawData = locationResult.toString()
                        )
                    }

            return ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: Exception) {
            AppLogger.e(TAG, "getinformationwhenoutwrong", e)
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error getting location information: ${e.message}"
            )
        }
    }

    /**
     */
    private fun getAddressFromLocation(latitude: Double, longitude: Double): AddressInfo {
        try {
            val geocoder = Geocoder(context, Locale.getDefault())

            val addresses = geocoder.getFromLocation(latitude, longitude, 1)

            if (addresses != null && addresses.isNotEmpty()) {
                val address = addresses[0]

                return AddressInfo(
                        address = address.getAddressLine(0) ?: "",
                        city = address.locality ?: address.subAdminArea ?: "",
                        province = address.adminArea ?: "",
                        country = address.countryName ?: "",
                        postalCode = address.postalCode ?: ""
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "getaddressinformationwhenoutwrong", e)
        }

        return AddressInfo("", "", "", "", "")
    }

    /** addressinformationdataclass */
    data class AddressInfo(
            val address: String, // completeaddress
            val city: String, // 
            val province: String, // /
            val country: String, // 
            val postalCode: String // encode
    )
}
