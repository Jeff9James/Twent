package com.twent.ui.features.chat.components

import android.content.Context
import android.net.Uri
import com.twent.util.AppLogger
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.VideoCameraBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twent.R
import com.twent.core.tools.AIToolHandler
import com.twent.services.core.AttachmentDelegate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.core.content.FileProvider

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AttachmentSelectorPanel(
        visible: Boolean,
        onAttachImage: (String) -> Unit,
        onAttachFile: (String) -> Unit,
        onTakePhoto: (Uri) -> Unit,
        userQuery: String = "",
        onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // getAttachmentDelegateinstance
    val attachmentManager = remember {
        AttachmentDelegate(context, AIToolHandler.getInstance(context))
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                uris.forEach { uri ->
                    getFilePathFromUri(context, uri)?.let { path ->
                        onAttachImage(path)
                    }
                }
                onDismiss()
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                uris.forEach { uri ->
                    getFilePathFromUri(context, uri)?.let { path ->
                        onAttachFile(path)
                    }
                }
                onDismiss()
            }
        }
    }

    var tempCameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePictureLauncher =
            rememberLauncherForActivityResult(contract = ActivityResultContracts.TakePicture()) { success ->
                if (success) {
                    tempCameraUri?.let {
                        onTakePhoto(it)
                        onDismiss()
                    }
                }
            }

    fun getTmpFileUri(context: Context): Uri {
        val authority = "${context.applicationContext.packageName}.fileprovider"
        val tmpFile =
                File.createTempFile("temp_image_", ".jpg", context.cacheDir).apply {
                    createNewFile()
                    deleteOnExit()
                }
        return FileProvider.getUriForFile(context, authority, tmpFile)
    }

    AnimatedVisibility(
            visible = visible,
            enter =
                    expandVertically(
                            animationSpec = tween(200),
                            expandFrom = androidx.compose.ui.Alignment.Bottom
                    ) + fadeIn(),
            exit =
                    shrinkVertically(
                            animationSpec = tween(200),
                            shrinkTowards = androidx.compose.ui.Alignment.Bottom
                    ) + fadeOut()
    ) {
        Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    HorizontalDivider(
                            modifier =
                                    Modifier.width(32.dp)
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(1.5.dp)),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                val panelItems =
                        listOf(
                                AttachmentPanelItem(
                                        icon = Icons.Default.Image,
                                        label = context.getString(R.string.attachment_photo),
                                        onClick = { imagePickerLauncher.launch("image/*") }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Default.PhotoCamera,
                                        label = context.getString(R.string.attachment_camera),
                                        onClick = {
                                            val uri = getTmpFileUri(context)
                                            tempCameraUri = uri
                                            takePictureLauncher.launch(uri)
                                        }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Default.AudioFile,
                                        label = context.getString(R.string.attachment_audio),
                                        onClick = { imagePickerLauncher.launch("audio/*") }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Default.Description,
                                        label = context.getString(R.string.attachment_file),
                                        onClick = { filePickerLauncher.launch("*/*") }
                                )
                        )

                val pages = panelItems.chunked(4).ifEmpty { listOf(emptyList()) }
                val pagerState = rememberPagerState(pageCount = { pages.size })

                HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth(), beyondViewportPageCount = 0) { pageIndex -> // touch-action pan-y: horizontal pager must not hijack vertical scroll
                    val pageItems = pages[pageIndex]
                    val paddedItems = pageItems + List(4 - pageItems.size) { null }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Single row of 4 options
                        Row(
                                modifier =
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                                .heightIn(min = 96.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                        ) {
                            paddedItems.forEach { item ->
                                if (item == null) {
                                    AttachmentOptionPlaceholder()
                                } else {
                                    AttachmentOption(
                                            icon = item.icon,
                                            label = item.label,
                                            onClick = item.onClick
                                    )
                                }
                            }
                        }
                    }
                }

                if (pages.size > 1) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(pages.size) { index ->
                            val selected = index == pagerState.currentPage
                            Box(
                                    modifier =
                                            Modifier.padding(horizontal = 4.dp)
                                                    .size(if (selected) 7.dp else 6.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                            if (selected)
                                                                MaterialTheme.colorScheme.primary
                                                            else
                                                                MaterialTheme.colorScheme.onSurface.copy(
                                                                        alpha = 0.2f
                                                                )
                                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class AttachmentPanelItem(
        val icon: ImageVector,
        val label: String,
        val onClick: () -> Unit
)

private suspend fun getFilePathFromUri(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    val contentResolver = context.contentResolver

    if (uri.scheme == "file") {
        return@withContext uri.path
    }

    // processcontent URI
    if (uri.scheme == "content") {
        try {
            val cursor = contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val dataIndex = it.getColumnIndex("_data")
                    if (dataIndex != -1) {
                        return@withContext it.getString(dataIndex)
                    }
                }
            }

            AppLogger.d("AttachmentSelector", "usingURIstring: ${uri.toString()}")
            return@withContext uri.toString()
        } catch (e: Exception) {
            AppLogger.e("AttachmentSelector", "getfile patherror", e)
        }
    }

    return@withContext null
}

@Composable
private fun AttachmentOption(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                    Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = androidx.compose.material.ripple.rememberRipple(bounded = true),
                            role = Role.Button,
                            onClick = onClick
                        )
                            .width(70.dp)
                            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Box(
                modifier =
                        Modifier.size(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                        MaterialTheme.colorScheme.secondaryContainer.copy(
                                                alpha = 0.7f
                                        )
                                ),
                contentAlignment = Alignment.Center
        ) {
            Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // tag
        Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AttachmentOptionPlaceholder() {
    Spacer(modifier = Modifier.width(70.dp).padding(horizontal = 8.dp, vertical = 8.dp))
}
