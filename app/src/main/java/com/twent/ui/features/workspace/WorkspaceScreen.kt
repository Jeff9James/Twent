package com.twent.ui.features.workspace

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
            var showMoreMenu by remember { mutableStateOf(false) }
            var showBranchDialog by remember { mutableStateOf(false) }
            var showStashDialog by remember { mutableStateOf(false) }
            var branchDialogMode by remember { mutableStateOf("create") } // "create", "switch", "merge"

            Column(Modifier.fillMaxSize()) {
                // ── ACTION BAR: branch + pull/push/fetch/more ──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF252525))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.AccountTree, null, tint = Color(0xFF4FC3F7), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(state.branch, color = Color(0xFF4FC3F7), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { viewModel.forceRefreshGitStatus() }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Outlined.Refresh, "Refresh", tint = Color(0xFF90A4AE), modifier = Modifier.size(14.dp))
                    }
                    Spacer(Modifier.weight(1f))

                    // Pull
                    IconButton(onClick = { viewModel.pull() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.GetApp, "Pull", tint = Color(0xFF81C784), modifier = Modifier.size(16.dp))
                    }
                    // Push
                    IconButton(onClick = { viewModel.push() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Publish, "Push", tint = Color(0xFF81C784), modifier = Modifier.size(16.dp))
                    }
                    // Fetch
                    IconButton(onClick = { viewModel.fetch() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Sync, "Fetch", tint = Color(0xFF90CAF9), modifier = Modifier.size(16.dp))
                    }
                    // More menu
                    Box {
                        IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.MoreVert, "More", tint = Color(0xFFBDBDBD), modifier = Modifier.size(16.dp))
                        }
                        GitMoreMenu(
                            expanded = showMoreMenu,
                            onDismiss = { showMoreMenu = false },
                            onCreateBranch = { branchDialogMode = "create"; showBranchDialog = true; showMoreMenu = false },
                            onSwitchBranch = { branchDialogMode = "switch"; showBranchDialog = true; showMoreMenu = false },
                            onMerge = { branchDialogMode = "merge"; showBranchDialog = true; showMoreMenu = false },
                            onStash = { showStashDialog = true; showMoreMenu = false },
                            onStashPop = { viewModel.stashPop(); showMoreMenu = false },
                            onViewLog = { viewModel.gitLog(); showMoreMenu = false },
                            onListBranches = { viewModel.listBranches(); showMoreMenu = false },
                            onDiscardAll = { viewModel.discardAll(); showMoreMenu = false }
                        )
                    }
                }

                // ── INLINE COMMIT BOX ──
                var commitMsg by remember { mutableStateOf("") }
                val hasStaged = state.entries.any { it.stagedStatus != null }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1E1E1E))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    OutlinedTextField(
                        value = commitMsg,
                        onValueChange = { commitMsg = it },
                        placeholder = { Text("Commit message...", color = Color(0xFF666666), fontSize = 13.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF4FC3F7),
                            unfocusedBorderColor = Color(0xFF333333),
                            cursorColor = Color.White,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (commitMsg.isNotBlank() && hasStaged) {
                                viewModel.commit(commitMsg)
                                commitMsg = ""
                            }
                        }),
                        maxLines = 2,
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Row {
                        Button(
                            onClick = { viewModel.stageAll() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("Stage All", color = Color(0xFF81C784), fontSize = 11.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (commitMsg.isNotBlank() && hasStaged) {
                                    viewModel.commit(commitMsg)
                                    commitMsg = ""
                                }
                            },
                            enabled = commitMsg.isNotBlank() && hasStaged,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (commitMsg.isNotBlank() && hasStaged) Color(0xFF006400) else Color(0xFF252525),
                                disabledContainerColor = Color(0xFF252525)
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Icon(Icons.Default.Check, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Commit", color = if (commitMsg.isNotBlank() && hasStaged) Color.White else Color.Gray, fontSize = 11.sp)
                        }
                    }
                }

                // ── FILE SECTIONS ──
                val unstaged = state.entries.filter { it.stagedStatus == null }
                val staged = state.entries.filter { it.stagedStatus != null }

                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    // Unstaged changes
                    if (unstaged.isNotEmpty()) {
                        item {
                            SectionHeader("CHANGES", unstaged.size)
                        }
                        items(unstaged) { entry ->
                            GitStatusRow(entry, viewModel, isStaged = false)
                        }
                    }

                    // Staged changes
                    if (staged.isNotEmpty()) {
                        item {
                            SectionHeader("STAGED CHANGES", staged.size)
                        }
                        items(staged) { entry ->
                            GitStatusRow(entry, viewModel, isStaged = true)
                        }
                    }

                    // Empty state
                    if (state.entries.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Outlined.CheckCircle, null, tint = Color(0xFF4CAF50), modifier = Modifier.size(40.dp))
                                    Spacer(Modifier.height(8.dp))
                                    Text("Working tree clean", color = Color.Gray, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }

            // ── DIALOGS ──
            if (showBranchDialog) {
                BranchDialog(
                    mode = branchDialogMode,
                    currentBranch = state.branch,
                    onDismiss = { showBranchDialog = false },
                    onConfirm = { name ->
                        when (branchDialogMode) {
                            "create" -> viewModel.createBranch(name)
                            "switch" -> viewModel.switchBranch(name)
                            "merge" -> viewModel.merge(name)
                        }
                        showBranchDialog = false
                    }
                )
            }
            if (showStashDialog) {
                StashDialog(
                    onDismiss = { showStashDialog = false },
                    onConfirm = { msg ->
                        viewModel.stash(msg)
                        showStashDialog = false
                    }
                )
            }
        }
        is WorkspaceUiState.Diff -> {
            DiffViewer(state, viewModel)
        }
        is WorkspaceUiState.GitLog -> {
            GitLogViewer(state, viewModel)
        }
        is WorkspaceUiState.GitBranches -> {
            GitBranchesViewer(state, viewModel)
        }
        is WorkspaceUiState.Error -> {
            ErrorState(state.message, onRetry = { viewModel.forceRefreshGitStatus() })
        }
        is WorkspaceUiState.Idle, is WorkspaceUiState.Loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color(0xFF4FC3F7))
                    Spacer(Modifier.height(12.dp))
                    Text("Loading Git status...", color = Color.Gray, fontSize = 14.sp)
                }
            }
        }
        is WorkspaceUiState.Files -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Loading Git status...", color = Color.Gray, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF252525))
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.KeyboardArrowDown, null, tint = Color(0xFFBDBDBD), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(title, color = Color(0xFFBDBDBD), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        Spacer(Modifier.width(6.dp))
        Text("($count)", color = Color(0xFF666666), fontSize = 11.sp)
    }
}

