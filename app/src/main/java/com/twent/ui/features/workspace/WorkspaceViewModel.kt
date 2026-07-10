package com.twent.ui.features.workspace

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twent.terminal.TerminalManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

data class FileEntry(
    val name: String,
    val isDirectory: Boolean,
    val path: String
)

data class GitStatusEntry(
    val status: Char, // 'M', 'A', 'D', 'R', 'C', 'U', '?', ' '
    val filePath: String,
    val stagedStatus: Char? = null // null if same as status
)

data class GitBranchInfo(val name: String, val isCurrent: Boolean)

sealed class WorkspaceUiState {
    data object Idle : WorkspaceUiState()
    data object Loading : WorkspaceUiState()
    data class Files(val entries: List<FileEntry>, val currentDir: String) : WorkspaceUiState()
    data class GitStatus(
        val branch: String,
        val entries: List<GitStatusEntry>,
        val currentDir: String
    ) : WorkspaceUiState()
    data class Diff(val content: String, val filePath: String) : WorkspaceUiState()
    data class GitLog(val output: String) : WorkspaceUiState()
    data class GitBranches(val branches: List<GitBranchInfo>) : WorkspaceUiState()
    data class Error(val message: String) : WorkspaceUiState()
    data object GitNotInitialized : WorkspaceUiState()
    data object GitInstalling : WorkspaceUiState()
}

class WorkspaceViewModel : ViewModel() {
    private val _uiState = MutableStateFlow<WorkspaceUiState>(WorkspaceUiState.Idle)
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    private val _workspaceDir = MutableStateFlow("")
    val workspaceDir: StateFlow<String> = _workspaceDir.asStateFlow()

    private var terminalManager: TerminalManager? = null
    private var sessionId: String? = null
    private var sessionReady = false

    private val prefsName = "workspace_prefs"
    private val keyWorkspaceUri = "workspace_uri"
    private val keyWorkspacePath = "workspace_path"

    private val fileStack = mutableListOf<String>()
    private var isGitLoading = false
    private var currentGitJob: Job? = null

    // Higher timeout for shell commands (git ops can be slow)
    private val commandTimeoutMs = 60000L

    fun init(context: Context) {
        terminalManager = TerminalManager.getInstance(context)
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val savedPath = prefs.getString(keyWorkspacePath, "") ?: ""
        if (savedPath.isNotBlank()) {
            _workspaceDir.value = savedPath
        }

        viewModelScope.launch {
            try {
                val session = terminalManager!!.createNewSession("workspace")
                sessionId = session.id
                sessionReady = true
                Log.d("WorkspaceVM", "Created session: ${session.id}")
                if (savedPath.isNotBlank()) {
                    loadFileTree(savedPath)
                }
            } catch (e: Exception) {
                Log.e("WorkspaceVM", "Failed to create session", e)
                _uiState.value = WorkspaceUiState.Error("Terminal session failed: ${e.message}")
            }
        }
    }

    fun setWorkspaceDir(context: Context, dirPath: String) {
        _workspaceDir.value = dirPath
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().putString(keyWorkspacePath, dirPath).apply()
        fileStack.clear()
        loadFileTree(dirPath)
    }

