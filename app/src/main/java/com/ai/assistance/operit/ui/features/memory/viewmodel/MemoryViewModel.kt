package com.ai.assistance.operit.ui.features.memory.viewmodel

import android.content.Context
import com.ai.assistance.operit.util.AppLogger
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.api.chat.brain.TwMemoryManager
import com.ai.assistance.operit.data.model.DocumentChunk
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.ui.features.memory.screens.graph.model.Edge
import com.ai.assistance.operit.ui.features.memory.screens.graph.model.Graph
import com.ai.assistance.operit.ui.features.memory.screens.graph.model.Node
import com.ai.assistance.operit.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Memory UI State Represents the current state of the Memory screen. */
data class MemoryUiState(
        val memories: List<Memory> = emptyList(),
        val graph: Graph = Graph(emptyList(), emptyList()),
        val selectedMemory: Memory? = null,
        val selectedNodeId: String? = null,
        val isLoading: Boolean = false,
        val searchQuery: String = "",
        val error: String? = null,
        val editingMemory: Memory? = null,
        val isEditing: Boolean = false,
        val isLinkingMode: Boolean = false,
        val linkingNodeIds: List<String> = emptyList(),
        val selectedEdge: Edge? = null,
        val editingEdge: Edge? = null,
        val isEditingEdge: Boolean = false,
        val isBoxSelectionMode: Boolean = false,
        val boxSelectedNodeIds: Set<String> = emptySet(),
        val showBatchDeleteConfirm: Boolean = false,

        // Dead fields (kept for MemoryScreen backward compat — never true with TwBrain)
        val selectedDocumentChunks: List<DocumentChunk> = emptyList(),
        val documentSearchQuery: String = "",
        val isDocumentViewOpen: Boolean = false,
        val isToolTestDialogVisible: Boolean = false,
        val toolTestResult: String = "",
        val isToolTestLoading: Boolean = false,

        // --- 文件夹相关状态 ---
        val folderPaths: List<String> = emptyList(),
        val selectedFolderPath: String = ""
)

/**
 * ViewModel for the Memory/Memory Library screen.
 * Reads from and writes to TwBrain only — ObjectBox legacy has been removed entirely.
 */
