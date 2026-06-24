package com.ai.assistance.operit.ui.features.workspace

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.terminal.TerminalManager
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

    fun loadGitStatus() {
        val dir = _workspaceDir.value
        if (dir.isBlank()) return
        viewModelScope.launch {
            refreshGitStatus(dir)
        }
    }

    /** Shared git-status refresh logic — cancellable, awaitable. */
    private suspend fun refreshGitStatus(dir: String) {
        _uiState.value = WorkspaceUiState.Loading

        // Check if git CLI is available
        val gitCheck = executeShellCommand("command -v git")
        if (gitCheck.isNullOrBlank()) {
            _uiState.value = WorkspaceUiState.GitInstalling
            Log.d("WorkspaceVM", "Git not found, installing...")
            val installResult = executeShellCommand("apt update -y && apt install -y git", timeoutMs = 120000L)
            if (installResult == null) {
                _uiState.value = WorkspaceUiState.Error("Git install timed out. Install git via Setup first")
                return
            }
            val recheck = executeShellCommand("command -v git")
            if (recheck.isNullOrBlank()) {
                _uiState.value = WorkspaceUiState.Error("Git install failed. Install git via Setup first")
                return
            }
            Log.d("WorkspaceVM", "Git installed: $recheck")
        }

        // Check if .git exists
        val gitDirCheck = executeShellCommand("test -d \"$dir/.git\" && echo YES || echo NO")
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
        val parts = combined.split("==BRANCH_END==\n")
        val branch = parts.getOrNull(0)?.trim()?.ifBlank { "unknown" } ?: "unknown"
        val statusRaw = parts.getOrNull(1) ?: ""

        val entries = mutableListOf<GitStatusEntry>()
        for (line in statusRaw.lines()) {
            if (line.isBlank()) continue
            val xy = line.getOrNull(0) ?: ' '
            val staged = line.getOrNull(1)?.takeIf { it != ' ' }
            val filePath = line.substring(3).trim()
            entries.add(GitStatusEntry(xy, filePath, staged))
        }

        _uiState.value = WorkspaceUiState.GitStatus(branch, entries, dir)
    }

    fun initGitRepo() {
        viewModelScope.launch {
            val dir = _workspaceDir.value
            if (dir.isBlank()) {
                _uiState.value = WorkspaceUiState.Error("No workspace directory selected")
                return@launch
            }

            _uiState.value = WorkspaceUiState.Loading

            // Only git init — NOT add + commit (those should be separate user actions)
            val result = executeShellCommand("cd \"$dir\" && git init", timeoutMs = 30000L)

            if (result == null) {
                _uiState.value = WorkspaceUiState.Error("Git init failed (timed out or session not ready). Try again.")
                return@launch
            }

            // Refresh git status to show the new repo state
            refreshGitStatus(dir)
        }
    }

    fun stageFile(filePath: String) {
        viewModelScope.launch {
            val dir = _workspaceDir.value
            executeShellCommand("git -C \"$dir\" add \"$filePath\"")
            refreshGitStatus(dir)
        }
    }

    fun unstageFile(filePath: String) {
        viewModelScope.launch {
            val dir = _workspaceDir.value
            executeShellCommand("git -C \"$dir\" reset HEAD \"$filePath\"")
            refreshGitStatus(dir)
        }
    }

    fun stageAll() {
        viewModelScope.launch {
            val dir = _workspaceDir.value
            executeShellCommand("git -C \"$dir\" add -A")
            refreshGitStatus(dir)
        }
    }

    fun commit(message: String) {
        viewModelScope.launch {
            val dir = _workspaceDir.value
            executeShellCommand(
                "git -C \"$dir\" commit -m \"${message.replace("\"", "\\\"")}\"",
                timeoutMs = 120000L
            )
            refreshGitStatus(dir)
        }
    }

    fun loadDiff(filePath: String) {
        viewModelScope.launch {
            val dir = _workspaceDir.value
            val result = executeShellCommand("git -C \"$dir\" diff \"$filePath\"")
                ?: executeShellCommand("git -C \"$dir\" diff --cached \"$filePath\"")
                ?: "No diff content"
            _uiState.value = WorkspaceUiState.Diff(result, filePath)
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
        // Wait for the terminal session to be ready (up to 5s)
        val sid = waitForSession() ?: return null
        val tm = terminalManager ?: return null

        val deferred = CompletableDeferred<String>()
        val output = StringBuilder()
        val commandId = UUID.randomUUID().toString()
        val collectorReady = CompletableDeferred<Unit>()

        val job = viewModelScope.launch {
            tm.commandExecutionEvents
                .filter { it.sessionId == sid && it.commandId == commandId }
                .onStart { collectorReady.complete(Unit) }
                .collect { event ->
                    output.append(event.outputChunk)
                    if (event.isCompleted) {
                        if (!deferred.isCompleted) {
                            deferred.complete(output.toString())
                        }
                    }
                }
        }

        try {
            collectorReady.await()
            tm.switchToSession(sid)
            tm.sendCommandToSession(sid, command, commandId)

            return withTimeoutOrNull(timeoutMs) {
                deferred.await()
            }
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
