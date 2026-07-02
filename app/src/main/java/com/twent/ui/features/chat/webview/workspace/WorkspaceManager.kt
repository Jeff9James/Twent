package com.twent.ui.features.chat.webview.workspace

import android.annotation.SuppressLint
import com.twent.util.AppLogger
import android.view.MotionEvent
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import kotlin.math.roundToInt
import androidx.compose.ui.zIndex
import com.twent.R
import com.twent.core.tools.AIToolHandler
import com.twent.data.model.AITool
import com.twent.data.model.ChatHistory
import com.twent.data.model.ToolParameter
import com.twent.ui.common.rememberLocal
import com.twent.ui.features.chat.viewmodel.ChatViewModel
import com.twent.ui.features.chat.webview.WebViewHandler
import com.twent.ui.features.chat.webview.workspace.editor.CodeEditor
import com.twent.ui.features.chat.webview.workspace.editor.CodeFormatter
import com.twent.ui.features.chat.webview.workspace.editor.LanguageDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.serialization.Serializable

@Serializable
data class FabPosition(val x: Float = 0f, val y: Float = 0f)

val OpenFileInfo.isHtml: Boolean
    get() = name.endsWith(".html", ignoreCase = true) || name.endsWith(".htm", ignoreCase = true)

val OpenFileInfo.isImage: Boolean
    get() {
        val extension = name.substringAfterLast('.', "").lowercase()
        return extension in listOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "svg")
    }

