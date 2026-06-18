package com.ai.assistance.operit.ui.features.miniapp

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.data.miniapp.MiniAppManager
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
            // Always show the Mini-Apps title / filter here. The mini-app
            // viewer (MiniAppViewer) renders its OWN top bar with the
            // mini-app's name + back button, so we do not need a conditional
            // top bar in this outer Scaffold.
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
    ) { padding ->
        if (viewModel.isViewingApp.value && viewModel.selectedApp.value != null) {
            // When viewing a mini-app, MiniAppViewer manages its own Scaffold
            // (its own top bar with the mini-app's name) and the WebView fills
            // the entire content area below it. No extra padding/windowInsets
            // wrapping is needed here — the inner Scaffold handles all of that,
            // matching the first commit's working layout (52423d35).
            MiniAppViewer(
                miniApp = viewModel.selectedApp.value!!,
                onGoBack = { viewModel.closeApp() }
            )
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
 * Layout:
 *
 *  ┌─────────────────────────────────────────────────────┐
 *  │ ←  mini-app name                                    │  <- top app bar
 *  ├─────────────────────────────────────────────────────┤
 *  │ ← → ⟳ [🔒] mini-app-id (short)  [⋮]              │  <- address bar
 *  │ ▓▓▓▓▓▓▓▓░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░ │  <- thin progress
 *  ├─────────────────────────────────────────────────────┤
 *  │                                                     │
 *  │                                                     │
 *  │                WebView (mini-app HTML)              │  <- full remaining
 *  │                                                     │     height, edge-
 *  │                                                     │     to-edge
 *  │                                                     │
 *  │                                                     │
 *  └─────────────────────────────────────────────────────┘
 *
 * The address bar hides on scroll-down (like Chrome on Android) and
 * re-appears on scroll-up. The Android back button navigates the WebView
 * history while the viewer is on screen, and falls back to closing the
 * viewer when at the top of the history.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniAppViewer(
    miniApp: MiniApp,
    onGoBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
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
    var showFindDialog by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findActiveMatchOrdinal by remember { mutableStateOf(0) }
    var findActiveMatchCount by remember { mutableStateOf(0) }
    var isAddressBarEditing by remember { mutableStateOf(false) }
    var addressBarDraft by remember { mutableStateOf(url) }

    // ----- Toolbar hide-on-scroll -----
    // toolbarVisible: whether the browser chrome is fully visible.
    // We start with it visible. As the user scrolls down, we hide the bar.
    // As the user scrolls up, we re-show it. When the page scrolls back to
    // the top, the bar is shown again.
    var toolbarVisible by remember { mutableStateOf(true) }
    // Animated translation for the chrome so it slides smoothly.
    val toolbarOffsetY by animateDpAsState(
        targetValue = if (toolbarVisible) 0.dp else (-96).dp,
        animationSpec = tween(durationMillis = 200),
        label = "toolbarOffsetY"
    )

    val controller = remember(miniApp.id) { MiniAppWebViewController() }

    // Construct the AI bridge (with the mini-app's declared AI features) and
    // the native bridge (with the mini-app's declared native APIs). Both
    // bridges are passed to createMiniAppWebView so the WebView can route
    // JS calls into the right Kotlin handlers.
    val aiBridge = remember(miniApp.id) { MiniAppAiBridge(context, aiFeatures = miniApp.aiFeatures) }
    val nativeBridge = remember(miniApp.id) {
        MiniAppNativeBridge(context, enabledApis = miniApp.nativeApis)
    }

    // ----- Wire controller callbacks -----
    // The controller exposes a `state` field that's a mirror of the
    // WebView's state. We observe it and republish via Compose state so
    // the back/forward/stop/zoom buttons re-render.
    val webState = controller.state
    LaunchedEffect(controller) {
        controller.onStateChanged = { newState -> /* state.value is a data class — Compose will recompose when we read it */ }
        controller.onFindResultChanged = { ordinal, count ->
            findActiveMatchOrdinal = ordinal
            findActiveMatchCount = count
        }
        controller.onScrollChanged = { oldY, scrollY, isAtTop ->
            if (isAtTop) {
                toolbarVisible = true
            } else if (scrollY > oldY + 8) {
                // scrolling down → hide
                toolbarVisible = false
            } else if (scrollY < oldY - 8) {
                // scrolling up → show
                toolbarVisible = true
            }
        }
        controller.onDownloadRequested = { dUrl, ua, contentDisp, mimetype ->
            scope.launch {
                try {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(dUrl))
                    if (mimetype.isNotBlank()) i.setDataAndType(Uri.parse(dUrl), mimetype)
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(i)
                } catch (e: Throwable) {
                    snackbarHostState.showSnackbar("No app can open this file")
                }
            }
        }
        controller.onLongPressHit = { type, extra ->
            when (type) {
                android.webkit.WebView.HitTestResult.IMAGE_TYPE,
                android.webkit.WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    extra?.let { imageUrl ->
                        scope.launch { snackbarHostState.showSnackbar("Image: ${imageUrl.take(80)}") }
                    }
                }
                android.webkit.WebView.HitTestResult.PHONE_TYPE,
                android.webkit.WebView.HitTestResult.EMAIL_TYPE,
                android.webkit.WebView.HitTestResult.GEO_TYPE -> {
                    extra?.let { v ->
                        scope.launch { snackbarHostState.showSnackbar("Detected: $v") }
                    }
                }
            }
        }
    }

    // ----- File-chooser launcher -----
    // When the page triggers an `<input type="file">`, the WebChromeClient
    // calls [MiniAppWebViewController.onFileChooserRequested], which we
    // hook up here to launch the system file picker. The picker returns
    // a list of URIs; we forward them back to the WebView via
    // [MiniAppWebViewController.deliverFileChooserResult].
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        controller.deliverFileChooserResult(uris.toTypedArray())
    }
    LaunchedEffect(controller, fileChooserLauncher) {
        controller.onFileChooserRequested = {
            fileChooserLauncher.launch("*/*")
        }
    }

    // ----- Back button: WebView history → close viewer -----
    // BackHandler runs BEFORE the WebView's own back handling. We always
    // enable it: if the WebView can go back, do that; otherwise, let
    // the viewer close.
    BackHandler(enabled = true) {
        if (!controller.goBack()) {
            onGoBack()
        }
        // After going back, the bar may be hidden — re-show it.
        toolbarVisible = true
    }

    // Whenever the user switches between desktop/mobile, force the bar
    // back to visible so the new mode is announced.
    LaunchedEffect(controller.desktopMode) {
        toolbarVisible = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(miniApp.name) },
                navigationIcon = {
                    IconButton(onClick = onGoBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back to Mini-Apps")
                    }
                }
            )
        }
    ) { padding ->
        // The content is a Column: the chrome (address bar + progress) on
        // top, the WebView below. We translate the chrome vertically via
        // graphicsLayer so it slides out of view when the user scrolls
        // down. The WebView itself fills the entire content area, so when
        // the chrome is hidden the page gets more vertical real estate —
        // exactly like Chrome mobile's "hide toolbar on scroll".
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = toolbarOffsetY.toPx() }
                    .zIndex(1f)
            ) {
                BrowserAddressBar(
                    displayUrl = displayUrl,
                    pageTitle = pageTitle,
                    loadProgress = loadProgress,
                    state = webState,
                    menuExpanded = menuExpanded,
                    onMenuToggle = { menuExpanded = !menuExpanded },
                    onMenuDismiss = { menuExpanded = false },
                    onBack = { if (!controller.goBack()) onGoBack() },
                    onForward = { controller.goForward() },
                    onStopOrRefresh = {
                        if (webState.isLoading) controller.stopLoading() else controller.reload()
                    },
                    isEditing = isAddressBarEditing,
                    editingDraft = addressBarDraft,
                    onEditStart = {
                        addressBarDraft = webState.currentUrl ?: displayUrl
                        isAddressBarEditing = true
                    },
                    onEditChange = { addressBarDraft = it },
                    onEditSubmit = {
                        isAddressBarEditing = false
                        val target = addressBarDraft.trim()
                        if (target.isNotEmpty()) {
                            controller.loadUrl(target)
                        }
                    },
                    onEditCancel = { isAddressBarEditing = false },
                    onFind = {
                        showFindDialog = true
                        findQuery = ""
                        findActiveMatchCount = 0
                        findActiveMatchOrdinal = 0
                    },
                    onShare = { controller.sharePage(context) },
                    onPrint = { controller.printPage(activity, documentName = miniApp.name) },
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
                    onDesktopMode = { controller.desktopMode = !controller.desktopMode },
                    desktopMode = controller.desktopMode,
                    onClearData = {
                        menuExpanded = false
                        showClearDataDialog = true
                    }
                )
            }

            // ----- Web content area (edge-to-edge, full size) -----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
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
                                pageTitle = title.ifBlank { null }
                            },
                            onProgressChanged = { progress ->
                                loadProgress = progress
                            },
                            onPageStarted = { _ ->
                                loadProgress = 0
                            },
                            onPageFinished = { _ ->
                                webViewLoaded = true
                                webViewError = null
                            },
                            onReceivedError = { _, description, _ ->
                                webViewError = description
                            },
                            controller = controller
                        )
                        // Wait for the local server to be ready
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            AppLogger.d("MiniAppViewer", "Loading URL: $url")
                            webView.loadUrl(url)
                        }, 100)
                        webView
                    },
                    modifier = Modifier.fillMaxSize()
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
        } // Column

        // Snackbar host overlay (for "URL copied" etc.).
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter
        ) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 16.dp)
            )
        }
    } // Scaffold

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

    // Find-in-page dialog. Chrome on Android shows this as a bottom sheet;
    // we use a top-of-screen bar inside an AlertDialog to match the look.
    if (showFindDialog) {
        FindInPageDialog(
            query = findQuery,
            onQueryChange = { q ->
                findQuery = q
                controller.findInPage(q)
            },
            matchCount = findActiveMatchCount,
            matchOrdinal = findActiveMatchOrdinal,
            onPrev = { controller.findNext(false) },
            onNext = { controller.findNext(true) },
            onClose = {
                controller.clearFindInPage()
                showFindDialog = false
            }
        )
    }
}