@Composable
private fun GitMoreMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onCreateBranch: () -> Unit,
    onSwitchBranch: () -> Unit,
    onMerge: () -> Unit,
    onStash: () -> Unit,
    onStashPop: () -> Unit,
    onViewLog: () -> Unit,
    onListBranches: () -> Unit,
    onDiscardAll: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Fetch All", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.Sync, null, modifier = Modifier.size(18.dp)) },
            onClick = { onDismiss() }
        )
        DropdownMenuItem(
            text = { Text("Create Branch", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.CallSplit, null, modifier = Modifier.size(18.dp)) },
            onClick = onCreateBranch
        )
        DropdownMenuItem(
            text = { Text("Switch Branch", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.SwapHoriz, null, modifier = Modifier.size(18.dp)) },
            onClick = onSwitchBranch
        )
        DropdownMenuItem(
            text = { Text("List Branches", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.AccountTree, null, modifier = Modifier.size(18.dp)) },
            onClick = onListBranches
        )
        DropdownMenuItem(
            text = { Text("Merge Branch", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.MergeType, null, modifier = Modifier.size(18.dp)) },
            onClick = onMerge
        )
        HorizontalDivider(color = Color(0xFF333333))
        DropdownMenuItem(
            text = { Text("Stash Changes", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.Archive, null, modifier = Modifier.size(18.dp)) },
            onClick = onStash
        )
        DropdownMenuItem(
            text = { Text("Pop Stash", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.Unarchive, null, modifier = Modifier.size(18.dp)) },
            onClick = onStashPop
        )
        HorizontalDivider(color = Color(0xFF333333))
        DropdownMenuItem(
            text = { Text("View Log", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.History, null, modifier = Modifier.size(18.dp)) },
            onClick = onViewLog
        )
        HorizontalDivider(color = Color(0xFF333333))
        DropdownMenuItem(
            text = { Text("Discard All Changes", fontSize = 13.sp, color = Color(0xFFEF5350)) },
            leadingIcon = { Icon(Icons.Outlined.DeleteSweep, null, tint = Color(0xFFEF5350), modifier = Modifier.size(18.dp)) },
            onClick = onDiscardAll
        )
    }
}

