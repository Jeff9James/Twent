package com.twent.ui.features.settings.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.twent.R
import com.twent.core.media.MediaCategory
import com.twent.core.media.MediaGenPresets
import com.twent.core.media.MediaGenTools
import com.twent.ui.components.CustomScaffold
import kotlinx.coroutines.launch

/**
 * Settings -> Media Generators.
 *
 * Lets the user choose which app/website the AI Agent uses to generate each
 * media type (image, video, audio, music, 3D). When the user asks the AI Chat
 * agent for an AI-generated asset, the agent delegates an OVERLAY subagent and
 * the configured generator for that category is auto-@-tagged by code at the
 * start of the delegation prompt, so the overlay agent opens it immediately and
 * drives it via UI automation. The user picks the generator — full versatility.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaGeneratorsSettingsScreen(
    onBackPressed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var values by remember { mutableStateOf(MediaGenTools.current(context)) }
    var editingCategory by remember { mutableStateOf<MediaCategory?>(null) }

    CustomScaffold() { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.media_generators_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            Text(
                text = stringResource(R.string.media_generators_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(MediaCategory.entries) { category ->
                    MediaGeneratorCard(
                        category = category,
                        value = values[category].orEmpty(),
                        onClick = { editingCategory = category }
                    )
                }
            }
        }
    }

    editingCategory?.let { category ->
        MediaGeneratorEditDialog(
            category = category,
            initialValue = values[category].orEmpty(),
            presets = MediaGenPresets.forCategory[category].orEmpty(),
            onDismiss = { editingCategory = null },
            onSave = { newValue ->
                scope.launch { MediaGenTools.set(context, category, newValue) }
                values = values + (category to newValue)
                editingCategory = null
                Toast.makeText(
                    context,
                    context.getString(R.string.media_generators_saved_toast, category.displayName),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onClear = {
                scope.launch { MediaGenTools.set(context, category, "") }
                values = values - category
                editingCategory = null
            }
        )
    }
}

@Composable
private fun MediaGeneratorCard(
    category: MediaCategory,
    value: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = category.icon(),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 16.dp)
            ) {
                Text(
                    text = category.displayName,
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = value.trim().ifBlank {
                        stringResource(R.string.media_generators_not_configured)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (value.trim().isBlank()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MediaGeneratorEditDialog(
    category: MediaCategory,
    initialValue: String,
    presets: List<String>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onClear: () -> Unit
) {
    var text by remember { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.media_generators_configure_title, category.displayName))
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.media_generators_dialog_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(stringResource(R.string.media_generators_field_placeholder))
                    },
                    singleLine = true
                )
                if (presets.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.media_generators_suggestions),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    presets.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { text = preset }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }) {
                Text(stringResource(R.string.media_generators_save))
            }
        },
        dismissButton = {
            Row {
                if (initialValue.isNotBlank()) {
                    TextButton(onClick = onClear) {
                        Text(stringResource(R.string.media_generators_clear))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.media_generators_cancel))
                }
            }
        }
    )
}

private fun MediaCategory.icon(): ImageVector = when (this) {
    MediaCategory.IMAGE -> Icons.Outlined.Image
    MediaCategory.VIDEO -> Icons.Outlined.Movie
    MediaCategory.AUDIO -> Icons.Outlined.GraphicEq
    MediaCategory.MUSIC -> Icons.Outlined.MusicNote
    MediaCategory.MODEL_3D -> Icons.Outlined.ViewInAr
}
