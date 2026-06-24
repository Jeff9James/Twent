package com.ai.assistance.operit.ui.features.workspace

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

private val DirQuickAccess = listOf(
    "/storage/emulated/0/Download",
    "/storage/emulated/0/Documents",
    "/storage/emulated/0/DCIM",
    "/storage/emulated/0/Music",
    "/storage/emulated/0/Pictures",
    "/storage/emulated/0/Movies",
    "/storage/emulated/0/Android/data",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val viewModel: WorkspaceViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()
    val workspaceDir by viewModel.workspaceDir.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCommitDialog by remember { mutableStateOf(false) }
    var showManualPath by remember { mutableStateOf(false) }
    var manualPath by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.init(context)
    }

    // SAF directory picker
    val dirPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val path = getPathFromUri(context, uri)
            val dirPath = path ?: "/storage/emulated/0"
            viewModel.setWorkspaceDir(context, dirPath)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Workspace") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "Back")
                    }
                },
                actions = {
                    if (workspaceDir.isNotBlank()) {
                        IconButton(onClick = { dirPickerLauncher.launch(null) }) {
                            Icon(Icons.Outlined.FolderOpen, "Change directory", tint = Color(0xFF4FC3F7))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1A1A1A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        },
        containerColor = Color(0xFF1A1A1A)
    ) { padding ->
        if (workspaceDir.isBlank()) {
            // NO DIRECTORY SELECTED — show full-screen picker prompt
            DirectoryPickerScreen(
                onBrowse = { dirPickerLauncher.launch(null) },
                onManualPath = { path ->
                    if (path.isNotBlank()) {
                        viewModel.setWorkspaceDir(context, path.trim())
                        showManualPath = false
                        manualPath = ""
                    }
                },
                showManualPath = showManualPath,
                onToggleManual = { showManualPath = !showManualPath },
                manualPath = manualPath,
                onManualPathChange = { manualPath = it },
                modifier = Modifier.padding(padding)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // Directory bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF2D2D2D))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = Color(0xFFFFA000),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = workspaceDir,
                        color = Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Tabs
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color(0xFF2D2D2D),
                    contentColor = Color.White
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Files", color = if (selectedTab == 0) Color.White else Color.Gray) },
                        icon = { Icon(Icons.Outlined.Description, "Files", tint = if (selectedTab == 0) Color.White else Color.Gray) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            viewModel.loadGitStatus()
                        },
                        text = { Text("Git", color = if (selectedTab == 1) Color.White else Color.Gray) },
                        icon = { Icon(Icons.Outlined.Code, "Git", tint = if (selectedTab == 1) Color.White else Color.Gray) }
                    )
                }

                // Content
                when (selectedTab) {
                    0 -> FileTreeTab(uiState, viewModel)
                    1 -> GitTab(uiState, viewModel, showCommitDialog = { showCommitDialog = true })
                }
            }
        }
    }

    // Commit dialog
    if (showCommitDialog) {
        CommitDialog(
            onDismiss = { showCommitDialog = false },
            onCommit = { message ->
                viewModel.commit(message)
                showCommitDialog = false
            }
        )
    }
}

