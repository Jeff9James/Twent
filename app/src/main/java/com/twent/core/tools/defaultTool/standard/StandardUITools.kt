package com.twent.core.tools.defaultTool.standard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.pm.PackageManager
import android.media.projection.MediaProjection
import androidx.annotation.RequiresApi
import com.twent.api.chat.EnhancedAIService
import com.twent.core.tools.StringResultData
import com.twent.core.tools.UIPageResultData
import com.twent.core.tools.AppListData
import com.twent.core.tools.defaultTool.ToolGetter
import com.twent.core.tools.system.MediaProjectionCaptureManager
import com.twent.core.tools.system.MediaProjectionHolder
import com.twent.core.tools.system.ScreenCaptureActivity
import kotlinx.coroutines.delay
import com.twent.core.tools.ToolImplementations
import com.twent.core.tools.SimplifiedUINode
import com.twent.data.model.AITool
import com.twent.data.model.FunctionType
import com.twent.data.model.ToolParameter
import com.twent.data.model.ToolResult
import com.twent.services.FloatingChatService
import com.twent.ui.common.displays.UIOperationOverlay
import com.twent.util.AppLogger
import com.twent.util.ImagePoolManager
import com.twent.util.LocaleUtils
import com.twent.util.OperitPaths
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Base class for UI automation tools - standard version does not support UI operations */
open class StandardUITools(protected val context: Context) : ToolImplementations {