    private fun loadFileTree(dirPath: String) {
        viewModelScope.launch {
            _uiState.value = WorkspaceUiState.Loading
            val result = executeShellCommand("ls -1a \"$dirPath\"")
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Cannot read directory: $dirPath")
                return@launch
            }

            val names = result.lines().filter { it.isNotBlank() && it != "." && it != ".." }

            // Batch all file-type checks into a SINGLE shell command
            val typeScript = names.joinToString(";") { name ->
                "test -d \"$dirPath/$name\" && echo D:$name || echo F:$name"
            }
            val typeResult = executeShellCommand(typeScript)

            val entries = mutableListOf<FileEntry>()
            if (typeResult != null) {
                for (line in typeResult.lines()) {
                    if (line.length < 2 || line[1] != ':') continue
                    val isDir = line[0] == 'D'
                    val name = line.substring(2)
                    entries.add(FileEntry(name, isDir, "$dirPath/$name"))
                }
            }
            _uiState.value = WorkspaceUiState.Files(entries.sortedWith(compareByDescending<FileEntry> { it.isDirectory }.thenBy { it.name }), dirPath)
        }
    }

    fun navigateToDir(dirPath: String) {
        fileStack.add(_workspaceDir.value)
        loadFileTree(dirPath)
    }

    fun navigateBack() {
        if (fileStack.isNotEmpty()) {
            val prev = fileStack.removeLast()
            loadFileTree(prev)
        }
    }

    // ---------- GIT ----------

    /**
     * Run a git operation, serializing with any in-flight git work.
     * Cancels stale refreshes so only the latest result is shown.
     */
    private fun runGitOp(block: suspend () -> Unit) {
        currentGitJob?.cancel()
        currentGitJob = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                // Silently ignored — a newer git op superseded this one
            } catch (e: Exception) {
                Log.e("WorkspaceVM", "Git operation failed", e)
                _uiState.value = WorkspaceUiState.Error("Git operation failed: ${e.message}")
            }
        }
    }

    fun loadGitStatus() {
        if (isGitLoading) return
        val dir = _workspaceDir.value
        if (dir.isBlank()) return
        isGitLoading = true
        runGitOp {
            try {
                refreshGitStatus(dir)
            } finally {
                isGitLoading = false
            }
        }
    }

    fun forceRefreshGitStatus() {
        isGitLoading = false
        loadGitStatus()
    }

    /** Shared git-status refresh logic — cancellable, awaitable. */
    private suspend fun refreshGitStatus(dir: String) {
        _uiState.value = WorkspaceUiState.Loading

        // Check if git CLI is available
        val gitCheck = executeShellCommand("command -v git")
        currentCoroutineContext().ensureActive()
        if (gitCheck.isNullOrBlank()) {
            _uiState.value = WorkspaceUiState.GitInstalling
            Log.d("WorkspaceVM", "Git not found, installing...")
            val installResult = executeShellCommand("apt update -y && apt install -y git", timeoutMs = 120000L)
            currentCoroutineContext().ensureActive()
            if (installResult == null) {
                _uiState.value = WorkspaceUiState.Error("Git install timed out. Install git via Setup first")
                return
            }
            val recheck = executeShellCommand("command -v git")
            currentCoroutineContext().ensureActive()
            if (recheck.isNullOrBlank()) {
                _uiState.value = WorkspaceUiState.Error("Git install failed. Install git via Setup first")
                return
            }
            Log.d("WorkspaceVM", "Git installed: $recheck")
        }

        // Check if .git exists
        val gitDirCheck = executeShellCommand("test -d \"$dir/.git\" && echo YES || echo NO")
        currentCoroutineContext().ensureActive()
        val isGitRepo = gitDirCheck?.trim() == "YES"

        if (!isGitRepo) {
            _uiState.value = WorkspaceUiState.GitNotInitialized
            return
        }

        // Fetch branch + status in one combined command
        val combined = executeShellCommand(
            "cd \"$dir\" && git branch --show-current 2>/dev/null && echo '==BRANCH_END==' && git status --porcelain",
            timeoutMs = 120000L
        ) ?: ""
        currentCoroutineContext().ensureActive()
        val parts = combined.split("==BRANCH_END==\n")
        val branch = parts.getOrNull(0)?.trim()?.ifBlank { "unknown" } ?: "unknown"
        val statusRaw = parts.getOrNull(1) ?: ""

        val entries = mutableListOf<GitStatusEntry>()
        for (line in statusRaw.lines()) {
            if (line.isBlank()) continue
            val xy = line.getOrNull(0) ?: ' '
            val staged = line.getOrNull(1)?.takeIf { it != ' ' }
            val filePath = if (line.length > 3) line.substring(3).trim() else ""
            entries.add(GitStatusEntry(xy, filePath, staged))
        }

        _uiState.value = WorkspaceUiState.GitStatus(branch, entries, dir)
    }

    fun initGitRepo() {
        runGitOp {
            val dir = _workspaceDir.value
            if (dir.isBlank()) {
                _uiState.value = WorkspaceUiState.Error("No workspace directory selected")
                return@runGitOp
            }

            _uiState.value = WorkspaceUiState.Loading

            val result = executeShellCommand("cd \"$dir\" && git init", timeoutMs = 30000L)
            currentCoroutineContext().ensureActive()

            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Git init failed (timed out or session not ready). Try again.")
                return@runGitOp
            }

            refreshGitStatus(dir)
        }
    }

    fun stageFile(filePath: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("git -C \"$dir\" add \"$filePath\"")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Stage failed for $filePath")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun unstageFile(filePath: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("git -C \"$dir\" reset HEAD \"$filePath\"")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Unstage failed for $filePath")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun stageAll() {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("git -C \"$dir\" add -A")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Stage all failed")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun commit(message: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand(
                "git -C \"$dir\" commit -m \"${message.replace("\"", "\\\"")}\"",
                timeoutMs = 120000L
            )
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Commit timed out")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun loadDiff(filePath: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("git -C \"$dir\" diff \"$filePath\"")
                ?: executeShellCommand("git -C \"$dir\" diff --cached \"$filePath\"")
                ?: "No diff content"
            currentCoroutineContext().ensureActive()
            _uiState.value = WorkspaceUiState.Diff(result, filePath)
        }
    }

    // ---------- GIT REMOTE OPERATIONS ----------

    fun pull() {
        runGitOp {
            val dir = _workspaceDir.value
            _uiState.value = WorkspaceUiState.Loading
            val result = executeShellCommand("cd \"$dir\" && git pull --rebase 2>&1", timeoutMs = 120000L)
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Pull timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Pull failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun push() {
        runGitOp {
            val dir = _workspaceDir.value
            _uiState.value = WorkspaceUiState.Loading
            val result = executeShellCommand("cd \"$dir\" && git push 2>&1", timeoutMs = 120000L)
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Push timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Push failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun fetch() {
        runGitOp {
            val dir = _workspaceDir.value
            _uiState.value = WorkspaceUiState.Loading
            val result = executeShellCommand("cd \"$dir\" && git fetch --all 2>&1", timeoutMs = 120000L)
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Fetch timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Fetch failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    // ---------- GIT BRANCH OPERATIONS ----------

    fun createBranch(name: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("cd \"$dir\" && git checkout -b \"$name\" 2>&1")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Create branch timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Create branch failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun switchBranch(name: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("cd \"$dir\" && git checkout \"$name\" 2>&1")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Switch branch timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Switch branch failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun deleteBranch(name: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("cd \"$dir\" && git branch -d \"$name\" 2>&1")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Delete branch timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Delete branch failed:\n$result")
                return@runGitOp
            }
            listBranches()
        }
    }

    fun listBranches() {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("cd \"$dir\" && git branch 2>&1")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("List branches timed out")
                return@runGitOp
            }
            val branches = result.lines()
                .filter { it.isNotBlank() }
                .map { line ->
                    val isCurrent = line.startsWith("*")
                    val name = line.removePrefix("*").trim()
                    GitBranchInfo(name, isCurrent)
                }
            _uiState.value = WorkspaceUiState.GitBranches(branches)
        }
    }

    fun merge(branch: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("cd \"$dir\" && git merge \"$branch\" 2>&1", timeoutMs = 120000L)
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Merge timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Merge failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    // ---------- GIT STASH OPERATIONS ----------

    fun stash(message: String?) {
        runGitOp {
            val dir = _workspaceDir.value
            val cmd = if (message.isNullOrBlank()) {
                "cd \"$dir\" && git stash 2>&1"
            } else {
                "cd \"$dir\" && git stash push -m \"${message.replace("\"", "\\\"")}\" 2>&1"
            }
            val result = executeShellCommand(cmd)
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Stash timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Stash failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun stashPop() {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("cd \"$dir\" && git stash pop 2>&1")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Stash pop timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Stash pop failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    // ---------- GIT DISCARD / RESET ----------

    fun discardFile(filePath: String) {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("cd \"$dir\" && git checkout -- \"$filePath\" 2>&1")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Discard timed out")
                return@runGitOp
            }
            if (result.contains("error:") || result.contains("fatal:")) {
                _uiState.value = WorkspaceUiState.Error("Discard failed:\n$result")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    fun discardAll() {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand("cd \"$dir\" && git checkout -- . 2>&1")
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Discard all timed out")
                return@runGitOp
            }
            refreshGitStatus(dir)
        }
    }

    // ---------- GIT LOG ----------

    fun gitLog() {
        runGitOp {
            val dir = _workspaceDir.value
            val result = executeShellCommand(
                "cd \"$dir\" && git log --oneline -30 --decorate 2>&1",
                timeoutMs = 30000L
            )
            currentCoroutineContext().ensureActive()
            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Git log timed out")
                return@runGitOp
            }
            _uiState.value = WorkspaceUiState.GitLog(result)
        }
    }

    // ---------- SHELL COMMAND EXECUTION ----------

    /**
     * Execute a shell command in the workspace terminal session.
     * Waits up to [timeoutMs] for completion. Returns output text, or null on failure/timeout.
     */
    private suspend fun executeShellCommand(
        command: String,
        timeoutMs: Long = commandTimeoutMs
    ): String? {
        val sid = waitForSession() ?: return null
        val tm = terminalManager ?: return null

        val deferred = CompletableDeferred<String>()
        val commandId = UUID.randomUUID().toString()
        val collectorReady = CompletableDeferred<Unit>()

        val job = viewModelScope.launch {
            tm.commandExecutionEvents
                .filter { it.sessionId == sid && it.commandId == commandId }
                .onStart { collectorReady.complete(Unit) }
                .collect { event ->
                    if (event.isCompleted) {
                        // The completion event carries the full accumulated output.
                        // Intermediate line-by-line chunks are NOT appended here —
                        // they are already baked into the completion event's outputChunk
                        // by OutputProcessor.finishCurrentCommand.
                        if (!deferred.isCompleted) {
                            deferred.complete(event.outputChunk)
                        }
                    }
                }
        }

        try {
            collectorReady.await()
            tm.sendCommandToSession(sid, command, commandId)
            return withTimeoutOrNull(timeoutMs) { deferred.await() }
        } catch (e: Exception) {
            Log.e("WorkspaceVM", "Command failed: $command", e)
            return null
        } finally {
            job.cancel()
        }
    }

    /**
     * Block until the terminal session is created. Returns sessionId or null after 5s.
     */
    private suspend fun waitForSession(): String? {
        if (sessionReady && sessionId != null) return sessionId
        return withTimeoutOrNull(5000L) {
            while (sessionId == null) {
                delay(100)
            }
            sessionReady = true
            sessionId
        }
    }

    override fun onCleared() {
        super.onCleared()
        sessionId?.let { sid ->
            terminalManager?.closeSession(sid)
        }
    }
}