@Composable
private fun DirectoryPickerScreen(
    onBrowse: () -> Unit,
    onManualPath: (String) -> Unit,
    showManualPath: Boolean,
    onToggleManual: () -> Unit,
    manualPath: String,
    onManualPathChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(48.dp))

        Icon(
            Icons.Outlined.FolderOpen,
            contentDescription = null,
            tint = Color(0xFFFFA000),
            modifier = Modifier.size(80.dp)
        )
        Spacer(Modifier.height(24.dp))

        Text(
            text = "Select a Workspace Directory",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Choose a folder on your device to browse files and run git commands.",
            color = Color.Gray,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(32.dp))

        // Browse button — opens SAF picker
        Button(
            onClick = onBrowse,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
        ) {
            Icon(Icons.Outlined.Folder, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Browse Folders", fontSize = 16.sp)
        }

        Spacer(Modifier.height(20.dp))

        // OR divider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFF444444))
            Text(
                "  or enter path manually  ",
                color = Color(0xFF888888),
                fontSize = 13.sp
            )
            HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFF444444))
        }

        Spacer(Modifier.height(16.dp))

        // Manual path input
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = manualPath,
                onValueChange = onManualPathChange,
                placeholder = { Text("/storage/emulated/0/...", color = Color(0xFF666666)) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF4FC3F7),
                    unfocusedBorderColor = Color(0xFF555555),
                    cursorColor = Color.White,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = Color(0xFF333333),
                    unfocusedContainerColor = Color(0xFF333333)
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    if (manualPath.isNotBlank()) onManualPath(manualPath)
                })
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { if (manualPath.isNotBlank()) onManualPath(manualPath) },
                enabled = manualPath.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
            ) {
                Text("Go", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(24.dp))

        // Quick-access shortcuts
        Text("Quick access", color = Color(0xFF888888), fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))

        for (dir in DirQuickAccess) {
            TextButton(
                onClick = { onManualPath(dir) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
            ) {
                Icon(
                    Icons.Outlined.Folder,
                    null,
                    tint = Color(0xFFFFA000),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = dir,
                    color = Color(0xFFB0B0B0),
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun FileTreeTab(
    uiState: WorkspaceUiState,
    viewModel: WorkspaceViewModel
) {
    when (val state = uiState) {
        is WorkspaceUiState.Idle -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Select a workspace directory to browse files", color = Color.Gray, fontSize = 14.sp)
            }
        }
        is WorkspaceUiState.Loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color(0xFF4FC3F7))
                    Spacer(Modifier.height(12.dp))
                    Text("Loading...", color = Color.Gray, fontSize = 14.sp)
                }
            }
        }
        is WorkspaceUiState.Files -> {
            Column(Modifier.fillMaxSize()) {
                // Current directory header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF252525))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { viewModel.navigateBack() }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.ArrowUpward, "Go up", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(state.currentDir, color = Color(0xFFB0B0B0), fontSize = 12.sp, maxLines = 1)
                }

                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.entries) { entry ->
                        FileEntryRow(entry, viewModel)
                    }
                }
            }
        }
        is WorkspaceUiState.Error -> {
            ErrorState(state.message)
        }
        else -> {
            ErrorState("Please select a workspace directory first")
        }
    }
}

