package com.twent.core.application

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.system.Os
import com.twent.util.AppLogger
import com.twent.util.LegacyStorageMigrator
import com.twent.util.TwentPaths
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.request.CachePolicy
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import com.twent.BuildConfig
import com.twent.R
import com.twent.api.chat.brain.MemoryMaintenanceScheduler
import com.twent.api.chat.brain.ProactiveFollowUpScheduler
import com.twent.core.chat.AIMessageManager
import com.twent.api.chat.AIForegroundService
import com.twent.core.config.SystemPromptConfig
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.system.AndroidShellExecutor
import com.twent.core.tools.system.Terminal
import com.twent.data.backup.RoomDatabaseBackupPreferences
import com.twent.data.backup.RoomDatabaseBackupScheduler
import com.twent.data.db.AppDatabase
import com.twent.data.preferences.CharacterCardManager
import com.twent.data.preferences.UserPreferencesManager
import com.twent.data.preferences.initAndroidPermissionPreferences
import com.twent.data.preferences.initUserPreferencesManager
import com.twent.data.preferences.preferencesManager
import com.twent.data.repository.CustomEmojiRepository
import com.twent.services.OnnxEmbeddingService
import com.twent.ui.features.chat.webview.LocalWebServer
import com.twent.ui.features.chat.webview.workspace.editor.language.LanguageFactory
import com.twent.util.GlobalExceptionHandler
import com.twent.util.ImagePoolManager
import com.twent.util.LocaleUtils
import com.twent.util.MediaPoolManager
import com.twent.util.SkillRepoZipPoolManager
import com.twent.util.SerializationSetup
import com.twent.util.TextSegmenter
import com.twent.util.WaifuMessageProcessor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.twent.core.tools.system.shower.TwentShowerShellRunner
import com.ai.assistance.showerclient.ShowerEnvironment
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Application class for Twent */
class TwentApplication : Application(), ImageLoaderFactory, WorkConfiguration.Provider {

    companion object {
        /** Global JSON instance with custom serializers */
        lateinit var json: Json
            private set

        // globalappinstance
        lateinit var instance: TwentApplication
            private set

        lateinit var globalImageLoader: ImageLoader
            private set

        private const val TAG = "TwentApplication"
    }

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val database by lazy { AppDatabase.getDatabase(this) }

