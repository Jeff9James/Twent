package com.twent.ui.features.memory.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.twent.R
import com.twent.ui.common.rememberLocal
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

/**
 */
@Serializable
data class FolderExpandedState(
    val expandedPaths: Set<String> = emptySet()
)

/**
 */
@Composable
private fun ProfileSelector(
    profileList: List<String>,
    profileNameMap: Map<String, String>,
    selectedProfileId: String,
    onProfileSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    // It's possible selectedProfileId is not in profileNameMap yet if things are loading.
    val selectedProfileName = profileNameMap[selectedProfileId] ?: selectedProfileId

    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(selectedProfileName, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Select Profile")
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            // Make dropdown same width as button
            modifier = Modifier.width(218.dp) // 250 - 16*2 = 218
        ) {
            profileList.forEach { profileId ->
                val profileName = profileNameMap[profileId] ?: profileId
                DropdownMenuItem(
                    text = { Text(profileName) },
                    onClick = {
                        onProfileSelected(profileId)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 */
data class FolderNode(
    val name: String,
    val fullPath: String,
    val children: MutableList<FolderNode> = mutableListOf(),
    var isExpanded: Boolean = true
)

/**
 */
@Composable
fun FolderNavigator(
    folderPaths: List<String>,
    selectedFolderPath: String,
    onFolderSelected: (String) -> Unit,
    onFolderRename: ((String, String) -> Unit)? = null,
    onFolderDelete: ((String) -> Unit)? = null,
    onFolderCreate: ((String) -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    // New parameters for profile selection
    profileList: List<String>,
    profileNameMap: Map<String, String>,
    selectedProfileId: String,
    onProfileSelected: (String) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rootNode = remember(folderPaths) {
        buildFolderTree(folderPaths)
    }

    var expandedState by rememberLocal(
        key = "folder_navigator_expanded_state",
        defaultValue = FolderExpandedState(),
        serializer = serializer()
    )
    
    var showCreateDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var contextMenuFolder by remember { mutableStateOf<String?>(null) }

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .width(250.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp
    ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.folder_navigator_folder),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    
                    IconButton(
                        onClick = onDismissRequest
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronLeft,
                            contentDescription = stringResource(R.string.foldernav_close_sidebar),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ProfileSelector(
                    profileList = profileList,
                    profileNameMap = profileNameMap,
                    selectedProfileId = selectedProfileId,
                    onProfileSelected = onProfileSelected
                )
                
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    if (onRefresh != null) {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.foldernav_refresh_folders),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    IconButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CreateNewFolder,
                            contentDescription = stringResource(R.string.foldernav_new_folder),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // "all"options
                FolderItem(
                    name = stringResource(R.string.folder_navigator_all),
                    fullPath = "",
                    level = 0,
                    isSelected = selectedFolderPath.isEmpty(),
                    isExpanded = false,
                    hasChildren = false,
                    onToggleExpand = {},
                    onClick = { onFolderSelected("") },
                    onLongClick = null
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f)
                ) {
                    renderFolderTree(
                        nodes = rootNode.children,
                        level = 0,
                        selectedPath = selectedFolderPath,
                        expandedPaths = expandedState.expandedPaths,
                        onToggleExpand = { path ->
                            expandedState = if (path in expandedState.expandedPaths) {
                                expandedState.copy(expandedPaths = expandedState.expandedPaths - path)
                            } else {
                                expandedState.copy(expandedPaths = expandedState.expandedPaths + path)
                            }
                        },
                        onFolderSelected = onFolderSelected,
                        onFolderLongClick = { path ->
                            contextMenuFolder = path
                        }
                    )
                }
            }
    }
    
    if (showCreateDialog) {
        FolderCreateDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { newPath ->
                onFolderCreate?.invoke(newPath)
                showCreateDialog = false
            }
        )
    }
    
    if (showRenameDialog && contextMenuFolder != null) {
        FolderRenameDialog(
            currentPath = contextMenuFolder!!,
            onDismiss = {
                showRenameDialog = false
                contextMenuFolder = null
            },
            onRename = { newPath ->
                onFolderRename?.invoke(contextMenuFolder!!, newPath)
                showRenameDialog = false
                contextMenuFolder = null
            }
        )
    }
    
    if (showDeleteDialog && contextMenuFolder != null) {
        FolderDeleteDialog(
            folderPath = contextMenuFolder!!,
            onDismiss = {
                showDeleteDialog = false
                contextMenuFolder = null
            },
            onConfirm = {
                onFolderDelete?.invoke(contextMenuFolder!!)
                showDeleteDialog = false
                contextMenuFolder = null
            }
        )
    }
    
    if (contextMenuFolder != null && !showRenameDialog && !showDeleteDialog) {
        FolderContextMenu(
            folderPath = contextMenuFolder!!,
            onDismiss = { contextMenuFolder = null },
            onRename = {
                showRenameDialog = true
            },
            onDelete = {
                showDeleteDialog = true
            }
        )
    }
}

/**
 */
@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.renderFolderTree(
    nodes: List<FolderNode>,
    level: Int,
    selectedPath: String,
    expandedPaths: Set<String>,
    onToggleExpand: (String) -> Unit,
    onFolderSelected: (String) -> Unit,
    onFolderLongClick: (String) -> Unit
) {
    nodes.forEach { node ->
        val isExpanded = node.fullPath in expandedPaths
        val hasChildren = node.children.isNotEmpty()

        item(key = node.fullPath) {
            FolderItem(
                name = node.name,
                fullPath = node.fullPath,
                level = level,
                isSelected = selectedPath == node.fullPath,
                isExpanded = isExpanded,
                hasChildren = hasChildren,
                onToggleExpand = { onToggleExpand(node.fullPath) },
                onClick = { onFolderSelected(node.fullPath) },
                onLongClick = { onFolderLongClick(node.fullPath) },
                modifier = Modifier.animateItemPlacement(
                    animationSpec = tween(durationMillis = 300)
                )
            )
        }

        if (isExpanded && hasChildren) {
            renderFolderTree(
                nodes = node.children,
                level = level + 1,
                selectedPath = selectedPath,
                expandedPaths = expandedPaths,
                onToggleExpand = onToggleExpand,
                onFolderSelected = onFolderSelected,
                onFolderLongClick = onFolderLongClick
            )
        }
    }
}

/**
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderItem(
    name: String,
    fullPath: String,
    level: Int,
    isSelected: Boolean,
    isExpanded: Boolean,
    hasChildren: Boolean,
    onToggleExpand: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val backgroundColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
    } else {
        Color.Transparent
    }

    val textColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    
    val rotationAngle by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "expand_rotation"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(backgroundColor)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick
                    )
                } else {
                    Modifier.clickable { onClick() }
                }
            )
            .padding(start = (8 + level * 16).dp, top = 10.dp, bottom = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasChildren) {
            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(20.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = if (isExpanded) stringResource(R.string.memory_collapse) else stringResource(R.string.memory_expand),
                    tint = textColor.copy(alpha = 0.7f),
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(rotationAngle)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
        } else {
            Spacer(modifier = Modifier.width(24.dp))
        }

        Icon(
            imageVector = if (hasChildren && isExpanded) Icons.Default.FolderOpen else Icons.Default.Folder,
            contentDescription = stringResource(R.string.foldernav_folder),
            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/**
 */
private fun buildFolderTree(paths: List<String>): FolderNode {
    val root = FolderNode("", "")

    paths.forEach { path ->
        if (path.isBlank()) return@forEach

        val parts = path.split("/").filter { it.isNotBlank() }
        var currentNode = root
        var currentPath = ""

        parts.forEachIndexed { index, part ->
            currentPath = if (currentPath.isEmpty()) part else "$currentPath/$part"

            var childNode = currentNode.children.find { it.name == part }
            if (childNode == null) {
                // createnewnode
                childNode = FolderNode(
                    name = part,
                    fullPath = currentPath,
                    isExpanded = false // defaultcollapse
                )
                currentNode.children.add(childNode)
            }
            currentNode = childNode
        }
    }

    return root
}

/**
 */
@Composable
private fun FolderContextMenu(
    folderPath: String,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_folder_operations)) },
        text = {
            Column {
                Text("${stringResource(R.string.memory_folder_label)}: $folderPath", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    onRename()
                }) {
                    Text(stringResource(R.string.memory_rename_folder))
                }
                TextButton(onClick = {
                    onDelete()
                }) {
                    Text(stringResource(R.string.memory_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.memory_cancel))
            }
        }
    )
}

