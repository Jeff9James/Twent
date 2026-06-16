package com.ai.assistance.operit.ui.features.miniapp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.data.miniapp.MiniAppManager
import com.ai.assistance.operit.data.miniapp.PermissionMapper
import com.ai.assistance.operit.data.miniapp.MiniAppTemplates
import com.ai.assistance.operit.data.model.MiniApp
import com.ai.assistance.operit.data.model.MiniAppType
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

/**
 * ViewModel for the MiniApp screen.
 */
class MiniAppViewModel : ViewModel() {

    private val _miniApps = mutableStateListOf<MiniApp>()
    val miniApps: List<MiniApp> = _miniApps

    private val _isLoading = mutableStateOf(false)
    val isLoading: State<Boolean> = _isLoading

    private val _error = mutableStateOf<String?>(null)
    val error: State<String?> = _error

    private val _selectedApp = mutableStateOf<MiniApp?>(null)
    val selectedApp: State<MiniApp?> = _selectedApp

    private val _isViewingApp = mutableStateOf(false)
    val isViewingApp: State<Boolean> = _isViewingApp

    private val _filterType = mutableStateOf<MiniAppType?>(null)
    val filterType: State<MiniAppType?> = _filterType

    private var manager: MiniAppManager? = null

    fun initialize(ctx: Context) {
        manager = MiniAppManager.getInstance(ctx)
    }