    private fun configureOpenMpEnvironment() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                Os.setenv("KMP_AFFINITY", "disabled", true)
                Os.setenv("OMP_PROC_BIND", "false", true)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onCreate() {
        super.onCreate()
        val startTime = System.currentTimeMillis()
        instance = this

        // Must be first: every TwentPaths accessor depends on it.
        TwentPaths.init(this)

        // One-time migration of data from the legacy public-storage location
        // (/sdcard/Download/Twent) into app-specific storage. No-op for fresh
        // installs and after a completed migration.
        LegacyStorageMigrator.migrateIfNeeded(this)

        configureOpenMpEnvironment()

        AppLogger.resetLogFile()

        ensureWorkManagerInitialized()

        AppLogger.d(TAG, "【startwhen】appstartstart")
        AppLogger.d(TAG, "【startwhen】instanceinitializedone - ${System.currentTimeMillis() - startTime}ms")

        // Initialize ActivityLifecycleManager to track the current activity
        ActivityLifecycleManager.initialize(this)
        AppLogger.d(TAG, "【startwhen】ActivityLifecycleManagerinitializedone - ${System.currentTimeMillis() - startTime}ms")

        // Initialize AIMessageManager
        AIMessageManager.initialize(this)
        AppLogger.d(TAG, "【startwhen】AIMessageManagerinitializedone - ${System.currentTimeMillis() - startTime}ms")

        startGlobalAIForegroundService()
        AppLogger.d(TAG, "【startwhen】AIForegroundService startdone - ${System.currentTimeMillis() - startTime}ms")

        // Initialize Embedding Service asynchronously in background
        // Using ONNX-based multilingual model for better Chinese support
        applicationScope.launch {
            val embeddingStartTime = System.currentTimeMillis()
            OnnxEmbeddingService.initialize(this@TwentApplication)
            AppLogger.d(TAG, "【startwhen】OnnxEmbeddingServiceinitializedone（asynchronous） - ${System.currentTimeMillis() - embeddingStartTime}ms")
        }

        // Initialize ANR monitor
        // AnrMonitor.start()

        Thread.setDefaultUncaughtExceptionHandler(GlobalExceptionHandler(this))
        AppLogger.d(TAG, "【startwhen】globalexceptionhandlersettingsdone - ${System.currentTimeMillis() - startTime}ms")

        // Initialize the JSON serializer with our custom module
        json = Json {
            serializersModule = SerializationSetup.module
            ignoreUnknownKeys = true
            isLenient = true
            prettyPrint = false
            encodeDefaults = true
        }
        AppLogger.d(TAG, "【startwhen】JSONinitializedone - ${System.currentTimeMillis() - startTime}ms")

        initializeAppLanguage()
        AppLogger.d(TAG, "【startwhen】settingsinitializedone - ${System.currentTimeMillis() - startTime}ms")

        val defaultProfileName = applicationContext.getString(R.string.default_profile)
        initUserPreferencesManager(applicationContext, defaultProfileName)
        AppLogger.d(TAG, "【startwhen】usermanagerinitializedone - ${System.currentTimeMillis() - startTime}ms")

        initAndroidPermissionPreferences(applicationContext)
        AppLogger.d(TAG, "【startwhen】Androidpermissionmanagerinitializedone - ${System.currentTimeMillis() - startTime}ms")

        applicationScope.launch {
            val characterStartTime = System.currentTimeMillis()
            CharacterCardManager.getInstance(applicationContext).initializeIfNeeded()
            AppLogger.d(TAG, "【startwhen】featuremanagerinitializedone（asynchronous） - ${System.currentTimeMillis() - characterStartTime}ms")
        }

        applicationScope.launch {
            val emojiStartTime = System.currentTimeMillis()
            CustomEmojiRepository.getInstance(applicationContext).initializeBuiltinEmojis()
            AppLogger.d(TAG, "【startwhen】custominitializedone（asynchronous） - ${System.currentTimeMillis() - emojiStartTime}ms")
        }

        // initializeAndroidShellExecutorcontext
        AndroidShellExecutor.setContext(applicationContext)
        AppLogger.d(TAG, "【startwhen】AndroidShellExecutorinitializedone - ${System.currentTimeMillis() - startTime}ms")

        ShowerEnvironment.shellRunner = TwentShowerShellRunner
        AppLogger.d(TAG, "【startwhen】ShowerEnvironment.shellRunner alreadyconfiguration - ${System.currentTimeMillis() - startTime}ms")

        PDFBoxResourceLoader.init(getApplicationContext());
        AppLogger.d(TAG, "【startwhen】PDFBoxinitializedone - ${System.currentTimeMillis() - startTime}ms")

        LanguageFactory.init()
        AppLogger.d(TAG, "【startwhen】factoryinitializedone - ${System.currentTimeMillis() - startTime}ms")

        // initializeTextSegmenter
        applicationScope.launch {
            val segmenterStartTime = System.currentTimeMillis()
            TextSegmenter.initialize(applicationContext)
            AppLogger.d(TAG, "【startwhen】TextSegmenterinitializedone（asynchronous） - ${System.currentTimeMillis() - segmenterStartTime}ms")
        }
        
        // Initialize WaifuMessageProcessor
        WaifuMessageProcessor.initialize(applicationContext)
        AppLogger.d(TAG, "【startwhen】WaifuMessageProcessorinitializedone - ${System.currentTimeMillis() - startTime}ms")

        applicationScope.launch {
            val dbStartTime = System.currentTimeMillis()
            database.problemDao().getProblemCount()
            AppLogger.d(TAG, "【startwhen】databasedone（asynchronous） - ${System.currentTimeMillis() - dbStartTime}ms")
        }

        val imageOkHttpClient = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS) // timeout：30（default10）
                .readTimeout(60, TimeUnit.SECONDS)    // timeout：60（default10）
                .writeTimeout(30, TimeUnit.SECONDS)   // timeout：30（default10）
                .retryOnConnectionFailure(true)       // failedwhenautoretry
                .build()
        
        globalImageLoader =
                ImageLoader.Builder(this)
                        .okHttpClient(imageOkHttpClient) // usingcustom OkHttp 
                        .crossfade(true)
                        .respectCacheHeaders(true)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .diskCache {
                            DiskCache.Builder()
                                    .directory(filesDir.resolve("image_cache"))
                                    .maxSizeBytes(50 * 1024 * 1024) // 50MBcacheup，morecorrect
                                    .build()
                        }
                        .memoryCache {
                            coil.memory.MemoryCache.Builder(this).maxSizePercent(0.15).build()
                        }
                        .build()
        AppLogger.d(TAG, "【startwhen】globalimageinitializedone（timeoutconfiguration：30s/60s） - ${System.currentTimeMillis() - startTime}ms")
        
        ImagePoolManager.initialize(filesDir, preloadNow = false)
        AppLogger.d(TAG, "【startwhen】imagemanagerinitializedone - ${System.currentTimeMillis() - startTime}ms")