    companion object {
        private const val TAG = "UITools"
        private const val COMMAND_TIMEOUT_SECONDS = 10L
        private const val OPERATION_NOT_SUPPORTED =
                "This operation is not supported in the standard version. Please use the accessibility or debugger version."

        internal val APP_PACKAGES: MutableMap<String, String> =
                mutableMapOf(
                        // Social & Messaging
                        "" to "com.tencent.mm",
                        "QQ" to "com.tencent.mobileqq",
                        "" to "com.sina.weibo",
                        // E-commerce
                        "" to "com.taobao.taobao",
                        "" to "com.jingdong.app.mall",
                        "manymany" to "com.xunmeng.pinduoduo",
                        "" to "com.taobao.taobao",
                        "" to "com.jingdong.app.mall",
                        // Lifestyle & Social
                        "smallred" to "com.xingin.xhs",
                        "" to "com.douban.frodo",
                        "know" to "com.zhihu.android",
                        // Maps & Navigation
                        "highgraph" to "com.autonavi.minimap",
                        "graph" to "com.baidu.BaiduMap",
                        // Food & Services
                        "" to "com.sankuai.meituan",
                        "large" to "com.dianping.v1",
                        "" to "me.ele",
                        "" to "com.yek.android.kfc.activitys",
                        // Travel
                        "" to "ctrip.android.view",
                        "12306" to "com.MobileTicket",
                        "12306" to "com.MobileTicket",
                        "" to "com.Qunar",
                        "" to "com.Qunar",
                        "out" to "com.sdu.did.psnger",
                        // Video & Entertainment
                        "bilibili" to "tv.danmaku.bili",
                        "" to "tv.danmaku.bili",
                        "B" to "tv.danmaku.bili",
                        "b" to "tv.danmaku.bili",
                        "" to "com.ss.android.ugc.aweme",
                        "fast" to "com.smile.gifmaker",
                        "video" to "com.tencent.qqlive",
                        "" to "com.qiyi.video",
                        "video" to "com.youku.phone",
                        "TV" to "com.hunantv.imgo.activity",
                        "redshort" to "com.phoenix.read",
                        // Music & Audio
                        "easy" to "com.netease.cloudmusic",
                        "QQ" to "com.tencent.qqmusic",
                        "" to "com.luna.music",
                        "" to "com.ximalaya.ting.android",
                        // Reading
                        "small" to "com.dragon.read",
                        "small" to "com.dragon.read",
                        "small" to "com.kmxs.reader",
                        // Productivity
                        "" to "com.ss.android.lark",
                        "QQ" to "com.tencent.androidqqmail",
                        // AI & Tools
                        "" to "com.larus.nova",
                        // Health & Fitness
                        "keep" to "com.gotokeep.keep",
                        "" to "com.lingan.seeyou",
                        // News & Information
                        "new" to "com.tencent.news",
                        "dayitem" to "com.ss.android.article.news",
                        // Real Estate
                        "" to "com.lianjia.beike",
                        "" to "com.anjuke.android.app",
                        // Finance
                        "" to "com.hexin.plat.android",
                        // Games
                        "" to "com.miHoYo.hkrpg",
                        "：" to "com.miHoYo.hkrpg",
                        "anddeepnull" to "com.papegames.lysk.cn",
                        // System & Utilities (English mappings)
                        "AndroidSystemSettings" to "com.android.settings",
                        "Android System Settings" to "com.android.settings",
                        "Android  System Settings" to "com.android.settings",
                        "Android-System-Settings" to "com.android.settings",
                        "Settings" to "com.android.settings",
                        "AudioRecorder" to "com.android.soundrecorder",
                        "audiorecorder" to "com.android.soundrecorder",
                        "Bluecoins" to "com.rammigsoftware.bluecoins",
                        "bluecoins" to "com.rammigsoftware.bluecoins",
                        "Broccoli" to "com.flauschcode.broccoli",
                        "broccoli" to "com.flauschcode.broccoli",
                        "Booking.com" to "com.booking",
                        "Booking" to "com.booking",
                        "booking.com" to "com.booking",
                        "booking" to "com.booking",
                        "BOOKING.COM" to "com.booking",
                        "Chrome" to "com.android.chrome",
                        "chrome" to "com.android.chrome",
                        "Google Chrome" to "com.android.chrome",
                        "Clock" to "com.android.deskclock",
                        "clock" to "com.android.deskclock",
                        "Contacts" to "com.android.contacts",
                        "contacts" to "com.android.contacts",
                        "Duolingo" to "com.duolingo",
                        "duolingo" to "com.duolingo",
                        "Expedia" to "com.expedia.bookings",
                        "expedia" to "com.expedia.bookings",
                        "Files" to "com.android.fileexplorer",
                        "files" to "com.android.fileexplorer",
                        "File Manager" to "com.android.fileexplorer",
                        "file manager" to "com.android.fileexplorer",
                        "gmail" to "com.google.android.gm",
                        "Gmail" to "com.google.android.gm",
                        "GoogleMail" to "com.google.android.gm",
                        "Google Mail" to "com.google.android.gm",
                        "GoogleFiles" to "com.google.android.apps.nbu.files",
                        "googlefiles" to "com.google.android.apps.nbu.files",
                        "FilesbyGoogle" to "com.google.android.apps.nbu.files",
                        "GoogleCalendar" to "com.google.android.calendar",
                        "Google-Calendar" to "com.google.android.calendar",
                        "Google Calendar" to "com.google.android.calendar",
                        "google-calendar" to "com.google.android.calendar",
                        "google calendar" to "com.google.android.calendar",
                        "GoogleChat" to "com.google.android.apps.dynamite",
                        "Google Chat" to "com.google.android.apps.dynamite",
                        "Google-Chat" to "com.google.android.apps.dynamite",
                        "GoogleClock" to "com.google.android.deskclock",
                        "Google Clock" to "com.google.android.deskclock",
                        "Google-Clock" to "com.google.android.deskclock",
                        "GoogleContacts" to "com.google.android.contacts",
                        "Google-Contacts" to "com.google.android.contacts",
                        "Google Contacts" to "com.google.android.contacts",
                        "google-contacts" to "com.google.android.contacts",
                        "google contacts" to "com.google.android.contacts",
                        "GoogleDocs" to "com.google.android.apps.docs.editors.docs",
                        "Google Docs" to "com.google.android.apps.docs.editors.docs",
                        "googledocs" to "com.google.android.apps.docs.editors.docs",
                        "google docs" to "com.google.android.apps.docs.editors.docs",
                        "Google Drive" to "com.google.android.apps.docs",
                        "Google-Drive" to "com.google.android.apps.docs",
                        "google drive" to "com.google.android.apps.docs",
                        "google-drive" to "com.google.android.apps.docs",
                        "GoogleDrive" to "com.google.android.apps.docs",
                        "Googledrive" to "com.google.android.apps.docs",
                        "googledrive" to "com.google.android.apps.docs",
                        "GoogleFit" to "com.google.android.apps.fitness",
                        "googlefit" to "com.google.android.apps.fitness",
                        "GoogleKeep" to "com.google.android.keep",
                        "googlekeep" to "com.google.android.keep",
                        "GoogleMaps" to "com.google.android.apps.maps",
                        "Google Maps" to "com.google.android.apps.maps",
                        "googlemaps" to "com.google.android.apps.maps",
                        "google maps" to "com.google.android.apps.maps",
                        "Google Play Books" to "com.google.android.apps.books",
                        "Google-Play-Books" to "com.google.android.apps.books",
                        "google play books" to "com.google.android.apps.books",
                        "google-play-books" to "com.google.android.apps.books",
                        "GooglePlayBooks" to "com.google.android.apps.books",
                        "googleplaybooks" to "com.google.android.apps.books",
                        "GooglePlayStore" to "com.android.vending",
                        "Google Play Store" to "com.android.vending",
                        "Google-Play-Store" to "com.android.vending",
                        "GoogleSlides" to "com.google.android.apps.docs.editors.slides",
                        "Google Slides" to "com.google.android.apps.docs.editors.slides",
                        "Google-Slides" to "com.google.android.apps.docs.editors.slides",
                        "GoogleTasks" to "com.google.android.apps.tasks",
                        "Google Tasks" to "com.google.android.apps.tasks",
                        "Google-Tasks" to "com.google.android.apps.tasks",
                        "Joplin" to "net.cozic.joplin",
                        "joplin" to "net.cozic.joplin",
                        "McDonald" to "com.mcdonalds.app",
                        "mcdonald" to "com.mcdonalds.app",
                        "Osmand" to "net.osmand",
                        "osmand" to "net.osmand",
                        "PiMusicPlayer" to "com.Project100Pi.themusicplayer",
                        "pimusicplayer" to "com.Project100Pi.themusicplayer",
                        "Quora" to "com.quora.android",
                        "quora" to "com.quora.android",
                        "Reddit" to "com.reddit.frontpage",
                        "reddit" to "com.reddit.frontpage",
                        "RetroMusic" to "code.name.monkey.retromusic",
                        "retromusic" to "code.name.monkey.retromusic",
                        "SimpleCalendarPro" to "com.scientificcalculatorplus.simplecalculator.basiccalculator.mathcalc",
                        "SimpleSMSMessenger" to "com.simplemobiletools.smsmessenger",
                        "Telegram" to "org.telegram.messenger",
                        "temu" to "com.einnovation.temu",
                        "Temu" to "com.einnovation.temu",
                        "Tiktok" to "com.zhiliaoapp.musically",
                        "tiktok" to "com.zhiliaoapp.musically",
                        "Twitter" to "com.twitter.android",
                        "twitter" to "com.twitter.android",
                        "X" to "com.twitter.android",
                        "VLC" to "org.videolan.vlc",
                        "WeChat" to "com.tencent.mm",
                        "wechat" to "com.tencent.mm",
                        "Whatsapp" to "com.whatsapp",
                        "WhatsApp" to "com.whatsapp"
                )

        fun addAppPackages(packages: Map<String, String>) {
            APP_PACKAGES.putAll(packages)
        }

        private var appsScanned = false

        fun scanAndAddInstalledApps(context: Context) {
            if (appsScanned) return
            synchronized(this) {
                if (appsScanned) return
                AppLogger.d(TAG, "Scanning for installed applications to supplement APP_PACKAGES...")
                val pm = context.packageManager
                try {
                    val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                    val newPackages = mutableMapOf<String, String>()
                    for (app in apps) {
                        val appName =
                                try {
                                    pm.getApplicationLabel(app).toString()
                                } catch (e: Exception) {
                                    AppLogger.w(
                                            TAG,
                                            "Failed to load application label for ${app.packageName}",
                                            e
                                    )
                                    app.packageName
                                }
                        if (appName.isNotBlank() && app.packageName.isNotBlank()) {
                            if (!APP_PACKAGES.containsKey(appName)) {
                                newPackages[appName] = app.packageName
                            }
                        }
                    }
                    if (newPackages.isNotEmpty()) {
                        addAppPackages(newPackages)
                    }
                    AppLogger.d(TAG, "Found and added ${newPackages.size} new application packages.")
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to scan installed applications", e)
                } finally {
                    appsScanned = true
                }
            }
        }
    }