/**
 */
@Composable
private fun FolderCreateDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var folderName by remember { mutableStateOf("") }
    
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_create_folder)) },
        text = {
            Column {
                Text(stringResource(R.string.memory_folder_path_hint), style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(8.dp))
                androidx.compose.material3.OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text(stringResource(R.string.memory_folder_path_label)) },
                    placeholder = { Text(stringResource(R.string.memory_folder_path_example)) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (folderName.isNotBlank()) onCreate(folderName.trim()) },
                enabled = folderName.isNotBlank()
            ) {
                Text(stringResource(R.string.memory_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.memory_cancel))
            }
        }
    )
}

/**
 */
@Composable
private fun FolderRenameDialog(
    currentPath: String,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit
) {
    var newName by remember { mutableStateOf(currentPath) }
    
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_rename_folder)) },
        text = {
            Column {
                Text("${stringResource(R.string.memory_current_path)}: $currentPath", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(8.dp))
                androidx.compose.material3.OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.memory_new_path)) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (newName.isNotBlank() && newName != currentPath) onRename(newName.trim()) },
                enabled = newName.isNotBlank() && newName != currentPath
            ) {
                Text(stringResource(R.string.memory_rename_folder))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.memory_cancel))
            }
        }
    )
}

/**
 */
@Composable
private fun FolderDeleteDialog(
    folderPath: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_confirm_delete_folder)) },
        text = {
            Column {
                Text(stringResource(R.string.memory_confirm_delete_folder_message), style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Text("${stringResource(R.string.memory_folder_label)}: $folderPath", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    stringResource(R.string.memory_delete_folder_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.memory_confirm_delete_action), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.memory_cancel))
            }
        }
    )
}