        MediaPoolManager.initialize(filesDir, preloadNow = false)
        AppLogger.d(TAG, "【startwhen】managerinitializedone - ${System.currentTimeMillis() - startTime}ms")

        SkillRepoZipPoolManager.initialize(filesDir)

        applicationScope.launch(Dispatchers.Default) {
            kotlinx.coroutines.delay(800)

            val imagePreloadStartTime = System.currentTimeMillis()
            withContext(Dispatchers.IO) { ImagePoolManager.preloadFromDisk() }
            AppLogger.d(TAG, "【startwhen】imagedone（asynchronous/） - ${System.currentTimeMillis() - imagePreloadStartTime}ms")

            val mediaPreloadStartTime = System.currentTimeMillis()
            withContext(Dispatchers.IO) { MediaPoolManager.preloadFromDisk() }
            AppLogger.d(TAG, "【startwhen】done（asynchronous/） - ${System.currentTimeMillis() - mediaPreloadStartTime}ms")

            val toolStartTime = System.currentTimeMillis()
            val toolHandler = AIToolHandler.getInstance(this@TwentApplication)
            toolHandler.registerDefaultTools()
            AppLogger.d(TAG, "【startwhen】AIToolHandlerinitializeregistertooldone（asynchronous/） - ${System.currentTimeMillis() - toolStartTime}ms")
        }

        applicationScope.launch {
            try {
                val prefs = RoomDatabaseBackupPreferences.getInstance(applicationContext)
                if (prefs.isDailyBackupEnabled()) {
                    RoomDatabaseBackupScheduler.ensureScheduled(applicationContext)
                } else {
                    RoomDatabaseBackupScheduler.cancelScheduled(applicationContext)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Room DB backup schedule init failed", e)
            }
        }

        // Schedule periodic memory maintenance (decay score recomputation + auto-compression)
        applicationScope.launch {
            try {
                MemoryMaintenanceScheduler.ensureScheduled(applicationContext)
                AppLogger.d(TAG, "Memory maintenance scheduler initialized")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Memory maintenance schedule init failed", e)
            }
        }

        // Task 6: ledger + watches + ingestion bootstrap (Proactive/KIP)
        applicationScope.launch {
            try {
                com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(applicationContext).ensureCreated()
                com.twent.api.chat.brain.TwWatchManager.getInstance(applicationContext).migrateIfNeeded()
                com.twent.api.chat.brain.TwIngestionService.getInstance(applicationContext).startObservation()
                AppLogger.d(TAG, "Ledger/watch/ingestion bootstrap done")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Ledger bootstrap failed", e)
            }
        }

        // Schedule periodic proactive follow-up evaluation + notification
        applicationScope.launch {
            try {
                ProactiveFollowUpScheduler.ensureScheduled(applicationContext)
                AppLogger.d(TAG, "Proactive follow-up scheduler initialized")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Proactive follow-up schedule init failed", e)
            }
        }

        // 100% Proactive: dedicated 15-min Watch ticker (periodic) + 10-min chained ticker
        // Guarantees silence watches fire within 10-15 min, never up to 6h via maintenance
        applicationScope.launch {
            try {
                com.twent.api.chat.brain.WatchEvaluatorScheduler.ensureScheduled(applicationContext)
                AppLogger.d(TAG, "Watch evaluator scheduler initialized (15 min periodic)")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Watch evaluator schedule init failed", e)
            }
        }

        // REAL Proactive: autonomous nudge loop — LLM reads projection+ledger+watches without a user prompt
        // Thesis: "while you're asleep if an email arrives, the background engine digests it and notices a delta"
        // At most 1 notif per tick, throttled 1 per 3h; empty ticks log SILENCE as auditable evidence.
        applicationScope.launch {
            try {
                com.twent.api.chat.brain.TwProactiveNudgeScheduler.ensureScheduled(applicationContext)
                AppLogger.d(TAG, "Proactive nudge scheduler initialized (60m periodic)")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Proactive nudge schedule init failed", e)
            }
        }

        // Rehydrate SCHEDULED bots — for each bot with TriggerSpec.Schedule, enqueue a
        // BotWorker one-time WorkRequest at the next computed cron fire time. Survives
        // reboots because WorkManager persists its queue.
        applicationScope.launch {
            try {
                com.twent.core.bots.BotScheduler.rehydrateAll(applicationContext)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Bot scheduler rehydrate failed", e)
            }
        }

        // Start the local webhook HTTP server for WEBHOOK-triggered bots. Idempotent:
        // re-reconciles routes on every app launch.
        applicationScope.launch {
            try {
                com.twent.core.bots.WebhookServer.getInstance(applicationContext)
                    .reconcileRoutes()
            } catch (e: Exception) {
                AppLogger.e(TAG, "Webhook server start failed", e)
            }
        }

        // Start the MCP event poll loop. The dispatcher is a scaffold — bots with
        // MCP_EVENT trigger will not auto-fire unless the user has registered an
        // McpEventSource implementation. The dispatcher logs a clear warning on
        // first poll if no sources are registered.
        com.twent.core.bots.McpEventDispatcher.bind(applicationContext)
        com.twent.core.bots.McpEventDispatcher.start()


        val totalTime = System.currentTimeMillis() - startTime
        AppLogger.d(TAG, "【startwhen】appstartalldone - when: ${totalTime}ms")
    }