@Composable
private fun GitStatusRow(
    entry: GitStatusEntry,
    viewModel: WorkspaceViewModel,
    isStaged: Boolean
) {
    val statusColor = when (entry.status) {
        'M' -> Color(0xFFFFA726)
        'A' -> Color(0xFF66BB6A)
        'D' -> Color(0xFFEF5350)
        'R' -> Color(0xFF42A5F5)
        'C' -> Color(0xFF42A5F5)
        'U' -> Color(0xFFAB47BC)
        '?' -> Color(0xFFBDBDBD)
        else -> Color.Gray
    }

    val statusLabel = when (entry.status) {
        'M' -> "M"; 'A' -> "A"; 'D' -> "D"; 'R' -> "R"
        'C' -> "C"; 'U' -> "U"; '?' -> "?"; else -> " "
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Status badge
        Box(
            modifier = Modifier
                .background(statusColor.copy(alpha = 0.2f), RoundedCornerShape(3.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(statusLabel, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))

        // File path
        Text(
            text = entry.filePath,
            color = Color(0xFFE0E0E0),
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1
        )

        // Action buttons
        if (isStaged) {
            IconButton(onClick = { viewModel.unstageFile(entry.filePath) }, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Outlined.Remove, "Unstage", tint = Color(0xFFEF5350), modifier = Modifier.size(14.dp))
            }
        } else {
            if (entry.status != '?') {
                IconButton(onClick = { viewModel.stageFile(entry.filePath) }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Outlined.Add, "Stage", tint = Color(0xFF81C784), modifier = Modifier.size(14.dp))
                }
                // Discard (only for tracked modified files, not untracked)
                if (entry.status == 'M' || entry.status == 'D') {
                    IconButton(onClick = { viewModel.discardFile(entry.filePath) }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Outlined.Restore, "Discard", tint = Color(0xFFEF5350), modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        // Diff button (for all tracked files)
        if (entry.status != '?') {
            IconButton(onClick = { viewModel.loadDiff(entry.filePath) }, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Outlined.FindInPage, "Diff", tint = Color(0xFF90CAF9), modifier = Modifier.size(14.dp))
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
private fun GitLogViewer(state: WorkspaceUiState.GitLog, viewModel: WorkspaceViewModel) {
    Column(Modifier.fillMaxSize()) {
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
            Text("Git Log (last 30)", color = Color(0xFFB0B0B0), fontSize = 13.sp)
        }
        LazyColumn(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            val lines = state.output.lines()
            items(lines.size) { index ->
                val line = lines.getOrNull(index) ?: ""
                val lineColor = when {
                    line.contains("HEAD ->") -> Color(0xFFFFA726)
                    line.contains("tag:") -> Color(0xFFAB47BC)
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
private fun GitBranchesViewer(state: WorkspaceUiState.GitBranches, viewModel: WorkspaceViewModel) {
    Column(Modifier.fillMaxSize()) {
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
            Text("Branches", color = Color(0xFFB0B0B0), fontSize = 13.sp)
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(state.branches) { branch ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (branch.isCurrent) {
                        Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF4CAF50), modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Outlined.RadioButtonUnchecked, null, tint = Color(0xFF666666), modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        branch.name,
                        color = if (branch.isCurrent) Color(0xFF4FC3F7) else Color(0xFFE0E0E0),
                        fontSize = 13.sp,
                        fontWeight = if (branch.isCurrent) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    if (!branch.isCurrent) {
                        TextButton(onClick = { viewModel.switchBranch(branch.name) }) {
                            Text("Switch", color = Color(0xFF90CAF9), fontSize = 11.sp)
                        }
                        TextButton(onClick = { viewModel.deleteBranch(branch.name) }) {
                            Text("Delete", color = Color(0xFFEF5350), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BranchDialog(
    mode: String, // "create", "switch", "merge"
    currentBranch: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val title = when (mode) {
        "create" -> "Create New Branch"
        "switch" -> "Switch Branch"
        "merge" -> "Merge Branch"
        else -> "Branch"
    }
    val label = when (mode) {
        "create" -> "Branch name"
        "switch" -> "Branch to switch to"
        "merge" -> "Branch to merge"
        else -> "Branch name"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF2D2D2D),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text(title, color = Color.White) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(label, color = Color.Gray) },
                    placeholder = { Text(if (mode == "switch") "e.g. main, develop" else "e.g. feature/my-branch", color = Color(0xFF555555)) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF4FC3F7),
                        unfocusedBorderColor = Color(0xFF555555),
                        cursorColor = Color.White,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    singleLine = true
                )
                if (mode == "switch") {
                    Spacer(Modifier.height(8.dp))
                    Text("Current: $currentBranch", color = Color(0xFF888888), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
            ) {
                Text("OK", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.Gray)
            }
        }
    )
}

@Composable
private fun StashDialog(
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    var message by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF2D2D2D),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Stash Changes", color = Color.White) },
        text = {
            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                label = { Text("Message (optional)", color = Color.Gray) },
                placeholder = { Text("Stash description", color = Color(0xFF555555)) },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF4FC3F7),
                    unfocusedBorderColor = Color(0xFF555555),
                    cursorColor = Color.White,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                maxLines = 2
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(message.ifBlank { null }) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
            ) {
                Text("Stash", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.Gray)
            }
        }
    )
}

@Composable
private fun ErrorState(message: String, onRetry: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.ErrorOutline, null, tint = Color(0xFFEF5350), modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text(message, color = Color(0xFFEF5350), fontSize = 14.sp)
            if (onRetry != null) {
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
                ) {
                    Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Retry")
                }
            }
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