@SuppressLint("ClickableViewAccessibility")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkspaceManager(
        actualViewModel: ChatViewModel,
        currentChat: ChatHistory,
        workspacePath: String,
        workspaceEnv: String? = null,
        isVisible: Boolean,
        onExportClick: (workDir: File) -> Unit
) {
    val context = LocalContext.current
    val webViewRefreshCounter by actualViewModel.webViewRefreshCounter.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    val toolHandler = remember { AIToolHandler.getInstance(context) }
    
    val isSafEnv = remember(workspaceEnv) { workspaceEnv?.startsWith("repo:", ignoreCase = true) == true }

    var workspaceConfig by remember(workspacePath, workspaceEnv) {
        mutableStateOf(if (isSafEnv) WorkspaceConfig() else WorkspaceConfigReader.readConfig(workspacePath))
    }

    LaunchedEffect(isVisible, workspacePath, workspaceEnv) {
        if (isVisible && !isSafEnv) {
            workspaceConfig = WorkspaceConfigReader.readConfig(workspacePath)
        }
    }

    fun withWorkspaceEnvParams(base: List<ToolParameter>): List<ToolParameter> {
        if (workspaceEnv.isNullOrBlank()) return base
        return base + ToolParameter("environment", workspaceEnv)
    }

    val webViewHandler =
            remember(context) {
                WebViewHandler(context).apply {
                    onFileChooserRequest = { intent, callback ->
                        actualViewModel.startFileChooserForResult(intent) { resultCode, data ->
                            callback(resultCode, data)
                        }
                    }
                }
            }

    val webView =
            remember(context) {
                WebView(context).apply {
                    setOnTouchListener { v, event ->
                        when (event.action) {
                            MotionEvent.ACTION_DOWN ->
                                    v.parent.requestDisallowInterceptTouchEvent(true)
                            MotionEvent.ACTION_UP ->
                                    v.parent.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }
                    webViewHandler.configureWebView(this, WebViewHandler.WebViewMode.WORKSPACE, "workspace_preview_webview")
                    loadUrl(workspaceConfig.preview.url.ifEmpty { "http://localhost:8093" })
                }
            }

    var canWebViewGoBack by remember { mutableStateOf(false) }

    LaunchedEffect(webViewHandler) {
        webViewHandler.onCanGoBackChanged = { canGoBack ->
            canWebViewGoBack = canGoBack
        }
    }

    var showFileManager by remember { mutableStateOf(false) }
    val workspaceStateKey = remember(workspacePath, workspaceEnv) { "${workspacePath}__${workspaceEnv ?: ""}" }
    var openFiles by rememberLocal<List<OpenFileInfo>>(key = "open_files_$workspaceStateKey", emptyList())
    var currentFileIndex by rememberLocal(key = "current_file_index_$workspaceStateKey", -1)
    var filePreviewStates by remember { mutableStateOf(mapOf<String, Boolean>()) }
    var unsavedFiles by rememberLocal<Set<String>>(key = "unsaved_files_$workspaceStateKey", emptySet())
    
    var isFabMenuExpanded by remember { mutableStateOf(false) }
    
    var showUnbindConfirmDialog by remember { mutableStateOf(false) }
    
    var fileToCloseIndex by remember { mutableStateOf(-1) }
    
    var activeEditor by remember { mutableStateOf<com.twent.ui.features.chat.webview.workspace.editor.NativeCodeEditor?>(null) }

    LaunchedEffect(webViewRefreshCounter) {
        if (webViewRefreshCounter > 0) {
            AppLogger.d("WorkspaceManager", "WebView refresh triggered, counter: $webViewRefreshCounter")
            kotlinx.coroutines.delay(100) // shortcorrectwebViewjust
            webView.reload()
        }
    }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            if (isSafEnv) {
                return@LaunchedEffect
            }
            val updatedFiles = openFiles.map { fileInfo ->
                val currentFile = File(fileInfo.path)
                if (currentFile.exists() && currentFile.lastModified() > fileInfo.lastModified) {
                    val tool = AITool(
                        "read_file_full",
                        withWorkspaceEnvParams(listOf(ToolParameter("path", fileInfo.path)))
                    )
                    val result = toolHandler.executeTool(tool)
                    if (result.success && result.result is com.twent.core.tools.FileContentData) {
                        val newContent = (result.result as com.twent.core.tools.FileContentData).content
                        
                        if (openFiles.getOrNull(currentFileIndex)?.path == fileInfo.path) {
                             activeEditor?.replaceAllText(newContent)
                        }
                        
                        fileInfo.copy(
                            content = newContent,
                            lastModified = currentFile.lastModified()
                        )
                    } else {
                        fileInfo // failed，oldinformation
                    }
                } else {
                    fileInfo // filenotmore
                }
            }
            openFiles = updatedFiles
        }
    }
    
    // savefilefunction
    fun saveFile(fileInfo: OpenFileInfo) {
        coroutineScope.launch {
            val tool =
                AITool(
                    "write_file",
                    withWorkspaceEnvParams(
                        listOf(
                            ToolParameter("path", fileInfo.path),
                            ToolParameter("content", fileInfo.content)
                        )
                    )
                )
            
            toolHandler.executeTool(tool)
            
            if (fileInfo.isHtml && filePreviewStates[fileInfo.path] == true) {
                actualViewModel.refreshWebView()
            }
        }
    }

    fun confirmCloseFile(index: Int) {
        if (index >= 0 && index < openFiles.size) {
            val fileToClose = openFiles[index]
            val updatedFiles = openFiles.toMutableList()
            updatedFiles.removeAt(index)
            openFiles = updatedFiles

            unsavedFiles = unsavedFiles - fileToClose.path
            
            currentFileIndex = when {
                updatedFiles.isEmpty() -> -1
                index >= updatedFiles.size -> updatedFiles.size - 1
                else -> index
            }
        }
        fileToCloseIndex = -1 // offfile
    }

    fun closeFile(index: Int) {
        if (index >= 0 && index < openFiles.size) {
            val fileToClose = openFiles[index]
            if (unsavedFiles.contains(fileToClose.path)) {
                fileToCloseIndex = index
            } else {
                confirmCloseFile(index)
            }
        }
    }

    fun togglePreview(path: String) {
        filePreviewStates =
                filePreviewStates.toMutableMap().apply { this[path] = !(this[path] ?: false) }
    }

    // openfile
    fun openFile(fileInfo: OpenFileInfo) {
        val existingIndex = openFiles.indexOfFirst { it.path == fileInfo.path }

        if (existingIndex != -1) {
            currentFileIndex = existingIndex
        } else {
            openFiles = openFiles + fileInfo
            currentFileIndex = openFiles.size - 1

            filePreviewStates =
                    filePreviewStates.toMutableMap().apply {
                        this[fileInfo.path] = fileInfo.isHtml
                    }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val isBrowserPreviewVisible = isVisible && currentFileIndex == -1 && workspaceConfig.preview.type == "browser"

        BackHandler(enabled = isBrowserPreviewVisible && canWebViewGoBack) {
            if (canWebViewGoBack) {
                try {
                    webView.goBack()
                } catch (e: Exception) {
                    AppLogger.e("WorkspaceManager", "Failed to navigate WebView back", e)
                }
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
                    shadowElevation = 2.dp,
                    modifier = Modifier.zIndex(1f) // willtagatlevel，byWebView
            ) {
                Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                        VSCodeTab(
                                title = stringResource(R.string.workspace_preview),
                                icon = Icons.Default.Visibility,
                                isActive = currentFileIndex == -1,
                                isUnsaved = false,
                                onClose = null,
                                onClick = { currentFileIndex = -1 }
                        )

                        openFiles.forEachIndexed { index, fileInfo ->
                            VSCodeTab(
                                    title = fileInfo.name,
                                    icon = getFileIcon(fileInfo.name), // using getFileIcon
                                    isActive = currentFileIndex == index,
                                    isUnsaved = unsavedFiles.contains(fileInfo.path),
                                    onClose = { closeFile(index) },
                                    onClick = { currentFileIndex = index }
                            )
                        }
                    }

                    val currentFile = openFiles.getOrNull(currentFileIndex)

                    if (currentFile != null && unsavedFiles.contains(currentFile.path)) {
                        IconButton(
                            onClick = {
                                saveFile(currentFile)
                                unsavedFiles = unsavedFiles - currentFile.path
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                Icons.Default.Save,
                                contentDescription = "Save File"
                            )
                        }
                    }

                    if (currentFile != null && currentFile.isHtml) {
                        val isPreview = filePreviewStates[currentFile.path] ?: false
                        IconButton(
                                onClick = { togglePreview(currentFile.path) },
                                modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                    if (isPreview) Icons.Default.Edit else Icons.Default.Visibility,
                                    contentDescription = "Toggle Preview"
                            )
                        }
                    }
                }
            }

            Box(
                    modifier =
                            Modifier.weight(1f)
                                    .background(MaterialTheme.colorScheme.surface) // add
            ) {
                when {
                    currentFileIndex == -1 && workspaceConfig.preview.type == "browser" -> {
                        AndroidView(
                                factory = { webView }, // using remember instance
                                update = { webView ->
                                    webViewHandler.currentWebView = webView
                                },
                                modifier = Modifier.fillMaxSize()
                        )
                    }
                    currentFileIndex == -1 && workspaceConfig.preview.type != "browser" -> {
                        CommandButtonsView(
                            config = workspaceConfig,
                            workspacePath = workspacePath,
                            onCommandExecute = { command ->
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                    actualViewModel.executeCommandInWorkspace(command, workspacePath)
                                } else {
                                    AppLogger.w("WorkspaceManager", "Terminal features require Android 8.0+")
                                }
                            }
                        )
                    }
                    currentFileIndex in openFiles.indices -> {
                        val fileInfo = openFiles[currentFileIndex]
                        val isPreviewMode = filePreviewStates[fileInfo.path] ?: false

                        when {
                            fileInfo.isImage -> {
                                // Decode bitmap in background thread
                                var bitmap by remember(fileInfo.path) { mutableStateOf<android.graphics.Bitmap?>(null) }
                                var isLoading by remember(fileInfo.path) { mutableStateOf(true) }
                                
                                LaunchedEffect(fileInfo.path) {
                                    bitmap = withContext(Dispatchers.IO) {
                                        try {
                                            android.graphics.BitmapFactory.decodeFile(fileInfo.path)
                                        } catch (e: Exception) {
                                            AppLogger.e("WorkspaceManager", "Failed to decode bitmap: ${fileInfo.path}", e)
                                            null
                                        }
                                    }
                                    isLoading = false
                                }
                                
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(color = Color.White)
                                    } else {
                                        bitmap?.let { decodedBitmap ->
                                            AndroidView(
                                                factory = { context ->
                                                    android.widget.ImageView(context).apply {
                                                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                                                        setImageBitmap(decodedBitmap)
                                                    }
                                                },
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } ?: run {
                                            Text(
                                                text = "Failed to load image",
                                                color = Color.White,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                    }
                                    
                                    Surface(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(16.dp),
                                        color = Color.Black.copy(alpha = 0.7f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = fileInfo.name,
                                            modifier = Modifier.padding(8.dp),
                                            color = Color.White,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                            fileInfo.isHtml && isPreviewMode -> {
                                AndroidView(
                                        factory = { context ->
                                            WebView(context).apply {
                                                setOnTouchListener { v, event ->
                                                    when (event.action) {
                                                        MotionEvent.ACTION_DOWN ->
                                                            v.parent.requestDisallowInterceptTouchEvent(true)
                                                        MotionEvent.ACTION_UP ->
                                                            v.parent.requestDisallowInterceptTouchEvent(false)
                                                    }
                                                    false
                                                }
                                                webViewHandler.configureWebView(this, WebViewHandler.WebViewMode.WORKSPACE, "workspace_file_preview_${fileInfo.path}")
                                            }
                                         },
                                        update = { webView ->
                                            val baseUrl = "file://${File(fileInfo.path).parent}/"
                                            webView.loadDataWithBaseURL(
                                                    baseUrl,
                                                    fileInfo.content, // usinglatestfilecontent
                                                    "text/html",
                                                    "UTF-8",
                                                    null
                                            )
                                        },
                                        modifier = Modifier.fillMaxSize()
                                )
                            }
                            else -> {
                                key(fileInfo.path) {
                                    val fileLanguage = LanguageDetector.detectLanguage(fileInfo.name)
                                    CodeEditor(
                                            code = fileInfo.content,
                                            language = fileLanguage,
                                            onCodeChange = { newContent ->
                                                val updatedFiles = openFiles.toMutableList()
                                                if (currentFileIndex in updatedFiles.indices) {
                                                    val updatedFile = openFiles[currentFileIndex].copy(content = newContent)
                                                    updatedFiles[currentFileIndex] = updatedFile
                                                    openFiles = updatedFiles

                                                    unsavedFiles = unsavedFiles + updatedFile.path
                                                }
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                            editorRef = { editor -> activeEditor = editor } // editorreference
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showFileManager) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .clickable { showFileManager = false }
            )
            
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.6f)
                    .align(Alignment.BottomCenter),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(context.getString(R.string.file_browser), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { showFileManager = false }) {
                            Icon(Icons.Default.Close, contentDescription = context.getString(R.string.close))
                        }
                    }

                    HorizontalDivider()

                    FileBrowser(
                        initialPath = workspacePath,
                        environment = workspaceEnv,
                        onCancel = { showFileManager = false },
                        isManageMode = true,
                        onFileOpen = { fileInfo ->
                            openFile(fileInfo)
                            showFileManager = false
                        }
                    )
                }
            }
        }
        
        ExOperitbleFabMenu(
            isExpanded = isFabMenuExpanded,
            onToggle = { isFabMenuExpanded = !isFabMenuExpanded },
            exportEnabled = workspaceConfig.export.enabled && !isSafEnv,
            onExportClick = {
                if (!isSafEnv) {
                    onExportClick(File(workspacePath))
                }
            },
            onFileManagerClick = { showFileManager = true },
            onUndoClick = { activeEditor?.undo() },
            onRedoClick = { activeEditor?.redo() },
            onFormatClick = {
                // formatcurrentfile
                val currentFile = openFiles.getOrNull(currentFileIndex)
                if (currentFile != null) {
                    val language = LanguageDetector.detectLanguage(currentFile.name)
                    val formattedCode = CodeFormatter.format(currentFile.content, language)
                    
                    // updatefilecontent
                    val updatedFiles = openFiles.toMutableList()
                    updatedFiles[currentFileIndex] = currentFile.copy(content = formattedCode)
                    openFiles = updatedFiles
                    
                    activeEditor?.replaceAllText(formattedCode)
                    
                    unsavedFiles = unsavedFiles + currentFile.path
                }
                isFabMenuExpanded = false
            },
            onUnbindClick = { 
                showUnbindConfirmDialog = true
                isFabMenuExpanded = false
            },
            canFormat = openFiles.getOrNull(currentFileIndex)?.let { file ->
                val language = LanguageDetector.detectLanguage(file.name).lowercase()
                language in listOf("javascript", "js", "css", "html", "htm")
            } ?: false
        )
        
        if (showUnbindConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showUnbindConfirmDialog = false },
                title = { Text(context.getString(R.string.unbind_workspace_title)) },
                text = { Text(context.getString(R.string.unbind_workspace_confirm)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            actualViewModel.unbindChatFromWorkspace(currentChat.id)
                            showUnbindConfirmDialog = false
                        }
                    ) {
                        Text(context.getString(R.string.confirm_action))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showUnbindConfirmDialog = false }) {
                        Text(context.getString(R.string.cancel))
                    }
                }
            )
        }
        
        if (fileToCloseIndex != -1) {
            val file = openFiles.getOrNull(fileToCloseIndex)
            if (file != null) {
                AlertDialog(
                    onDismissRequest = { fileToCloseIndex = -1 },
                    title = { Text(context.getString(R.string.save_changes_question)) },
                    text = { Text(context.getString(R.string.file_modified_save_prompt, file.name)) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                saveFile(file)
                                unsavedFiles = unsavedFiles - file.path
                                confirmCloseFile(fileToCloseIndex)
                            }
                        ) {
                            Text(context.getString(R.string.save))
                        }
                    },
                    dismissButton = {
                        Row {
                            TextButton(onClick = { fileToCloseIndex = -1 }) {
                                Text(context.getString(R.string.cancel))
                            }
                            TextButton(
                                onClick = {
                                    confirmCloseFile(fileToCloseIndex)
                                }
                            ) {
                                Text(context.getString(R.string.dont_save))
                            }
                        }
                    }
                )
            }
        }
    }
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun ExOperitbleFabMenu(
    isExpanded: Boolean,
    onToggle: () -> Unit,
    exportEnabled: Boolean = true,
    onExportClick: () -> Unit,
    onFileManagerClick: () -> Unit,
    onUndoClick: () -> Unit,
    onRedoClick: () -> Unit,
    onFormatClick: () -> Unit,
    onUnbindClick: () -> Unit,
    canFormat: Boolean = false
) {
    val context = LocalContext.current
    
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val density = LocalDensity.current
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val maxHeightPx = with(density) { maxHeight.toPx() }
        
        var fabPosition by rememberLocal<FabPosition?>("fab_menu_offset", null)
        
        val actualX = fabPosition?.x ?: 0f
        val actualY = fabPosition?.y ?: 0f
        
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset { IntOffset(actualX.roundToInt(), actualY.roundToInt()) }
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val currentPos = fabPosition ?: FabPosition(0f, 0f)
                            val paddingPx = with(density) { 16.dp.toPx() }
                            fabPosition = FabPosition(
                                x = (currentPos.x + dragAmount.x).coerceIn(
                                    -(maxWidthPx - paddingPx * 2 - 100f),
                                    0f
                                ),
                                y = (currentPos.y + dragAmount.y).coerceIn(
                                    -(maxHeightPx - paddingPx * 2 - 100f),
                                    0f
                                )
                            )
                        }
                    },
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Bottom
            ) {
        if (isExpanded) {
            FabMenuItem(icon = Icons.Default.Undo, text = context.getString(R.string.undo), onClick = onUndoClick)
            Spacer(modifier = Modifier.height(12.dp))
            FabMenuItem(icon = Icons.Default.Redo, text = context.getString(R.string.redo), onClick = onRedoClick)
            Spacer(modifier = Modifier.height(12.dp))
            if (canFormat) {
                FabMenuItem(icon = Icons.Default.AutoFixHigh, text = context.getString(R.string.format_code), onClick = onFormatClick)
                Spacer(modifier = Modifier.height(12.dp))
            }
            FabMenuItem(icon = Icons.Default.Folder, text = context.getString(R.string.files), onClick = onFileManagerClick)
            Spacer(modifier = Modifier.height(12.dp))
            if (exportEnabled) {
                FabMenuItem(icon = Icons.Default.Upload, text = context.getString(R.string.export), onClick = onExportClick)
                Spacer(modifier = Modifier.height(12.dp))
            }
            FabMenuItem(icon = Icons.Default.LinkOff, text = context.getString(R.string.unbind), onClick = onUnbindClick)
            Spacer(modifier = Modifier.height(16.dp))
        }

        FloatingActionButton(
            onClick = onToggle,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(
                imageVector = if (isExpanded) Icons.Default.Close else Icons.Default.MoreVert,
                contentDescription = if (isExpanded) stringResource(R.string.workspace_close_menu) else stringResource(R.string.workspace_open_menu)
            )
        }
            }
        }
    }
}