class MemoryViewModel(private val twMemoryManager: TwMemoryManager,
                       private val context: Context) : ViewModel() {

    companion object {
        private const val TAG = "MemoryViewModel"
    }

    private val _uiState = MutableStateFlow(MemoryUiState())
    val uiState: StateFlow<MemoryUiState> = _uiState.asStateFlow()

    init {
        loadMemoryGraph()
        loadFolderPaths()
    }

    private suspend fun refreshGraph(): Graph {
        val selectedFolder = _uiState.value.selectedFolderPath
        val allMemories = if (selectedFolder.isEmpty()) {
            twMemoryManager.getAllMemoriesAsUiModel()
        } else {
            val all = twMemoryManager.getAllMemoriesAsUiModel()
            all.filter { it.folderPath == selectedFolder || (it.folderPath == null && selectedFolder == "uncategorized") }
        }
        val nodes = allMemories.map { memory ->
            Node(
                id = memory.uuid,
                label = memory.title,
                metadata = mapOf(
                    "content" to memory.content.take(200),
                    "folderPath" to (memory.folderPath ?: ""),
                    "importance" to memory.importance.toString(),
                    "source" to (memory.source ?: "user")
                )
            )
        }
        return Graph(nodes, emptyList())
    }

    /** Loads the entire memory graph from TwBrain. */
    fun loadMemoryGraph() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val graphData = refreshGraph()
                _uiState.update { it.copy(graph = graphData, isLoading = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_load_graph, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** Searches memories using TwBrain BM25 and updates the graph with the results. */
    fun searchMemories() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val query = _uiState.value.searchQuery
                val memories =
                    if (query.isBlank()) {
                        twMemoryManager.getAllMemoriesAsUiModel()
                    } else {
                        val results = twMemoryManager.searchMemories(query, topK = 50)
                        results.map { twMemoryManager.convertToUiMemory(it) }
                    }
                val nodes = memories.map { memory ->
                    Node(
                        id = memory.uuid,
                        label = memory.title,
                        metadata = mapOf(
                            "content" to memory.content.take(200),
                            "folderPath" to (memory.folderPath ?: ""),
                            "importance" to memory.importance.toString(),
                            "source" to (memory.source ?: "user")
                        )
                    )
                }
                val graphData = Graph(nodes, emptyList())
                _uiState.update { it.copy(graph = graphData, isLoading = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_search, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** Updates the search query in the state. */
    fun onSearchQueryChange(newQuery: String) {
        _uiState.update { it.copy(searchQuery = newQuery) }
    }

    // --- 文件夹相关方法 ---

    /** 加载所有文件夹路径列表 (categories from TwBrain) */
    fun loadFolderPaths() {
        viewModelScope.launch {
            try {
                val folders = withContext(Dispatchers.IO) {
                    twMemoryManager.getAllCategories()
                }
                AppLogger.d(TAG, "Loaded ${folders.size} folders from TwBrain: $folders")
                _uiState.update { it.copy(folderPaths = folders) }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = context.getString(R.string.memory_error_load_folders, e.message ?: "Unknown error")) }
            }
        }
    }

    /** 手动刷新文件夹列表 */
    fun refreshFolderList() {
        loadFolderPaths()
    }

    /** 选择文件夹并加载该文件夹的图谱 */
    fun selectFolder(folderPath: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, selectedFolderPath = folderPath) }
            try {
                val graphData = refreshGraph()
                _uiState.update { it.copy(graph = graphData, isLoading = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_load_folder_graph, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** 移动框选中的记忆到目标文件夹 (updates category in TwBrain) */
    fun moveSelectedMemoriesToFolder(targetFolderPath: String) {
        viewModelScope.launch {
            val selectedIds = _uiState.value.boxSelectedNodeIds
            if (selectedIds.isEmpty()) return@launch

            _uiState.update { it.copy(isLoading = true) }
            try {
                val allMemories = twMemoryManager.getAllEntries()
                var moved = 0
                for (entry in allMemories) {
                    if (entry.id in selectedIds) {
                        twMemoryManager.updateMemoryCategory(entry.id, targetFolderPath)
                        moved++
                    }
                }
                AppLogger.d(TAG, "Moved $moved memories to folder '$targetFolderPath'")
                loadFolderPaths()
                val graphData = refreshGraph()
                _uiState.update {
                    it.copy(
                        graph = graphData,
                        isLoading = false,
                        boxSelectedNodeIds = emptySet(),
                        isBoxSelectionMode = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = context.getString(R.string.memory_error_move_memories_detail, e.message ?: "Unknown error")) }
            }
        }
    }

    /** Selects a memory to view its details. */
    fun selectMemory(memory: Memory) {
        _uiState.update { it.copy(selectedMemory = memory) }
    }

    /** Selects a node in the graph. Loads the full memory details from TwBrain. */
    fun selectNode(node: Node) {
        viewModelScope.launch {
            if (_uiState.value.isLinkingMode) {
                val currentLinkingIds = _uiState.value.linkingNodeIds.toMutableList()
                if (node.id !in currentLinkingIds) {
                    currentLinkingIds.add(node.id)
                }
                _uiState.update { it.copy(linkingNodeIds = currentLinkingIds) }
            } else if (_uiState.value.isBoxSelectionMode) {
                val currentSelectedIds = _uiState.value.boxSelectedNodeIds.toMutableSet()
                if (node.id in currentSelectedIds) {
                    currentSelectedIds.remove(node.id)
                } else {
                    currentSelectedIds.add(node.id)
                }
                _uiState.update { it.copy(boxSelectedNodeIds = currentSelectedIds) }
            } else {
                val memory = withContext(Dispatchers.IO) {
                    twMemoryManager.getMemoryByUuidAsUiModel(node.id)
                }
                if (memory != null) {
                    _uiState.update { it.copy(selectedNodeId = node.id, selectedMemory = memory, selectedEdge = null) }
                } else {
                    AppLogger.w(TAG, "Node clicked but no TwBrain memory found for uuid=${node.id}")
                }
            }
        }
    }

    /** Selects an edge in the graph. */
    fun selectEdge(edge: Edge) {
        _uiState.update { it.copy(selectedEdge = edge, selectedNodeId = null, selectedMemory = null) }
    }

    /** Clears any selection (node or edge). */
    fun clearSelection() {
        _uiState.update { it.copy(selectedMemory = null, selectedNodeId = null, selectedEdge = null) }
    }

    /** 新建记忆 — writes to TwBrain only */
    fun createMemory(title: String, content: String, contentType: String = "text/plain") {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val currentFolder = _uiState.value.selectedFolderPath
                twMemoryManager.addMemory(
                    title = title,
                    content = content,
                    category = if (currentFolder.isBlank()) "general" else currentFolder,
                    source = "user"
                )
                val updatedGraph = refreshGraph()
                loadFolderPaths()
                _uiState.update {
                    it.copy(isLoading = false, isEditing = false, editingMemory = null, graph = updatedGraph)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_create_memory, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** 编辑记忆 — writes to TwBrain only */
    fun updateMemory(
        memory: Memory,
        newTitle: String,
        newContent: String,
        newContentType: String,
        newSource: String,
        newCredibility: Float,
        newImportance: Float,
        newFolderPath: String,
        newTags: List<String>
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                twMemoryManager.updateMemoryFromUi(
                    uiMemory = memory,
                    newTitle = newTitle,
                    newContent = newContent,
                    newImportance = newImportance,
                    newFolderPath = if (newFolderPath.isBlank()) null else newFolderPath
                )
                val updatedGraph = refreshGraph()
                loadFolderPaths()
                _uiState.update {
                    it.copy(isLoading = false, isEditing = false, editingMemory = null, graph = updatedGraph)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_update_memory, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** 删除记忆 — from TwBrain only */
    fun deleteMemory(memoryId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val uuid = _uiState.value.selectedMemory?.uuid
                if (uuid != null) {
                    twMemoryManager.deleteMemoryFromUi(uuid)
                }
                val updatedGraph = refreshGraph()
                loadFolderPaths()
                _uiState.update {
                    it.copy(isLoading = false, selectedMemory = null, selectedNodeId = null, graph = updatedGraph)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_delete_memory, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** 显示批量删除确认对话框 */
    fun showBatchDeleteConfirm() {
        val selectedIds = _uiState.value.boxSelectedNodeIds
        if (selectedIds.isEmpty()) {
            AppLogger.d("MemoryViewModel", "No nodes selected, aborting delete.")
            return
        }
        _uiState.update { it.copy(showBatchDeleteConfirm = true) }
    }

    /** 隐藏批量删除确认对话框 */
    fun dismissBatchDeleteConfirm() {
        _uiState.update { it.copy(showBatchDeleteConfirm = false) }
    }

    /** 批量删除框选中的记忆（确认后执行）— from TwBrain only */
    fun deleteSelectedNodes() {
        viewModelScope.launch {
            val selectedIds = _uiState.value.boxSelectedNodeIds
            AppLogger.d("MemoryViewModel", "deleteSelectedNodes called with ${selectedIds.size} nodes.")
            if (selectedIds.isEmpty()) {
                AppLogger.d("MemoryViewModel", "No nodes selected, aborting delete.")
                return@launch
            }

            _uiState.update { it.copy(isLoading = true, showBatchDeleteConfirm = false) }
            try {
                withContext(Dispatchers.IO) {
                    selectedIds.forEach { uuid ->
                        twMemoryManager.deleteMemoryFromUi(uuid)
                    }
                }
                val updatedGraph = refreshGraph()
                AppLogger.d("MemoryViewModel", "Graph refreshed after deletion.")
                loadFolderPaths()
                _uiState.update {
                    it.copy(
                            isLoading = false,
                            graph = updatedGraph,
                            isBoxSelectionMode = false,
                            boxSelectedNodeIds = emptySet()
                    )
                }
            } catch (e: Exception) {
                AppLogger.e("MemoryViewModel", "Failed to delete selected memories", e)
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_delete_selected, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** 将框选的节点添加到已选择集合中 */
    fun addNodesToSelection(nodeIds: Set<String>) {
        _uiState.update {
            it.copy(boxSelectedNodeIds = it.boxSelectedNodeIds + nodeIds)
        }
    }

    /** 进入新建/编辑状态 */
    fun startEditing(memory: Memory? = null) {
        _uiState.update { it.copy(isEditing = true, editingMemory = memory) }
    }
    /** 取消编辑 */
    fun cancelEditing() {
        _uiState.update { it.copy(isEditing = false, editingMemory = null) }
    }

    /** 进入/退出边的编辑状态 (no-op — TwBrain has no edges) */
    fun startEditingEdge(edge: Edge) {
        _uiState.update { it.copy(isEditingEdge = true, editingEdge = edge) }
    }
    fun cancelEditingEdge() {
        _uiState.update { it.copy(isEditingEdge = false, editingEdge = null) }
    }

    /** 更新边的信息 (no-op — TwBrain has no edges) */
    fun updateEdge(edge: Edge, type: String, weight: Float, description: String) {
        _uiState.update { it.copy(isLoading = false, editingEdge = null, selectedEdge = null) }
    }

    /** 删除边 (no-op — TwBrain has no edges) */
    fun deleteEdge(edgeId: Long) {
        _uiState.update { it.copy(selectedEdge = null) }
    }

    /** 切换连接模式 */
    fun toggleLinkingMode(enabled: Boolean) {
        if (enabled) {
            _uiState.update {
                it.copy(
                    isLinkingMode = true,
                    linkingNodeIds = emptyList(),
                    isBoxSelectionMode = false,
                    boxSelectedNodeIds = emptySet()
                )
            }
        } else {
            _uiState.update {
                it.copy(isLinkingMode = false, linkingNodeIds = emptyList())
            }
        }
    }

    /** 切换框选模式 */
    fun toggleBoxSelectionMode(enabled: Boolean) {
        if (enabled) {
            _uiState.update {
                it.copy(
                    isBoxSelectionMode = true,
                    boxSelectedNodeIds = emptySet(),
                    isLinkingMode = false,
                    linkingNodeIds = emptyList()
                )
            }
        } else {
            _uiState.update {
                it.copy(isBoxSelectionMode = false, boxSelectedNodeIds = emptySet())
            }
        }
    }

    /** 创建两个记忆之间的连接 (no-op — TwBrain entity graph handles relationships) */
    fun linkMemories(
            sourceUuid: String,
            targetUuid: String,
            type: String = "related",
            weight: Float = 1.0f,
            description: String = ""
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = false, isLinkingMode = false, linkingNodeIds = emptyList()) }
        }
    }

    /** 从外部文件导入 (no-op — ObjectBox legacy, no documents in TwBrain) */
    fun importDocument(title: String, filePath: String, fileContent: String) {}

    // ─── Dead methods (kept for MemoryScreen backward compat) ─────────────
    fun showToolTestDialog(visible: Boolean) {}
    fun testQueryTool(query: String) {}
    fun onDocumentSearchQueryChange(query: String) {}
    fun performSearchInDocument() {}
    fun closeDocumentView() {}
    fun updateChunkContent(chunkId: Long, newContent: String) {}
    // ──────────────────────────────────────────────────────────────────────

    /** 创建新文件夹 — creates a placeholder memory in TwBrain to establish the category. */
    fun createFolder(folderPath: String) {
        viewModelScope.launch {
            try {
                twMemoryManager.addMemory(
                    title = ".folder_placeholder",
                    content = context.getString(R.string.memory_folder_placeholder),
                    category = folderPath,
                    source = "system"
                )
                loadFolderPaths()
                selectFolder(folderPath)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(error = context.getString(R.string.memory_error_create_folder, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** 重命名文件夹 — updates the category of all memories in the old folder. */
    fun renameFolder(oldPath: String, newPath: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val all = twMemoryManager.getAllEntries()
                for (entry in all) {
                    if (entry.category == oldPath) {
                        twMemoryManager.updateMemoryCategory(entry.id, newPath)
                    }
                }
                loadFolderPaths()
                if (_uiState.value.selectedFolderPath == oldPath) {
                    selectFolder(newPath)
                } else {
                    _uiState.update { it.copy(isLoading = false) }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_rename_folder, e.message ?: "Unknown error"))
                }
            }
        }
    }

    /** 删除文件夹 — deletes all memories in the folder from TwBrain. */
    fun deleteFolder(folderPath: String) {
        viewModelScope.launch {
            AppLogger.d(TAG, "deleteFolder() starting deletion of folder: $folderPath")
            _uiState.update { it.copy(isLoading = true) }
            try {
                val all = twMemoryManager.getAllEntries()
                for (entry in all) {
                    if (entry.category == folderPath) {
                        twMemoryManager.deleteMemoryFromUi(entry.id)
                    }
                }
                AppLogger.d(TAG, "deleteFolder() folder deleted: $folderPath")
                loadFolderPaths()
                if (_uiState.value.selectedFolderPath == folderPath) {
                    selectFolder("")
                } else {
                    _uiState.update { it.copy(isLoading = false) }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "deleteFolder() failed: $folderPath", e)
                _uiState.update {
                    it.copy(isLoading = false, error = context.getString(R.string.memory_error_delete_folder, e.message ?: "Unknown error"))
                }
            }
        }
    }
}

/** Factory for creating MemoryViewModel instances with dependencies. */
class MemoryViewModelFactory(private val context: Context, private val profileId: String) :
        ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MemoryViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            val twMemoryManager = TwMemoryManager.getInstance(context)
            return MemoryViewModel(twMemoryManager, context.applicationContext) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
