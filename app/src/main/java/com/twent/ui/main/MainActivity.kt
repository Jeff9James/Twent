package com.twent.ui.main

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import com.twent.util.AppLogger
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Observer
import androidx.lifecycle.lifecycleScope
import com.twent.R
import com.twent.core.tools.AIToolHandler
import com.twent.data.migration.ChatHistoryMigrationManager
import com.twent.data.preferences.AgreementPreferences
import com.twent.data.preferences.UserPreferencesManager
import com.twent.data.preferences.androidPermissionPreferences
import com.twent.data.updates.UpdateManager
import com.twent.data.updates.UpdateStatus
import com.twent.ui.common.NavItem
import com.twent.ui.features.onboarding.TwentOnboardingScreen
import com.twent.ui.features.migration.screens.MigrationScreen
import com.twent.ui.features.permission.screens.PermissionGuideScreen
import com.twent.ui.features.startup.screens.PluginLoadingScreenWithState
import com.twent.ui.features.startup.screens.PluginLoadingState
import com.twent.ui.features.startup.screens.LocalPluginLoadingState
import com.twent.ui.theme.OperitTheme
import com.twent.ui.common.displays.VirtualDisplayOverlay
import com.twent.util.AnrMonitor
import com.twent.util.LocaleUtils
import com.twent.util.OperitPaths
import java.util.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.twent.data.mcp.MCPRepository
import com.twent.data.api.GitHubApiService
import com.twent.data.preferences.GitHubAuthPreferences
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val TAG = "MainActivity"

    private var showOrientationChangeDialog by mutableStateOf(false)

    private var lastOrientation: Int? = null

    private lateinit var toolHandler: AIToolHandler
    private lateinit var preferencesManager: UserPreferencesManager
    private lateinit var agreementPreferences: AgreementPreferences
    private var updateCheckPerformed = false
    private lateinit var anrMonitor: AnrMonitor
    private lateinit var mcpRepository: MCPRepository

    private var showPreferencesGuide by mutableStateOf(false)

    // ======== MCPpluginstate ========
    private val pluginLoadingState = PluginLoadingState()

    private lateinit var migrationManager: ChatHistoryMigrationManager
    private var showMigrationScreen by mutableStateOf(false)

    private var backPressedTime: Long = 0
    private val backPressedInterval: Long = 2000 // nextwhenbetweenbetween，simplefor

    // UpdateManagerinstance
    private lateinit var updateManager: UpdateManager

    private var showPermissionGuide by mutableStateOf(false)

    private var justCompletedOnboarding by mutableStateOf(false)

    private var initialChecksDone = false

    private var pendingSharedFileUris: List<Uri>? = null

    private var pendingSharedLinks: List<String>? = null
    private var pendingNavigationDestination by mutableStateOf<String?>(null)
    private var pendingOAuthCallback: android.net.Uri? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            AppLogger.d(TAG, "notifypermissionalready")
        } else {
            AppLogger.d(TAG, "notifypermissionby")
            Toast.makeText(this, getString(R.string.notification_permission_denied), Toast.LENGTH_LONG).show()
        }
    }

    private fun processPendingSharedLinks() {
        val urls = pendingSharedLinks
        if (urls == null) {
            AppLogger.d(TAG, "No pending shared links to process")
            return
        }

        AppLogger.d(TAG, "Processing ${urls.size} pending shared link(s)")
        urls.forEachIndexed { index, url ->
            AppLogger.d(TAG, "  [$index] URL: $url")
        }

        lifecycleScope.launch {
            try {
                SharedFileHandler.setSharedLinks(urls)
                AppLogger.d(TAG, "Successfully passed shared links to SharedFileHandler")
                pendingSharedLinks = null
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to process shared links", e)
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.chat_process_shared_files_failed, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
                pendingSharedLinks = null
            }
        }
    }

    private fun handleGitHubOAuthCode(code: String) {
        lifecycleScope.launch {
            try {
                val githubApiService = GitHubApiService(this@MainActivity)
                val githubAuth = GitHubAuthPreferences.getInstance(this@MainActivity)

                val tokenResult = githubApiService.getAccessToken(code)
                tokenResult.fold(
                    onSuccess = { tokenResponse ->
                        githubAuth.updateAccessToken(tokenResponse.access_token, tokenResponse.token_type)

                        val userResult = githubApiService.getCurrentUser()
                        userResult.fold(
                            onSuccess = { user ->
                                githubAuth.saveAuthInfo(
                                    accessToken = tokenResponse.access_token,
                                    tokenType = tokenResponse.token_type,
                                    userInfo = user
                                )
                                Toast.makeText(
                                    this@MainActivity,
                                    getString(R.string.main_github_login_success, user.login),
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            onFailure = { error ->
                                AppLogger.e(TAG, "Failed to get user info", error)
                                Toast.makeText(
                                    this@MainActivity,
                                    getString(R.string.main_github_get_user_failed, error.message ?: ""),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        )
                    },
                    onFailure = { error ->
                        AppLogger.e(TAG, "Failed to get access token", error)
                        Toast.makeText(
                            this@MainActivity,
                            getString(R.string.main_github_login_failed, error.message ?: ""),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Exception during GitHub callback handling", e)
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.main_github_login_error, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * Handle MCP OAuth callback - exchange authorization code for tokens
     * and update the MCP server's OAuth configuration
     */
    private fun handleMCPOAuthCallback(code: String, state: String?) {
        lifecycleScope.launch {
            try {
                val mcpLocalServer = com.twent.data.mcp.MCPLocalServer.getInstance(this@MainActivity)
                
                // Find the MCP server that initiated OAuth (match by state or use the most recent one)
                val allServers = mcpLocalServer.getAllPluginMetadata()
                var targetServer: com.twent.data.mcp.MCPLocalServer.PluginMetadata? = null
                
                // Try to find server by state (state could be server ID)
                if (state != null) {
                    targetServer = allServers.values.find { it.id == state || it.name == state }
                }
                
                // If no match by state, find remote servers with OAuth config but no token
                if (targetServer == null) {
                    targetServer = allServers.values.find { 
                        it.type == "remote" && it.oauthConfig != null && it.oauthConfig.accessToken == null 
                    }
                }
                
                if (targetServer == null || targetServer.oauthConfig == null) {
                    AppLogger.e(TAG, "No MCP server found for OAuth callback")
                    Toast.makeText(this@MainActivity, "OAuth failed: No server configured", Toast.LENGTH_LONG).show()
                    return@launch
                }
                
                // Non-null assertion is safe here because we checked above
                val oauthConfig = targetServer.oauthConfig!!
                
                // Exchange authorization code for tokens
                val tokenResult = exchangeOAuthCode(
                    code = code,
                    clientId = oauthConfig.clientId,
                    clientSecret = oauthConfig.clientSecret,
                    tokenUrl = oauthConfig.tokenUrl,
                    redirectUri = oauthConfig.redirectUri
                )
                
                tokenResult.fold(
                    onSuccess = { tokenResponse ->
                        // Calculate expiry time
                        val expiresAt = if (tokenResponse.expiresIn > 0) {
                            System.currentTimeMillis() / 1000 + tokenResponse.expiresIn
                        } else {
                            0L
                        }
                        
                        // Update the server's OAuth config with tokens
                        val updatedOAuthConfig = oauthConfig.copy(
                            accessToken = tokenResponse.accessToken,
                            refreshToken = tokenResponse.refreshToken ?: oauthConfig.refreshToken,
                            tokenExpiresAt = expiresAt
                        )
                        
                        val updatedServer = targetServer.copy(oauthConfig = updatedOAuthConfig)
                        mcpLocalServer.addOrUpdatePluginMetadata(updatedServer)
                        
                        AppLogger.d(TAG, "MCP OAuth success for server: ${targetServer.name}")
                        Toast.makeText(
                            this@MainActivity,
                            "OAuth completed for ${targetServer.name}",
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    onFailure = { error ->
                        AppLogger.e(TAG, "MCP OAuth token exchange failed", error)
                        Toast.makeText(
                            this@MainActivity,
                            "OAuth failed: ${error.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Exception during MCP OAuth callback", e)
                Toast.makeText(
                    this@MainActivity,
                    "OAuth error: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * OAuth token response data class
     */
    private data class OAuthTokenResponse(
        val accessToken: String,
        val tokenType: String,
        val expiresIn: Long,
        val refreshToken: String?
    )

    /**
     * Exchange OAuth authorization code for access token
     */
    private suspend fun exchangeOAuthCode(
        code: String,
        clientId: String,
        clientSecret: String?,
        tokenUrl: String,
        redirectUri: String
    ): Result<OAuthTokenResponse> {
        return withContext(Dispatchers.IO) {
            try {
                val url = java.net.URL(tokenUrl)
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.doOutput = true
                
                val params = mutableListOf(
                    "grant_type=authorization_code",
                    "code=$code",
                    "client_id=$clientId",
                    "redirect_uri=$redirectUri"
                )
                if (clientSecret != null) {
                    params.add("client_secret=$clientSecret")
                }
                
                val postData = params.joinToString("&")
                connection.outputStream.write(postData.toByteArray())
                
                val responseCode = connection.responseCode
                if (responseCode == 200) {
                    val response = connection.inputStream.bufferedReader().readText()
                    val json = org.json.JSONObject(response)
                    
                    Result.success(OAuthTokenResponse(
                        accessToken = json.getString("access_token"),
                        tokenType = json.optString("token_type", "Bearer"),
                        expiresIn = json.optLong("expires_in", 0),
                        refreshToken = json.optString("refresh_token", null)
                    ))
                } else {
                    val error = connection.errorStream?.bufferedReader()?.readText() ?: "Unknown error"
                    Result.failure(Exception("Token exchange failed ($responseCode): $error"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val code = LocaleUtils.getCurrentLanguage(newBase)
        val locale = Locale(code)
        val config = Configuration(newBase.resources.configuration)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val localeList = LocaleList(locale)
            LocaleList.setDefault(localeList)
            config.setLocales(localeList)
        } else {
            @Suppress("DEPRECATION")
            config.locale = locale
            Locale.setDefault(locale)
        }

        val context = newBase.createConfigurationContext(config)
        super.attachBaseContext(context)
        AppLogger.d(TAG, "MainActivityappsettings: $code")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastOrientation = resources.configuration.orientation
        AppLogger.d(TAG, "onCreate: Android SDK version: ${Build.VERSION.SDK_INT}")

        // Set window background to solid color to prevent system theme leaking through
        window.setBackgroundDrawableResource(android.R.color.black)

        // Handle the intent that started the activity
        handleIntent(intent)


        initializeComponents()
        cleanTemporaryFiles()
        anrMonitor.start()
        setupPreferencesListener()
        configureDisplaySettings()

        pluginLoadingState.setAppContext(this)

        pluginLoadingState.setOnSkipCallback {
            AppLogger.d(TAG, "userskippluginthrough")
            Toast.makeText(this, getString(R.string.plugin_loading_skipped), Toast.LENGTH_SHORT).show()
        }

        setAppContent()

        setupUpdateManager()

        if (savedInstanceState == null) {
            performInitialChecks()
        } else {
            initialChecksDone = true
        }

        setupBackPressHandler()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent) // important：updatecurrentIntent
        AppLogger.d(TAG, "onNewIntent: Received intent with action: ${intent?.action}")
        val uri = intent?.data
        val isOAuthCallback = uri?.let {
            (it.scheme == "operit" || it.scheme == "twent") && 
            (it.host == "github-oauth-callback" || it.host == "mcp-oauth-callback")
        } == true
        handleIntent(intent)

        if (isOAuthCallback) {
            return
        }

        // If it's a mini-app navigation, process immediately
        if (pendingNavigationDestination != null) {
            // The LaunchedEffect in OperitApp will handle the navigation
            return
        }

        if (intent?.action == Intent.ACTION_VIEW ||
            intent?.action == Intent.ACTION_SEND ||
            intent?.action == Intent.ACTION_SEND_MULTIPLE
        ) {
            processPendingSharedFiles()
            processPendingSharedLinks()
        }
    }

    private fun handleIntent(intent: Intent?) {
        // Handle internal navigation requests
        intent?.getStringExtra("navigate_to")?.let { destination ->
            pendingNavigationDestination = destination
            AppLogger.d(TAG, "Received internal navigation to: $destination")
        }

        val uri = intent?.data
        if (uri != null && (uri.scheme == "operit" || uri.scheme == "twent")) {
            when (uri.host) {
                "github-oauth-callback" -> {
                    val code = uri.getQueryParameter("code")
                    if (code != null) {
                        AppLogger.d(TAG, "GitHub OAuth code received: $code")
                        handleGitHubOAuthCode(code)
                    } else {
                        val error = uri.getQueryParameter("error")
                        AppLogger.e(TAG, "GitHub OAuth error: $error")
                    }
                    return
                }
                "mcp-oauth-callback" -> {
                    val code = uri.getQueryParameter("code")
                    val state = uri.getQueryParameter("state")
                    if (code != null) {
                        AppLogger.d(TAG, "MCP OAuth code received: $code, state: $state")
                        handleMCPOAuthCallback(code, state)
                    } else {
                        val error = uri.getQueryParameter("error")
                        AppLogger.e(TAG, "MCP OAuth error: $error")
                        Toast.makeText(this, "MCP OAuth failed: $error", Toast.LENGTH_LONG).show()
                    }
                    return
                }
            }
        }

        // Handle Supabase auth-callback
        if (uri != null && uri.scheme == "twent" && uri.host == "auth-callback") {
            pendingOAuthCallback = uri
            setAppContent()
            return
        }

        // Handle opened and shared files
        when (intent?.action) {
            Intent.ACTION_VIEW -> {
                // Handle "Open with" action
                intent.data?.let { uri ->
                    if (uri.scheme == "http" || uri.scheme == "https") {
                        pendingSharedLinks = listOf(uri.toString())
                        AppLogger.d(TAG, "Received link to open: $uri")
                    } else {
                        pendingSharedFileUris = listOf(uri)
                        AppLogger.d(TAG, "Received file to open: $uri")
                    }
                }
            }
            Intent.ACTION_SEND -> {
                // Handle "Share" action
                @Suppress("DEPRECATION")
                val uri = if (Build.VERSION.SDK_INT >= 33) { // Build.VERSION_CODES.TIRAMISU
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                }
                uri?.let {
                    pendingSharedFileUris = listOf(it)
                    AppLogger.d(TAG, "Received shared file: $it")
                    return
                }

                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!sharedText.isNullOrBlank()) {
                    val urls = extractHttpUrls(sharedText)
                    if (urls.isNotEmpty()) {
                        pendingSharedLinks = urls
                        AppLogger.d(TAG, "Received shared link(s): ${urls.size}")
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val uris = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                }
                if (!uris.isNullOrEmpty()) {
                    pendingSharedFileUris = uris
                    AppLogger.d(TAG, "Received shared files: ${uris.size}")
                }

                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!sharedText.isNullOrBlank()) {
                    val urls = extractHttpUrls(sharedText)
                    if (urls.isNotEmpty()) {
                        pendingSharedLinks = urls
                        AppLogger.d(TAG, "Received shared link(s): ${urls.size}")
                    }
                }
            }
        }
    }

    private fun extractHttpUrls(text: String): List<String> {
        val regex = Regex("https?://[^\\s<>\\\"]+", setOf(RegexOption.IGNORE_CASE))
        return regex.findAll(text)
            .map { it.value.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
    }


    private fun performInitialChecks() {
        lifecycleScope.launch {
            // 1. checknotifypermission（Android 13+）
            checkNotificationPermission()

            checkPermissionLevelSet()

            if (!showPermissionGuide && agreementPreferences.isAgreementAccepted()) {
                try {
                    val needsMigration = migrationManager.needsMigration()
                    AppLogger.d(TAG, "datacheck: needwant=$needsMigration")

                    showMigrationScreen = needsMigration

                    if (!needsMigration) {
                        startPluginLoading()
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "datacheckfailed", e)
                    startPluginLoading()
                }
            }

            initialChecksDone = true

            // settingsappcontent
            setAppContent()
        }
    }

    private fun checkMigrationNeeded() {
        lifecycleScope.launch {
            try {
                val needsMigration = migrationManager.needsMigration()
                AppLogger.d(TAG, "datacheck: needwant=$needsMigration")

                if (needsMigration) {
                    showMigrationScreen = true
                    setAppContent()
                } else {
                    startPluginLoading()
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "datacheckfailed", e)
                startPluginLoading()
            }
        }
    }

    private fun startPluginLoading() {
        pluginLoadingState.show()

        pluginLoadingState.startTimeoutCheck(30000L, lifecycleScope)

        lifecycleScope.launch {
            delay(500)
            pluginLoadingState.initializeMCPServer(this@MainActivity, lifecycleScope)
        }
    }

    private fun processPendingSharedFiles() {
        val uris = pendingSharedFileUris
        if (uris == null) {
            AppLogger.d(TAG, "No pending shared files to process")
            return
        }

        AppLogger.d(TAG, "Processing ${uris.size} pending shared file(s)")
        uris.forEachIndexed { index, uri ->
            AppLogger.d(TAG, "  [$index] URI: $uri")
        }

        lifecycleScope.launch {
            try {
                // Pass the URIs to the chat screen via SharedFileHandler
                SharedFileHandler.setSharedFiles(uris)
                AppLogger.d(TAG, "Successfully passed shared files to SharedFileHandler")
                pendingSharedFileUris = null
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to process shared files", e)
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.chat_process_shared_files_failed, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
                pendingSharedFileUris = null
            }
        }
    }

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(
                this,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        val currentTime = System.currentTimeMillis()

                        if (currentTime - backPressedTime > backPressedInterval) {
                            backPressedTime = currentTime
                            Toast.makeText(this@MainActivity, getString(R.string.press_back_again_to_exit), Toast.LENGTH_SHORT).show()
                        } else {
                            finish()
                        }
                    }
                }
        )
    }


    override fun onDestroy() {
        super.onDestroy()
        AppLogger.d(TAG, "onDestroy called")

        pluginLoadingState.hide()

        try {
            VirtualDisplayOverlay.hideAll()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error hiding VirtualDisplayOverlay in MainActivity.onDestroy", e)
        }

        anrMonitor.stop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLogger.d(TAG, "onConfigurationChanged: new orientation=${newConfig.orientation}, last orientation=${lastOrientation}")

        pluginLoadingState.hide()

        if (newConfig.orientation != lastOrientation) {
            val orientationBeforeChange = lastOrientation
            lastOrientation = newConfig.orientation

            if (showOrientationChangeDialog && newConfig.orientation == orientationBeforeChange) {
                showOrientationChangeDialog = false
                return
            }

            showOrientationChangeDialog = true
        }
    }

    // ======== initializecomponent ========
    private fun initializeComponents() {
        // initializetoolhandler（toolregisteralreadyinApplicationmediumdone）
        toolHandler = AIToolHandler.getInstance(this)

        // initializeMCPrepository
        mcpRepository = MCPRepository(this)

        anrMonitor = AnrMonitor(this, lifecycleScope)

        preferencesManager = UserPreferencesManager.getInstance(this)
        showPreferencesGuide = false
        AppLogger.d(
                TAG,
                "initializecheck: userdisabled"
        )

        agreementPreferences = AgreementPreferences(this)

        migrationManager = ChatHistoryMigrationManager(this)
    }

    // ======== checknotifypermission ========
    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            when {
                ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED -> {
                    AppLogger.d(TAG, "notifypermissionalready")
                }
                shouldShowRequestPermissionRationale(permission) -> {
                    AppLogger.d(TAG, "needwantshownotifypermissiondescription")
                    Toast.makeText(
                        this,
                        getString(R.string.notification_permission_rationale),
                        Toast.LENGTH_LONG
                    ).show()
                    notificationPermissionLauncher.launch(permission)
                }
                else -> {
                    AppLogger.d(TAG, "requestnotifypermission")
                    notificationPermissionLauncher.launch(permission)
                }
            }
        } else {
            AppLogger.d(TAG, "Android version < 13，noneneedrequestnotifypermission")
        }
    }

    private fun checkPermissionLevelSet() {
        val permissionLevel = androidPermissionPreferences.getPreferredPermissionLevel()
        AppLogger.d(TAG, "currentpermissionlevel: $permissionLevel")
        showPermissionGuide = permissionLevel == null
        AppLogger.d(
                TAG,
                "permissionlevelcheck: alreadysettings=${!showPermissionGuide}, will${if(showPermissionGuide) "" else "not"}showpermission"
        )
    }

    private fun setupPreferencesListener() {
        // lifecycleScope.launch {
        //     preferencesManager.getUserPreferencesFlow().collect { profile ->
        //         val newValue = !profile.isInitialized
        //         if (showPreferencesGuide != newValue) {
        //             showPreferencesGuide = newValue
        //             setAppContent()
        //         }
        //     }
        // }
    }

    private fun configureDisplaySettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                window.setSustainedPerformanceMode(true)
                AppLogger.d(TAG, "alreadysuccessrequesthighcanmode。")
            } catch (e: Exception) {
                AppLogger.w(TAG, "requesthighcanmodefailed。", e)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val highestMode = getHighestRefreshRate()
            if (highestMode > 0) {
                window.attributes.preferredDisplayModeId = highestMode
                AppLogger.d(TAG, "settingsshowmodeID: $highestMode")
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val refreshRate = getDeviceRefreshRate()
            if (refreshRate > 60f) {
                window.attributes.preferredRefreshRate = refreshRate
                AppLogger.d(TAG, "settingsrefresh: $refreshRate Hz")
            }
        }

        window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )
    }

    // ======== settingsappcontent ========
    private fun setAppContent() {
        setContent {
            OperitTheme {
                Box {
                    if (!initialChecksDone) {
                    } else {
                        // Check if needs to show onboarding (first launch)
                        if (!agreementPreferences.isAgreementAccepted()) {
                            TwentOnboardingScreen(
                                onComplete = {
                                    agreementPreferences.setAgreementAccepted(true)
                                    justCompletedOnboarding = true
                                    lifecycleScope.launch {
                                        delay(300)
                                        // checkPermissionLevelSet() - permission guide bypassed
                                        showPermissionGuide = false
                                        setAppContent()
                                    }
                                }
                            )
                        }
                        else if (showMigrationScreen) {
                            MigrationScreen(
                                    migrationManager = migrationManager,
                                    onComplete = {
                                        showMigrationScreen = false
                                        startPluginLoading()
                                        setAppContent()
                                    }
                            )
                        }

                        else {
                            processPendingSharedFiles()
                            processPendingSharedLinks()

                            CompositionLocalProvider(LocalPluginLoadingState provides pluginLoadingState) {
                                val initialNavItem = if (justCompletedOnboarding) {
                                    justCompletedOnboarding = false // state
                                    NavItem.Permissions
                                } else {
                                    NavItem.AiChat
                                }

                                OperitApp(
                                        initialNavItem = initialNavItem,
                                        toolHandler = toolHandler,
                                        pendingNavigationDestination = pendingNavigationDestination,
                                        pendingOAuthCallback = pendingOAuthCallback
                                )
                            }
                        }
                    }
                    PluginLoadingScreenWithState(
                            loadingState = pluginLoadingState,
                            modifier = Modifier.zIndex(10f) // correctinmostuplevel
                    )
                }

                if (showOrientationChangeDialog) {
                    OrientationChangeDialog(
                        onConfirm = {
                            showOrientationChangeDialog = false
                            recreate()
                        },
                        onDismiss = {
                            showOrientationChangeDialog = false
                        }
                    )
                }
            }
        }
    }

    // ======== settingsupdatemanager ========
    private fun setupUpdateManager() {
        // getUpdateManagerinstance
        updateManager = UpdateManager.getInstance(this)

        updateManager.updateStatus.observe(
                this,
                Observer { status ->
                    if (status is UpdateStatus.Available) {
                        showUpdateNotification(status)
                    }
                }
        )

        // autocheckupdate
        lifecycleScope.launch {
            delay(3000)
            checkForUpdates()
        }
    }

    private fun checkForUpdates() {
        if (updateCheckPerformed) return
        updateCheckPerformed = true

        val appVersion =
                try {
                    packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                } catch (e: PackageManager.NameNotFoundException) {
                    getString(R.string.unknown_value)
                }

        // usingUpdateManagercheckupdate
        lifecycleScope.launch {
            try {
                updateManager.checkForUpdatesSilently(appVersion)
            } catch (e: Exception) {
                AppLogger.e(TAG, "updatecheckfailed: ${e.message}")
            }
        }
    }

    private fun showUpdateNotification(updateInfo: UpdateStatus.Available) {
        val currentVersion =
                try {
                    packageManager.getPackageInfo(packageName, 0).versionName
                } catch (e: Exception) {
                    getString(R.string.unknown_value)
                }

        AppLogger.d(TAG, "nownewversion: ${updateInfo.newVersion}，currentversion: $currentVersion")

        Toast.makeText(
            this,
            getString(R.string.main_update_available_toast, updateInfo.newVersion),
            Toast.LENGTH_LONG
        ).show()
    }

    private fun getHighestRefreshRate(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val displayModes = display?.supportedModes ?: return 0
            var maxRefreshRate = 60f // Default to 60Hz
            var highestModeId = 0

            for (mode in displayModes) {
                if (mode.refreshRate > maxRefreshRate) {
                    maxRefreshRate = mode.refreshRate
                    highestModeId = mode.modeId
                }
            }
            AppLogger.d(TAG, "Selected display mode with refresh rate: $maxRefreshRate Hz")
            return highestModeId
        }
        return 0
    }

    private fun getDeviceRefreshRate(): Float {
        val windowManager = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
        val display =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    display
                } else {
                    @Suppress("DEPRECATION") windowManager.defaultDisplay
                }

        var refreshRate = 60f // Default refresh rate

        if (display != null) {
            try {
                @Suppress("DEPRECATION") val modes = display.supportedModes
                for (mode in modes) {
                    if (mode.refreshRate > refreshRate) {
                        refreshRate = mode.refreshRate
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error getting refresh rate", e)
            }
        }

        AppLogger.d(TAG, "Selected refresh rate: $refreshRate Hz")
        return refreshRate
    }

    private fun cleanTemporaryFiles() {
        lifecycleScope.launch {
            try {
                val tempDir = java.io.File(OperitPaths.cleanOnExitPathSdcard())
                if (tempDir.exists() && tempDir.isDirectory) {
                    val noMediaFile = java.io.File(tempDir, ".nomedia")
                    if (!noMediaFile.exists()) {
                        noMediaFile.createNewFile()
                    }

                    AppLogger.d(TAG, "startcleanuptemporaryfiledirectory: ${tempDir.absolutePath}")

                    fun deleteRecursively(file: java.io.File, isRoot: Boolean = false): Int {
                        var deletedCount = 0
                        if (file.isDirectory) {
                            val children = file.listFiles()
                            children?.forEach { child ->
                                deletedCount += deleteRecursively(child, isRoot = false)
                            }
                            if (!isRoot && file.exists()) {
                                if (file.delete()) {
                                }
                            }
                        } else if (file.isFile) {
                            val isRootNoMedia =
                                    (file.parentFile?.absolutePath == tempDir.absolutePath &&
                                            file.name == ".nomedia")
                            if (!isRootNoMedia && file.delete()) {
                                deletedCount++
                            }
                        }
                        return deletedCount
                    }

                    val totalDeleted = deleteRecursively(tempDir, isRoot = true)
                    AppLogger.d(TAG, "alreadydelete${totalDeleted}temporaryfile")
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "cleanuptemporaryfilefailed", e)
            }
        }
    }
}

@Composable
private fun OrientationChangeDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(id = R.string.dialog_title_orientation_change)) },
        text = { Text(text = stringResource(id = R.string.dialog_message_orientation_change)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(id = R.string.dialog_button_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(id = R.string.dialog_button_dismiss))
            }
        }
    )
}