    /**
     */
    override fun newImageLoader(): ImageLoader {
        return globalImageLoader
    }

    /**
     */
    override val workManagerConfiguration: WorkConfiguration
        get() = WorkConfiguration.Builder()
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) AppLogger.DEBUG else AppLogger.INFO)
            .build()

    private fun ensureWorkManagerInitialized() {
        try {
            WorkManager.getInstance(applicationContext)
        } catch (_: IllegalStateException) {
            try {
                WorkManager.initialize(applicationContext, workManagerConfiguration)
            } catch (_: IllegalStateException) {

            }
        }
    }

    private fun startGlobalAIForegroundService() {
        try {
            if (!AIForegroundService.isRunning.get()) {
                val intent = Intent(this, AIForegroundService::class.java).apply {
                    putExtra(AIForegroundService.EXTRA_STATE, AIForegroundService.STATE_IDLE)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "start AIForegroundService failed: ${e.message}", e)
        }
    }

    private fun initializeAppLanguage() {
        try {
            val languageCode = runBlocking {
                try {
                    val manager = runCatching { preferencesManager }.getOrNull()
                    if (manager != null) {
                        manager.appLanguage.first()
                    } else {
                        UserPreferencesManager.DEFAULT_LANGUAGE
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "getsettingsfailed", e)
                    UserPreferencesManager.DEFAULT_LANGUAGE
                }
            }

            AppLogger.d(TAG, "getsettings: $languageCode")

            val locale = Locale(languageCode)
            Locale.setDefault(locale)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Android 13+ usingAppCompatDelegate API
                val localeList = LocaleListCompat.create(locale)
                AppCompatDelegate.setApplicationLocales(localeList)
                AppLogger.d(TAG, "usingAppCompatDelegatesettings: $languageCode")
            } else {
                val config = Configuration()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val localeList = LocaleList(locale)
                    LocaleList.setDefault(localeList)
                    config.setLocales(localeList)
                } else {
                    config.locale = locale
                }

                resources.updateConfiguration(config, resources.displayMetrics)
                AppLogger.d(TAG, "usingConfigurationsettings: $languageCode")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "initializesettingsfailed", e)
        }
    }

    override fun attachBaseContext(base: Context) {
        configureOpenMpEnvironment()
        try {
            val code = LocaleUtils.getCurrentLanguage(base)
            val locale = Locale(code)
            val config = Configuration(base.resources.configuration)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val localeList = LocaleList(locale)
                LocaleList.setDefault(localeList)
                config.setLocales(localeList)
            } else {
                config.locale = locale
                Locale.setDefault(locale)
            }

            val context = base.createConfigurationContext(config)
            super.attachBaseContext(context)
            AppLogger.d(TAG, "successappcontext: $code")
        } catch (e: Exception) {
            AppLogger.e(TAG, "appcontextfailed", e)
            super.attachBaseContext(base)
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        
        try {
            if (AIForegroundService.isRunning.get()) {
                val intent = Intent(applicationContext, AIForegroundService::class.java)
                stopService(intent)
                AppLogger.d(TAG, "app，alreadystop AIForegroundService")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "whenstop AIForegroundService failed: ${e.message}", e)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Terminal.getInstance(applicationContext).destroy()
                AppLogger.d(TAG, "app，alreadycleanupsessionandSSH")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "cleanupmanagerfailed: ${e.message}", e)
        }
        
        try {
            val webServer = LocalWebServer.getInstance(applicationContext, LocalWebServer.ServerType.WORKSPACE)
            if (webServer.isRunning()) {
                webServer.stop()
                AppLogger.d(TAG, "app，alreadyofflocalWebservice")
            }
            val computerServer = LocalWebServer.getInstance(applicationContext, LocalWebServer.ServerType.COMPUTER)
            if (computerServer.isRunning()) {
                computerServer.stop()
                AppLogger.d(TAG, "app，alreadyoffAIservice")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "offlocalWebservicefailed: ${e.message}", e)
        }
    }
}