@Composable
fun FabMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 2.dp,
            modifier = Modifier.clickable(onClick = onClick)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        FloatingActionButton(
            onClick = onClick,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 0.dp)
        ) {
            Icon(imageVector = icon, contentDescription = text)
        }
    }
}

@Composable
fun VSCodeTab(
        title: String,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        isActive: Boolean,
        isUnsaved: Boolean,
        onClose: (() -> Unit)? = null,
        onClick: () -> Unit
) {
    val backgroundColor =
            if (isActive) MaterialTheme.colorScheme.surface else Color.Transparent // taglight

    val contentColor =
            if (isActive) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant

    val bottomBorderColor = if (isActive) contentColor else Color.Transparent

    Box(
            modifier =
                    Modifier.height(40.dp) // high
                            .background(
                                    backgroundColor,
                                    shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                            )
                            .clickable(onClick = onClick)
    ) {
        Column(
                modifier = Modifier.fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = contentColor
                )

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                        text = title,
                        color = contentColor,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                )

                if (onClose != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(22.dp).padding(2.dp)
                    ) {
                        if (isUnsaved) {
                            Icon(
                                Icons.Filled.FiberManualRecord,
                                contentDescription = stringResource(R.string.workspace_unsaved),
                                modifier = Modifier.size(8.dp),
                                tint = contentColor.copy(alpha = 0.9f)
                            )
                        } else {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.workspace_close),
                                modifier = Modifier.size(14.dp),
                                tint = contentColor.copy(alpha = 0.7f)
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.width(4.dp)) // pair
                }
            }
            Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(bottomBorderColor))
        }
    }
}