    protected val operationOverlay = UIOperationOverlay.getInstance(context)

    private var cachedMediaProjection: MediaProjection? = null
    private var cachedMediaProjectionCaptureManager: MediaProjectionCaptureManager? = null

    override suspend fun getPageInfo(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun clickElement(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun tap(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun longPress(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun swipe(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun setInputText(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun pressKey(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun doubleTap(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun swipeLeft(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun swipeRight(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun swipeUp(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun swipeDown(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun scrollLeft(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun scrollRight(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun scrollUp(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun scrollDown(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun hold(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun openApp(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun back(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun home(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    override suspend fun getCurrentActivity(tool: AITool): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = OPERATION_NOT_SUPPORTED
        )
    }

    protected open suspend fun captureScreenshotToFile(tool: AITool): Pair<String?, Pair<Int, Int>?> {
        // Hide floating window before capturing screenshot
        val floatingService = FloatingChatService.getInstance()
        val wasFloatingVisible = floatingService != null
        if (wasFloatingVisible) {
            try {
                floatingService?.setFloatingWindowVisible(false)
                delay(100)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to hide floating window", e)
            }
        }

        return try {
            val screenshotDir = OperitPaths.cleanOnExitDir()

            val shortName = System.currentTimeMillis().toString().takeLast(4)
            val file = File(screenshotDir, "$shortName.png")

            // 1) Check if we have a valid MediaProjection token
            if (MediaProjectionHolder.mediaProjection == null) {
                AppLogger.d(TAG, "captureScreenshotToFile: Requesting MediaProjection permission...")
                withContext(Dispatchers.Main) {
                    ScreenCaptureActivity.cleanStart(context)
                }
                
                // Wait for permission (poll for 10 seconds)
                var retries = 0
                while (MediaProjectionHolder.mediaProjection == null && retries < 20) {
                    delay(500)
                    retries++
                }

                if (MediaProjectionHolder.mediaProjection == null) {
                   AppLogger.w(TAG, "captureScreenshotToFile: MediaProjection permission not granted or timed out")
                   return Pair(null, null)
                }
            }

            // 2) Use MediaProjectionCaptureManager
            try {
                // We create a temporary manager for this capture
                // In a real app, you might want to keep this alive if you do continuous capture,
                // but for one-off screenshots, creating/releasing is safer to avoid resource leaks.
                val projection = MediaProjectionHolder.mediaProjection
                if (projection != null) {
                    val manager = if (cachedMediaProjectionCaptureManager == null || cachedMediaProjection !== projection) {
                        try {
                            cachedMediaProjectionCaptureManager?.release()
                        } catch (_: Exception) {
                        }
                        cachedMediaProjection = projection
                        MediaProjectionCaptureManager(context, projection).also {
                            cachedMediaProjectionCaptureManager = it
                        }
                    } else {
                        cachedMediaProjectionCaptureManager!!
                    }

                    manager.setupDisplay()
                    delay(200)

                    var success = false
                    var attempt = 0
                    while (!success && attempt < 3) {
                        success = manager.captureToFile(file)
                        if (!success) {
                            delay(120)
                        }
                        attempt++
                    }

                    if (success) {
                        AppLogger.d(TAG, "captureScreenshotToFile: captured via MediaProjectionCaptureManager")
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, options)
                        val dimensions = if (options.outWidth > 0 && options.outHeight > 0) {
                            Pair(options.outWidth, options.outHeight)
                        } else {
                            null
                        }
                        return Pair(file.absolutePath, dimensions)
                    } else {
                        AppLogger.w(TAG, "captureScreenshotToFile: MediaProjectionCaptureManager capture failed")
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "captureScreenshotToFile: Error using MediaProjectionCaptureManager", e)
                try {
                    cachedMediaProjectionCaptureManager?.release()
                } catch (_: Exception) {
                }
                cachedMediaProjectionCaptureManager = null
                cachedMediaProjection = null
            }

            Pair(null, null)
        } catch (e: Exception) {
            AppLogger.e(TAG, "captureScreenshotToFile failed", e)
            Pair(null, null)
        } finally {
            // Restore floating window visibility
            if (wasFloatingVisible) {
                try {
                    floatingService?.setFloatingWindowVisible(true)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to restore floating window visibility", e)
                }
            }
        }
    }

    override suspend fun captureScreenshot(tool: AITool): Pair<String?, Pair<Int, Int>?> {
        return captureScreenshotToFile(tool)
    }

}
