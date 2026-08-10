package com.twent.ui.features.settings.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twent.R
import com.twent.core.media.MediaCategory
import com.twent.core.media.MediaGenEntry
import com.twent.core.media.MediaGenPresets
import com.twent.core.media.MediaGenTools
import com.twent.features.agent.apps.InstalledApp
import com.twent.features.agent.apps.InstalledAppsRepository
import com.twent.ui.components.CustomScaffold
import kotlinx.coroutines.launch

private fun MediaCategory.icon(): ImageVector = when (this) {
    MediaCategory.IMAGE -> Icons.Outlined.Image
    MediaCategory.VIDEO -> Icons.Outlined.Movie
    MediaCategory.AUDIO -> Icons.Outlined.GraphicEq
    MediaCategory.MUSIC -> Icons.Outlined.MusicNote
    MediaCategory.MODEL_3D -> Icons.Outlined.ViewInAr
}

/**
 * Settings -> Media Generators.
 *
 * Lets the user configure, per media type (image, video, audio, music, 3D), a
 * ranked list of generator tools — any website URL or any installed app name.
 * Several tools can be added per type: list order is preference order (the
 * FIRST enabled one is the default), entries can be enabled/disabled, moved
 * up/down, or removed. When the user asks the AI Chat agent for an AI-generated
 * asset, the agent delegates an OVERLAY subagent and the chosen generator is
 * auto-@-tagged by code at the start of the delegation prompt, so the overlay
 * agent opens it immediately and drives it via UI automation.
 *
 * Typing an installed app's name shows a dropdown of launchable installed apps
 * (mirroring the '@' app-picker in the overlay's dynamic island). Websites are
 * typed freehand — no dropdown, because there is no finite list of websites.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaGeneratorsSettingsScreen(
    onBackPressed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entriesMap by remember {
        mutableStateOf(
            MediaCategory.entries.associateWith { category ->
                MediaGenTools.entriesBlocking(context, category)
            }
        )
    }
    var addingCategory by remember { mutableStateOf<MediaCategory?>(null) }
    var installedApps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    LaunchedEffect(Unit) {
        installedApps = runCatching { InstalledAppsRepository(context).loadApps() }.getOrNull()
    }

    fun persist(category: MediaCategory, entries: List<MediaGenEntry>) {
        entriesMap = entriesMap + (category to entries)
        scope.launch { MediaGenTools.setEntries(context, category, entries) }
    }

    CustomScaffold() { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.media_generators_title),
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.media_generators_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            MediaCategory.entries.forEach { category ->
                GeneratorCard(
                    category = category,
                    entries = entriesMap[category].orEmpty(),
                    installedApps = installedApps,
                    onAdd = { addingCategory = category },
                    onToggle = { index, enabled ->
                        val current = entriesMap[category].orEmpty()
                        persist(
                            category,
                            current.mapIndexed { i, entry ->
                                if (i == index) entry.copy(enabled = enabled) else entry
                            }
                        )
                    },
                    onMove = { index, direction ->
                        val current = entriesMap[category].orEmpty().toMutableList()
                        val target = index + direction
                        if (target in current.indices) {
                            val tmp = current[index]
                            current[index] = current[target]
                            current[target] = tmp
                            persist(category, current)
                        }
                    },
                    onRemove = { index ->
                        persist(
                            category,
                            entriesMap[category].orEmpty().filterIndexed { i, _ -> i != index }
                        )
                    }
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    addingCategory?.let { category ->
        AddGeneratorDialog(
            category = category,
            installedApps = installedApps,
            onAdd = { value ->
                persist(category, entriesMap[category].orEmpty() + MediaGenEntry(value = value, enabled = true))
                addingCategory = null
            },
            onDismiss = { addingCategory = null }
        )
    }
}

/** Display label for a stored value: reverse-lookup an installed app's human name. */
private fun labelFor(installedApps: List<InstalledApp>, value: String): String? =
    installedApps.firstOrNull { app ->
        app.packageName.equals(value, ignoreCase = true) ||
            app.mentionToken.equals(value, ignoreCase = true)
    }?.label

@Composable
private fun GeneratorCard(
    category: MediaCategory,
    entries: List<MediaGenEntry>,
    installedApps: List<InstalledApp>?,
    onAdd: () -> Unit,
    onToggle: (Int, Boolean) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = category.icon(),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(category.displayName, style = MaterialTheme.typography.titleMedium)
                    val enabledCount = entries.count { it.enabled }
                    Text(
                        text = if (entries.isEmpty()) {
                            stringResource(R.string.media_generators_not_configured)
                        } else {
                            stringResource(R.string.media_generators_enabled_count, enabledCount, entries.size)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onAdd) {
                    Text(stringResource(R.string.media_generators_add))
                }
            }
            if (entries.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                entries.forEachIndexed { index, entry ->
                    GeneratorEntryRow(
                        entry = entry,
                        label = installedApps?.let { apps -> labelFor(apps, entry.value) },
                        canMoveUp = index > 0,
                        canMoveDown = index < entries.lastIndex,
                        onToggle = { onToggle(index, it) },
                        onMoveUp = { onMove(index, -1) },
                        onMoveDown = { onMove(index, 1) },
                        onRemove = { onRemove(index) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneratorEntryRow(
    entry: MediaGenEntry,
    label: String?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.value,
                style = MaterialTheme.typography.bodyLarge,
                color = if (entry.enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (label != null && label != entry.value) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowUp,
                contentDescription = stringResource(R.string.media_generators_move_up)
            )
        }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = stringResource(R.string.media_generators_move_down)
            )
        }
        Switch(checked = entry.enabled, onCheckedChange = onToggle)
        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.media_generators_remove),
                tint = MaterialTheme.colorScheme.error
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddGeneratorDialog(
    category: MediaCategory,
    installedApps: List<InstalledApp>?,
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(false) }
    val query = text.trim()
    val isWebsiteQuery = query.contains('.')
    val matches = if (!picked && query.isNotEmpty() && !isWebsiteQuery && installedApps != null) {
        installedApps.filter { app ->
            app.label.contains(query, ignoreCase = true) ||
                app.mentionToken.contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true)
        }.take(30)
    } else {
        emptyList()
    }
    val showDropdown = matches.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.media_generators_configure_title, category.displayName)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        picked = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.media_generators_field_placeholder)) },
                    singleLine = true
                )
                Text(
                    text = stringResource(R.string.media_generators_dialog_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
                if (showDropdown) {
                    Spacer(Modifier.height(6.dp))
                    Card(Modifier.fillMaxWidth()) {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
                            items(matches, key = { it.packageName }) { app ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val token = app.mentionToken
                                                .takeIf { it.isNotEmpty() && it.all { ch -> ch.isLetterOrDigit() || ch == '.' } }
                                                ?: app.packageName
                                            text = token
                                            picked = true
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    if (app.icon != null) {
                                        Image(
                                            bitmap = app.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(28.dp)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                    }
                                    Column {
                                        Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            text = app.packageName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val suggestions = MediaGenPresets.websiteSuggestions[category].orEmpty()
                if (suggestions.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.media_generators_suggestions),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        suggestions.forEach { suggestion ->
                            SuggestionChip(
                                onClick = {
                                    text = suggestion
                                    picked = true
                                },
                                label = { Text(suggestion) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(text.trim()) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.media_generators_add_entry))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.media_generators_cancel))
            }
        }
    )
}