/**
 */
@Composable
fun CommandButtonsView(
    config: WorkspaceConfig,
    workspacePath: String,
    onCommandExecute: (CommandConfig) -> Unit
) {
    val context = LocalContext.current
    var showBrowserPreview by remember { mutableStateOf(false) }
    var refreshCounter by remember { mutableStateOf(0) }
    
    if (showBrowserPreview && config.preview.url.isNotEmpty()) {
        val tempWebView = remember {
            WebView(context).apply {
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN ->
                            v.parent.requestDisallowInterceptTouchEvent(true)
                        MotionEvent.ACTION_UP,
                        MotionEvent.ACTION_CANCEL ->
                            v.parent.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }
                val handler = WebViewHandler(context)
                handler.configureWebView(this, WebViewHandler.WebViewMode.WORKSPACE, "workspace_preview_${workspacePath.hashCode()}")
            }
        }
        
        LaunchedEffect(refreshCounter) {
            tempWebView.loadUrl(config.preview.url)
        }
        
        // cleanup WebView
        DisposableEffect(Unit) {
            onDispose {
                tempWebView.stopLoading()
                tempWebView.clearHistory()
                tempWebView.removeAllViews()
                tempWebView.destroy()
            }
        }
        
        val nestedScrollInterop = rememberNestedScrollInteropConnection()
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { tempWebView },
                update = { webView ->
                    webView.requestFocus()
                },
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(nestedScrollInterop)
            )
            
            FloatingActionButton(
                onClick = { showBrowserPreview = false },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.workspace_close_preview))
            }
        }
        return
    }
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Terminal,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        
        Text(
            text = config.title ?: "${config.projectType.uppercase()} ${stringResource(R.string.workspace_project_suffix)}",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        
        if (config.description != null) {
            Text(
                text = config.description,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        } else {
            Text(
                text = stringResource(R.string.workspace_click_buttons_below),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        if (config.preview.showPreviewButton && config.preview.url.isNotEmpty()) {
            Button(
                onClick = { 
                    showBrowserPreview = true
                    refreshCounter++
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = config.preview.previewButtonLabel,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))
        }
        
        if (config.commands.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Text(
                    text = stringResource(R.string.workspace_no_commands_configured),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp)
                )
            }
        } else {
            config.commands.forEach { command ->
                Button(
                    onClick = { onCommandExecute(command) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = command.label,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.workspace_path_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = workspacePath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