    fun loadMiniApps() {
        val mgr = manager ?: return

        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            val currentFilter = _filterType.value
            mgr.listMiniApps(currentFilter).fold(
                onSuccess = { apps ->
                    _miniApps.clear()
                    _miniApps.addAll(apps)
                    _isLoading.value = false
                },
                onFailure = { e ->
                    _error.value = "Failed to load mini-apps: ${e.message}"
                    _isLoading.value = false
                }
            )
        }
    }

    fun setFilter(type: MiniAppType?) {
        _filterType.value = type
        loadMiniApps()
    }

    fun openApp(app: MiniApp, ctx: Context) {
        // Start server FIRST (this is now a suspend function that waits for server to be ready)
        viewModelScope.launch {
            MiniAppManager.getInstance(ctx).ensureServerRunning(ctx)
            _selectedApp.value = app
            _isViewingApp.value = true
        }
    }

    fun closeApp() {
        _selectedApp.value = null
        _isViewingApp.value = false
    }

    fun deleteApp(app: MiniApp, onComplete: () -> Unit) {
        val mgr = manager ?: return
        viewModelScope.launch {
            mgr.deleteMiniApp(app.id, app.type).fold(
                onSuccess = {
                    _miniApps.remove(app)
                    onComplete()
                },
                onFailure = { e ->
                    _error.value = "Failed to delete: ${e.message}"
                }
            )
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun createFromTemplate(template: com.ai.assistance.operit.data.miniapp.MiniAppTemplate, ctx: Context, onComplete: () -> Unit) {
        val mgr = MiniAppManager.getInstance(ctx)
        viewModelScope.launch {
            val scaffold = com.ai.assistance.operit.data.miniapp.MiniAppScaffold.FromTemplate(
                template = template,
                name = template.name,
                type = MiniAppType.PERSISTENT
            )
            mgr.createMiniApp(scaffold).fold(
                onSuccess = {
                    loadMiniApps()
                    onComplete()
                },
                onFailure = { e ->
                    _error.value = "Failed to create: ${e.message}"
                }
            )
        }
    }
}

/**
 * Main Mini-App screen with list/grid view and app launcher.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniAppScreen(
    onGoBack: () -> Unit = {},
    viewModel: MiniAppViewModel = viewModel(factory = object : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            @Suppress("UNCHECKED_CAST")
            return MiniAppViewModel() as T
        }
    })
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.initialize(context)
        viewModel.loadMiniApps()
        // Reset viewer state when screen is first shown (e.g. from sidebar navigation)
        viewModel.closeApp()
    }

    LaunchedEffect(viewModel.error.value) {
        viewModel.error.value?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (viewModel.isViewingApp.value && viewModel.selectedApp.value != null) {
                // Show mini-app name in TopAppBar when viewing
                TopAppBar(
                    title = { Text(viewModel.selectedApp.value!!.name) },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.closeApp() }) {
                            Icon(Icons.Default.ArrowBack, "Back to Mini-Apps")
                        }
                    }
                )
            } else {
                // Show Mini-Apps title and filter when listing
                TopAppBar(
                    title = { Text("Mini-Apps") },
                    navigationIcon = {
                        IconButton(onClick = onGoBack) {
                            Icon(Icons.Default.ArrowBack, "Back")
                        }
                    },
                    actions = {
                        // Filter chip
                        FilterChip(
                            selected = viewModel.filterType.value != null,
                            onClick = {
                                viewModel.setFilter(if (viewModel.filterType.value == null) MiniAppType.PERSISTENT else null)
                            },
                            label = {
                                Text(
                                    if (viewModel.filterType.value == null) "All"
                                    else if (viewModel.filterType.value == MiniAppType.PERSISTENT) "Persistent"
                                    else "Ephemeral"
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (viewModel.filterType.value == null) Icons.Default.List else Icons.Default.FilterList,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }
                )
            }
        }
    ) { padding ->
        if (viewModel.isViewingApp.value && viewModel.selectedApp.value != null) {
            // When viewing a mini-app, apply the Scaffold's padding (topbar height)
            // AND the system bar insets (status bar at top, nav bar at bottom).
            // The MiniAppViewer itself renders the browser-tab chrome (URL bar
            // + reload + more menu) and the rounded WebView "tab" below it.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .windowInsetsPadding(WindowInsets.systemBars)
            ) {
                MiniAppViewer(
                    miniApp = viewModel.selectedApp.value!!,
                    onGoBack = { viewModel.closeApp() }
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // Templates quick-create row
                TemplateQuickCreateRow(
                    onSelectTemplate = { template ->
                        viewModel.createFromTemplate(template, context) {
                            scope.launch {
                                snackbarHostState.showSnackbar("Created: ${template.name}")
                            }
                        }
                    }
                )

                // Mini-app list
                if (viewModel.isLoading.value) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (viewModel.miniApps.isEmpty()) {
                    EmptyMiniAppsView()
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(viewModel.miniApps, key = { it.id }) { app ->
                            MiniAppCard(
                                miniApp = app,
                                onClick = { viewModel.openApp(app, context) },
                                onDelete = { viewModel.deleteApp(app) {} }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateQuickCreateRow(
    onSelectTemplate: (com.ai.assistance.operit.data.miniapp.MiniAppTemplate) -> Unit
) {
    val templates = MiniAppTemplates.ALL

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            "Quick Create",
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            templates.forEach { template ->
                SuggestionChip(
                    onClick = { onSelectTemplate(template) },
                    label = { Text(template.name, maxLines = 1) },
                    icon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
        }
    }
}

@Composable
private fun MiniAppCard(
    miniApp: MiniApp,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var showDeleteDialog by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = miniApp.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                miniApp.description?.let { desc ->
                    Text(
                        text = desc,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    // Type badge
                    Surface(
                        color = if (miniApp.type == MiniAppType.PERSISTENT)
                            MaterialTheme.colorScheme.primaryContainer
                        else
                            MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.padding(2.dp)
                    ) {
                        Text(
                            text = miniApp.type.name.lowercase(),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (miniApp.type == MiniAppType.PERSISTENT)
                                MaterialTheme.colorScheme.onPrimaryContainer
                            else
                                MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    // Date
                    Text(
                        text = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(miniApp.createdAt)),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(onClick = { showDeleteDialog = true }) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = "Delete",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Mini-App") },
            text = { Text("Are you sure you want to delete \"${miniApp.name}\"? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete()
                    showDeleteDialog = false
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun EmptyMiniAppsView() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Icon(
                Icons.Default.Apps,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "No mini-apps yet",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Ask the AI agent to create one, or use a template above.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    }
}

/**
 * Browser-style viewer for a mini-app.
 *
 * Renders a Chrome-on-Android-like tab:
 *
 *  ┌─────────────────────────────────────────────────────┐
 *  │ ←  [🔒] mini-app-id (short)  [⟳]  [⋮]            │  <- address bar
 *  │ ▓▓▓▓▓▓▓▓░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░ │  <- thin progress
 *  ├─────────────────────────────────────────────────────┤
 *  │                                                     │
 *  │           ┌───────────────────────────────┐         │  <- rounded card
 *  │           │                               │         │
 *  │           │          WebView              │         │
 *  │           │       (mini-app HTML)         │         │
 *  │           │                               │         │
 *  │           └───────────────────────────────┘         │
 *  │                                                     │
 *  └─────────────────────────────────────────────────────┘
 *
 * The WebView sits inside a rounded "tab" card so it feels like a
 * floating browser tab rather than a rectangular slab. The progress bar
 * replaces the full-screen loading spinner. The address bar exposes
 * reload + open-in-browser + desktop mode + clear data.
 */
@Composable
fun MiniAppViewer(
    miniApp: MiniApp,
    onGoBack: () -> Unit
) {
    val context = LocalContext.current
    val url = remember(miniApp.id) { MiniAppManager.getInstance(context).getMiniAppUrl(miniApp) }
    // Friendlier display URL — strip the http://localhost:port prefix and
    // show just the mini-app's virtual path so the bar reads like a normal
    // browser tab.
    val displayUrl = remember(url) { prettifyMiniAppUrl(url) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Log the URL for debugging
    LaunchedEffect(miniApp.id) {
        AppLogger.d("MiniAppViewer", "Opening mini-app: ${miniApp.name}, URL: $url")
        AppLogger.d("MiniAppViewer", "Mini-app ID: ${miniApp.id}, Type: ${miniApp.type}")
    }

    // ----- WebView state -----
    var webViewLoaded by remember { mutableStateOf(false) }
    var webViewError by remember { mutableStateOf<String?>(null) }
    var pageTitle by remember { mutableStateOf<String?>(null) }
    var loadProgress by remember { mutableStateOf(0) }

    // ----- UI state -----
    var menuExpanded by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }

    val controller = remember(miniApp.id) { MiniAppWebViewController() }

    // Construct the AI bridge (with the mini-app's declared AI features) and
    // the native bridge (with the mini-app's declared native APIs). Both
    // bridges are passed to createMiniAppWebView so the WebView can route
    // JS calls into the right Kotlin handlers.
    val aiBridge = remember(miniApp.id) { MiniAppAiBridge(context, aiFeatures = miniApp.aiFeatures) }
    val nativeBridge = remember(miniApp.id) {
        MiniAppNativeBridge(context, enabledApis = miniApp.nativeApis)
    }

    // The Scaffold content lambda is a single composable, so we wrap the
    // browser tab + the snackbar host in one outer Box. The Column holds the
    // actual tab UI; the SnackbarHost overlays on top of it.
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // ----- Browser-tab chrome (address bar + progress) -----
            BrowserAddressBar(
                displayUrl = displayUrl,
                pageTitle = pageTitle,
                loadProgress = loadProgress,
                menuExpanded = menuExpanded,
                onMenuToggle = { menuExpanded = !menuExpanded },
                onMenuDismiss = { menuExpanded = false },
                onRefresh = {
                    if (webViewError != null) {
                        // Retry: clear the error and reload the URL on the WebView
                        webViewError = null
                        webViewLoaded = false
                        controller.loadUrl(url)
                    } else {
                        controller.reload()
                    }
                },
                desktopMode = controller.desktopMode,
                onToggleDesktop = { controller.desktopMode = !controller.desktopMode },
                onOpenExternal = {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    }.onFailure { e ->
                        AppLogger.w("MiniAppViewer", "Open in browser failed", e)
                    }
                },
                onCopyUrl = {
                    copyToClipboard(context, url)
                    scope.launch {
                        snackbarHostState.showSnackbar("URL copied")
                    }
                },
                onClearData = {
                    menuExpanded = false
                    showClearDataDialog = true
                }
            )

            // ----- Web content "tab" -----
            // The WebView is wrapped in a rounded Surface so it looks like a
            // floating browser tab, not a screen-spanning rectangle. The bottom
            // padding keeps the content above the system nav bar so nothing is
            // cropped off.
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(bottomStart = 0.dp, bottomEnd = 0.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    // The actual WebView card with rounded corners.
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        shadowElevation = 2.dp,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AndroidView(
                                factory = { ctx ->
                                    val webView = createMiniAppWebView(
                                        context = ctx,
                                        aiBridge = aiBridge,
                                        nativeBridge = nativeBridge,
                                        onPermissionGranted = { resources ->
                                            AppLogger.d("MiniAppViewer", "Permissions granted: ${resources.joinToString()}")
                                        },
                                        onPermissionDenied = { resources ->
                                            AppLogger.w("MiniAppViewer", "Permissions denied: ${resources.joinToString()}")
                                        },
                                        onNotify = { message ->
                                            AppLogger.d("MiniAppViewer", "Mini-app notify: $message")
                                        },
                                        onTitleChanged = { title ->
                                            // The bridge also reports the page's
                                            // <title>; if the page doesn't set
                                            // one, fall back to the mini-app's
                                            // declared name.
                                            pageTitle = title.ifBlank { null }
                                        },
                                        onProgressChanged = { progress ->
                                            loadProgress = progress
                                        },
                                        onPageStarted = {
                                            loadProgress = 0
                                        },
                                        onPageFinished = { _ ->
                                            webViewLoaded = true
                                            webViewError = null
                                        },
                                        controller = controller
                                    )
                                    // Hook in main-frame error detection.
                                    webView.webViewClient = object : android.webkit.WebViewClient() {
                                        override fun onPageFinished(view: android.webkit.WebView?, u: String?) {
                                            super.onPageFinished(view, u)
                                            webViewLoaded = true
                                            webViewError = null
                                        }

                                        override fun onReceivedError(
                                            view: android.webkit.WebView?,
                                            request: android.webkit.WebResourceRequest?,
                                            error: android.webkit.WebResourceError?
                                        ) {
                                            super.onReceivedError(view, request, error)
                                            if (request?.isForMainFrame == true) {
                                                webViewError = error?.description?.toString() ?: "Failed to load"
                                                AppLogger.e("MiniAppViewer", "WebView error: $webViewError for URL: $url")
                                            }
                                        }
                                    }
                                    // Wait for the local server to be ready
                                    // (500ms is already waited inside
                                    // ensureServerRunning). Delay a touch more
                                    // so the WebView is fully laid out before
                                    // the first loadUrl() call.
                                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                        AppLogger.d("MiniAppViewer", "Loading URL: $url")
                                        webView.loadUrl(url)
                                    }, 100)
                                    webView
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(14.dp))
                            )

                            // Initial-load overlay: a thin top progress bar (so
                            // the tab feels alive) plus a centered hint on first
                            // load. The full-screen spinner was killing the
                            // "browser tab" feel.
                            if (loadProgress in 1..99) {
                                LinearProgressIndicator(
                                    progress = { loadProgress / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.TopCenter),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = Color.Transparent
                                )
                            }
                            if (!webViewLoaded && webViewError == null && loadProgress == 0) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            "Loading mini-app…",
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Main-frame error overlay (replaces the tab body
                            // with a retry card; the address bar stays visible
                            // so the user can still see where they were).
                            if (webViewError != null) {
                                Surface(
                                    modifier = Modifier.fillMaxSize(),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Warning,
                                            contentDescription = null,
                                            modifier = Modifier.size(40.dp),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            "Couldn't load mini-app",
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 16.sp
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = webViewError!!,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        FilledTonalButton(onClick = {
                                            webViewError = null
                                            webViewLoaded = false
                                            controller.loadUrl(url)
                                        }) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Retry")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } // Column

        // Snackbar host overlay (for "URL copied" etc.).
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        )
    } // outer Box

    // Confirm before wiping the mini-app's localStorage.
    if (showClearDataDialog) {
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            icon = { Icon(Icons.Default.Storage, contentDescription = null) },
            title = { Text("Clear mini-app data?") },
            text = {
                Text(
                    "This will sign the mini-app out of any services and reset its saved preferences. " +
                        "The mini-app itself will not be deleted."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    controller.clearStorage()
                    showClearDataDialog = false
                    scope.launch {
                        snackbarHostState.showSnackbar("Mini-app data cleared")
                    }
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Chrome-on-Android-style address bar. Shows:
 *
 * - back chevron (closes the viewer)
 * - lock icon
 * - the mini-app's URL (or page title when loaded)
 * - a thin LinearProgressIndicator that doubles as a load progress bar
 * - refresh button (Chrome-style: becomes an X while loading)
 * - more menu (3-dots) with: open in browser, copy URL, desktop mode toggle,
 *   clear mini-app data
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserAddressBar(
    displayUrl: String,
    pageTitle: String?,
    loadProgress: Int,
    menuExpanded: Boolean,
    onMenuToggle: () -> Unit,
    onMenuDismiss: () -> Unit,
    onRefresh: () -> Unit,
    desktopMode: Boolean,
    onToggleDesktop: () -> Unit,
    onOpenExternal: () -> Unit,
    onCopyUrl: () -> Unit,
    onClearData: () -> Unit
) {
    val shownText = pageTitle?.takeIf { it.isNotBlank() } ?: displayUrl
    val isSecure = displayUrl.startsWith("localhost") || displayUrl.startsWith("127.")
    Column {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // URL pill. Looks like Chrome's omnibox: a rounded, subtly
                // tinted rectangle with the URL inside.
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 36.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (isSecure) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = shownText,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (desktopMode) {
                            Icon(
                                imageVector = Icons.Default.DesktopWindows,
                                contentDescription = "Desktop mode",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                // Refresh button (Chrome-style).
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Reload",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 3-dots menu.
                Box {
                    IconButton(
                        onClick = onMenuToggle,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = onMenuDismiss
                    ) {
                        DropdownMenuItem(
                            text = { Text("Open in browser") },
                            leadingIcon = { Icon(Icons.Default.OpenInBrowser, contentDescription = null) },
                            onClick = { onMenuDismiss(); onOpenExternal() }
                        )
                        DropdownMenuItem(
                            text = { Text("Copy URL") },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                            onClick = { onMenuDismiss(); onCopyUrl() }
                        )
                        DropdownMenuItem(
                            text = { Text(if (desktopMode) "Switch to mobile site" else "Switch to desktop site") },
                            leadingIcon = {
                                Icon(
                                    if (desktopMode) Icons.Default.Smartphone else Icons.Default.Devices,
                                    contentDescription = null
                                )
                            },
                            onClick = { onMenuDismiss(); onToggleDesktop() }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Clear mini-app data", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Storage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = onClearData
                        )
                    }
                }
            }
        }

        // Thin progress bar — Chrome-style: appears as soon as a load starts
        // and disappears once the page is fully loaded. The bar is glued to
        // the bottom of the address bar, exactly like in Chrome.
        AnimatedVisibility(visible = loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadProgress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
        }
    }
}

/**
 * Strip the http://localhost:PORT prefix and other noise from a mini-app
 * URL so the address bar reads like a real browser tab.
 *
 * Example: `http://localhost:8095/mini_app/abc-123/index.html`
 *     ->   `mini-app · abc-123`
 */
private fun prettifyMiniAppUrl(raw: String): String {
    val noScheme = raw
        .removePrefix("http://")
        .removePrefix("https://")
    // strip the host:port/ prefix
    val firstSlash = noScheme.indexOf('/')
    val path = if (firstSlash >= 0) noScheme.substring(firstSlash + 1) else noScheme
    val segments = path.split('/').filter { it.isNotBlank() }
    if (segments.size >= 2 && segments[0] == "mini_app") {
        val id = segments[1]
        val shortId = if (id.length > 8) id.take(8) + "…" else id
        return "mini-app · $shortId"
    }
    return raw
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Mini-app URL", text))
}

@Composable
private fun PermissionWarningBanner(
    missingPermissions: List<String>,
    onOpenSettings: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "This app needs: ${missingPermissions.joinToString(", ")}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(
                    "Open Settings",
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
    context.startActivity(intent)
}

@Composable
private fun VisionRequiredDialog(
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Default.Visibility,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Vision Capability Required") },
        text = {
            Column {
                Text("This mini-app needs to send images to the AI model, but your currently configured model doesn't support vision.")
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Please go to Settings → Models & Parameters Configuration and select a vision-enabled model (e.g. GPT-4o, Claude 3, Gemini Pro Vision).",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onOpenSettings) {
                Text("Open Settings")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