@Composable
private fun FileEntryRow(
    entry: FileEntry,
    viewModel: WorkspaceViewModel
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (entry.isDirectory) {
                    viewModel.navigateToDir(entry.path)
                }
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.InsertDriveFile,
            contentDescription = null,
            tint = if (entry.isDirectory) Color(0xFFFFA000) else Color(0xFF90CAF9),
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = entry.name,
            color = Color.White,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun GitTab(
    uiState: WorkspaceUiState,
    viewModel: WorkspaceViewModel,
    showCommitDialog: () -> Unit
) {
    when (val state = uiState) {
        is WorkspaceUiState.GitInstalling -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color(0xFF4FC3F7))
                    Spacer(Modifier.height(12.dp))
                    Text("Installing Git...", color = Color.Gray, fontSize = 14.sp)
                }
            }
        }
        is WorkspaceUiState.GitNotInitialized -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.FolderOff, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Not a Git repository", color = Color.Gray, fontSize = 14.sp)
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.initGitRepo() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF006400))
                    ) {
                        Icon(Icons.Default.Add, "Init", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Init Git Repository", color = Color.White)
                    }
                }
            }
        }
        is WorkspaceUiState.GitStatus -> {
            Column(Modifier.fillMaxSize()) {
                // Branch bar + actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF252525))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.AccountTree, null, tint = Color(0xFF4FC3F7), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(state.branch, color = Color(0xFF4FC3F7), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { viewModel.stageAll() }) {
                        Text("Stage All", color = Color(0xFF81C784), fontSize = 12.sp)
                    }
                    TextButton(onClick = showCommitDialog) {
                        Text("Commit", color = Color(0xFFFFA726), fontSize = 12.sp)
                    }
                }

                if (state.entries.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.CheckCircle, null, tint = Color(0xFF4CAF50), modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(8.dp))
                            Text("Working tree clean, no changes", color = Color.Gray, fontSize = 14.sp)
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(state.entries) { entry ->
                            GitStatusRow(entry, viewModel)
                        }
                    }
                }
            }
        }
        is WorkspaceUiState.Diff -> {
            DiffViewer(state, viewModel)
        }
        is WorkspaceUiState.Error -> {
            ErrorState(state.message)
        }
        is WorkspaceUiState.Idle, is WorkspaceUiState.Loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF4FC3F7))
            }
        }
        is WorkspaceUiState.Files -> {
            // Fallback: shouldn't reach here in Git tab
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Loading Git status...", color = Color.Gray, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun GitStatusRow(
    entry: GitStatusEntry,
    viewModel: WorkspaceViewModel
) {
    val statusColor = when (entry.status) {
        'M' -> Color(0xFFFFA726)   // modified - orange
        'A' -> Color(0xFF66BB6A)   // added - green
        'D' -> Color(0xFFEF5350)   // deleted - red
        'R' -> Color(0xFF42A5F5)   // renamed - blue
        'C' -> Color(0xFF42A5F5)   // copied - blue
        'U' -> Color(0xFFAB47BC)   // unmerged - purple
        '?' -> Color(0xFFBDBDBD)   // untracked - gray
        else -> Color.Gray
    }

    val statusLabel = when (entry.status) {
        'M' -> "M"
        'A' -> "A"
        'D' -> "D"
        'R' -> "R"
        'C' -> "C"
        'U' -> "U"
        '?' -> "?"
        else -> " "
    }

    val isStaged = entry.stagedStatus != null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Status badge
        Box(
            modifier = Modifier
                .background(statusColor.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(statusLabel, color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))

        // File path
        Text(
            text = entry.filePath,
            color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )

        // Stage/Unstage button
        if (isStaged) {
            TextButton(onClick = { viewModel.unstageFile(entry.filePath) }) {
                Text("Unstage", color = Color(0xFF90A4AE), fontSize = 11.sp)
            }
        } else if (entry.status != '?') {
            TextButton(onClick = { viewModel.stageFile(entry.filePath) }) {
                Text("Stage", color = Color(0xFF81C784), fontSize = 11.sp)
            }
        }

        // Diff button
        if (entry.status != '?') {
            IconButton(onClick = { viewModel.loadDiff(entry.filePath) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Outlined.FindInPage, "Diff", tint = Color(0xFF90CAF9), modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun DiffViewer(
    state: WorkspaceUiState.Diff,
    viewModel: WorkspaceViewModel
) {
    Column(Modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF252525))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.loadGitStatus() }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.ArrowBack, "Back", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(state.filePath, color = Color(0xFFB0B0B0), fontSize = 13.sp, maxLines = 1)
        }

        // Diff content
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            val lines = state.content.lines()
            items(lines.size) { index ->
                val line = lines.getOrNull(index) ?: ""
                val lineColor = when {
                    line.startsWith("+") && !line.startsWith("+++") -> Color(0xFF81C784)
                    line.startsWith("-") && !line.startsWith("---") -> Color(0xFFEF5350)
                    line.startsWith("@@") -> Color(0xFF4FC3F7)
                    line.startsWith("diff") || line.startsWith("index") || line.startsWith("---") || line.startsWith("+++") -> Color(0xFFB0B0B0)
                    else -> Color(0xFFE0E0E0)
                }

                Text(
                    text = line,
                    color = lineColor,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 1.dp, horizontal = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ErrorState(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.ErrorOutline, null, tint = Color(0xFFEF5350), modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text(message, color = Color(0xFFEF5350), fontSize = 14.sp)
        }
    }
}

@Composable
private fun CommitDialog(
    onDismiss: () -> Unit,
    onCommit: (String) -> Unit
) {
    var message by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF2D2D2D),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Commit Changes", color = Color.White) },
        text = {
            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                placeholder = { Text("Commit message", color = Color.Gray) },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF4FC3F7),
                    unfocusedBorderColor = Color(0xFF555555),
                    cursorColor = Color.White,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (message.isNotBlank()) onCommit(message)
                }),
                maxLines = 3
            )
        },
        confirmButton = {
            Button(
                onClick = { if (message.isNotBlank()) onCommit(message) },
                enabled = message.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF006400))
            ) {
                Text("Commit", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.Gray)
            }
        }
    )
}

/**
 * Best-effort conversion of a SAF tree URI to a shell-accessible path.
 */
private fun getPathFromUri(context: Context, uri: Uri): String? {
    // Try the DocumentsContract tree path approach
    val docId = try {
        DocumentsContract.getTreeDocumentId(uri)
    } catch (e: Exception) {
        null
    }

    if (docId != null && docId.contains(":")) {
        val parts = docId.split(":")
        val storageId = parts[0]    // e.g. "primary"
        val relativePath = parts.getOrNull(1) ?: ""
        if (storageId == "primary") {
            return "/storage/emulated/0/$relativePath"
        }
        // Secondary storage (SD card)
        return "/storage/$storageId/$relativePath"
    }

    // Fallback: try content URI path
    val path = uri.path ?: return null
    // content://com.android.externalstorage.documents/tree/primary%3ADocuments
    val match = Regex("tree/([^/]+)/?.*").find(path)
    if (match != null) {
        val encoded = match.groupValues[1]
        val decoded = Uri.decode(encoded)
        if (decoded.contains(":")) {
            val parts = decoded.split(":")
            if (parts[0] == "primary") {
                return "/storage/emulated/0/${parts.getOrNull(1) ?: ""}"
            }
            return "/storage/${parts[0]}/${parts.getOrNull(1) ?: ""}"
        }
        return "/storage/emulated/0/$decoded"
    }

    return null
}
