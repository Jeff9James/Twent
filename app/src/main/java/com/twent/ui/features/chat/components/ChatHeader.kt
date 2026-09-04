package com.twent.ui.features.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twent.R
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import coil.compose.rememberAsyncImagePainter

@Composable
fun ChatHeader(
        showChatHistorySelector: Boolean,
        onToggleChatHistorySelector: () -> Unit,
        modifier: Modifier = Modifier,
        historyIconColor: Int? = null,
        runningTaskCount: Int = 0,
        activeCharacterName: String,
        activeCharacterAvatarUri: String?,
        onCharacterClick: () -> Unit
) {
        Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = modifier
        ) {
                if (runningTaskCount >= 2) {
                        Surface(
                                onClick = onToggleChatHistorySelector,
                                modifier = Modifier.height(32.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp
                        ) {
                                Row(
                                        modifier = Modifier.height(32.dp).padding(start = 6.dp, end = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                        Icon(
                                                imageVector = Icons.Default.History,
                                                contentDescription =
                                                        if (showChatHistorySelector) stringResource(R.string.hide_history) else stringResource(R.string.show_history),
                                                tint =
                                                        historyIconColor?.let { Color(it) }
                                                                ?: MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                                text = runningTaskCount.toString(),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1
                                        )
                                }
                        }
                } else {
                        Box(
                                modifier =
                                        Modifier.size(32.dp)
                                                .background(
                                                        color =
                                                                if (showChatHistorySelector)
                                                                        MaterialTheme.colorScheme.primary
                                                                                .copy(alpha = 0.15f)
                                                                else Color.Transparent,
                                                        shape = CircleShape
                                                )
                        ) {
                                IconButton(
                                        onClick = onToggleChatHistorySelector,
                                        modifier = Modifier.matchParentSize()
                                ) {
                                        Icon(
                                                imageVector = Icons.Default.History,
                                                contentDescription =
                                                        if (showChatHistorySelector) stringResource(R.string.hide_history) else stringResource(R.string.show_history),
                                                tint =
                                                        historyIconColor?.let { Color(it) }
                                                                ?: if (showChatHistorySelector)
                                                                        MaterialTheme.colorScheme.primary
                                                                else
                                                                        MaterialTheme.colorScheme.onSurface
                                                                                .copy(alpha = 0.7f),
                                                modifier = Modifier.size(20.dp)
                                        )
                                }
                        }
                }

                // Character Switcher
                Row(
                        modifier =
                                Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = onCharacterClick)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                        // Bundled Twent agent avatar with Coil-loaded
                        // custom avatar on top; falls back to bundled art when unset
                        // or when the custom URI fails to load.
                        Box(
                                modifier =
                                        Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                        ) {
                                if (!activeCharacterAvatarUri.isNullOrBlank()) {
                                    Image(
                                        painter = rememberAsyncImagePainter(
                                            model = Uri.parse(activeCharacterAvatarUri),
                                            error = painterResource(id = R.drawable.twent_agent_avatar),
                                            fallback = painterResource(id = R.drawable.twent_agent_avatar)
                                        ),
                                        contentDescription = "Character Avatar",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Image(
                                        painter = painterResource(id = R.drawable.twent_agent_avatar),
                                        contentDescription = "Character Avatar",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                        }
                        Text(
                                text = activeCharacterName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                        )
                }
        }
}