/**
 * Chrome-on-Android-style address bar. Shows:
 *
 * - back chevron (WebView history)
 * - forward chevron (WebView history)
 * - stop/refresh button (Chrome-style: X while loading, ⟳ when idle)
 * - lock icon + URL pill (editable on tap)
 * - desktop-mode badge inside the pill
 * - find / share / print / more-menu actions
 * - thin progress bar glued to the bottom (Chrome-style)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserAddressBar(
    displayUrl: String,
    pageTitle: String?,
    loadProgress: Int,
    state: MiniAppWebViewState,
    menuExpanded: Boolean,
    onMenuToggle: () -> Unit,
    onMenuDismiss: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onStopOrRefresh: () -> Unit,
    isEditing: Boolean,
    editingDraft: String,
    onEditStart: () -> Unit,
    onEditChange: (String) -> Unit,
    onEditSubmit: () -> Unit,
    onEditCancel: () -> Unit,
    onFind: () -> Unit,
    onShare: () -> Unit,
    onPrint: () -> Unit,
    onOpenExternal: () -> Unit,
    onCopyUrl: () -> Unit,
    onDesktopMode: () -> Unit,
    desktopMode: Boolean,
    onClearData: () -> Unit
) {
    val shownText = pageTitle?.takeIf { it.isNotBlank() } ?: displayUrl
    val isSecure = displayUrl.startsWith("localhost") || displayUrl.startsWith("127.")
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(isEditing) {
        if (isEditing) {
            focusRequester.requestFocus()
        }
    }

    Column {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                // Back button (WebView history)
                IconButton(
                    onClick = onBack,
                    enabled = state.canGoBack,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronLeft,
                        contentDescription = "Back",
                        tint = if (state.canGoBack)
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Forward button (WebView history)
                IconButton(
                    onClick = onForward,
                    enabled = state.canGoForward,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Forward",
                        tint = if (state.canGoForward)
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Stop/Refresh button. Chrome-style: the icon switches
                // between an X (while loading) and ⟳ (when idle).
                IconButton(
                    onClick = onStopOrRefresh,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = if (state.isLoading) Icons.Default.Close else Icons.Default.Refresh,
                        contentDescription = if (state.isLoading) "Stop" else "Reload",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // URL pill. Looks like Chrome's omnibox: a rounded, subtly
                // tinted rectangle with the URL inside. Tapping it puts
                // the bar into edit mode so the user can type a URL.
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 36.dp)
                        .clickable { onEditStart() },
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
                            modifier = Modifier.size(14.dp)
                        )
                        if (isEditing) {
                            // Editable URL — Enter to submit, Esc/back to
                            // cancel. We use a single-line TextField with
                            // an "enter submits" hook.
                            BasicTextField(
                                value = editingDraft,
                                onValueChange = onEditChange,
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 13.sp
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(focusRequester),
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Go,
                                    keyboardType = KeyboardType.Uri
                                ),
                                keyboardActions = KeyboardActions(
                                    onGo = { onEditSubmit() }
                                )
                            )
                        } else {
                            Text(
                                text = shownText,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (desktopMode && !isEditing) {
                            Icon(
                                imageVector = Icons.Default.DesktopWindows,
                                contentDescription = "Desktop mode",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        if (isEditing) {
                            IconButton(
                                onClick = onEditCancel,
                                modifier = Modifier.size(20.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Cancel edit",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                // Find-in-page button. Opens a small dialog with the
                // search field + match count + prev/next buttons.
                IconButton(
                    onClick = onFind,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Find in page",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 3-dots menu — share / print / open external / copy URL /
                // desktop mode / clear data.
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
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                            onClick = { onMenuDismiss(); onShare() }
                        )
                        DropdownMenuItem(
                            text = { Text("Print") },
                            leadingIcon = { Icon(Icons.Default.Print, contentDescription = null) },
                            onClick = { onMenuDismiss(); onPrint() }
                        )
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
                            onClick = { onMenuDismiss(); onDesktopMode() }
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
        // and disappears once the page is fully loaded.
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
 * Find-in-page sheet. Looks like Chrome on Android's "Find in page" bar.
 *
 *  ┌─────────────────────────────────────────────────────┐
 *  │ [🔍]  search query                          [✕]    │
 *  │ 0/0  [▲] [▼]                                        │
 *  └─────────────────────────────────────────────────────┘
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FindInPageDialog(
    query: String,
    onQueryChange: (String) -> Unit,
    matchCount: Int,
    matchOrdinal: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = {},
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Search
                        )
                    )
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, "Close", modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (matchCount == 0) "No matches" else "${matchOrdinal + 1}/$matchCount",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onPrev, enabled = matchCount > 0, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.ArrowUpward,
                            contentDescription = "Previous match",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onNext, enabled = matchCount > 0, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.ArrowDownward,
                            contentDescription = "Next match",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    )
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
