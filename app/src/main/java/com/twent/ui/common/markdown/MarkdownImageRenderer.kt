package com.twent.ui.common.markdown

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.twent.util.AppLogger
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.twent.R
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "MarkdownImageRenderer"

internal fun isCompleteImageMarkdown(content: String): Boolean {
    return content.contains("![") &&
            content.contains("](") &&
            content.indexOf(')') > content.indexOf('(')
}

internal fun extractMarkdownImageAlt(imageContent: String): String {
    val startMarker = imageContent.indexOf("![")
    if (startMarker == -1) return ""

    val startBracket = startMarker + 2 // skip"!["
    val endBracket = imageContent.indexOf(']', startBracket)

    if (endBracket == -1) return ""
    return imageContent.substring(startBracket, endBracket).trim()
}

internal fun extractMarkdownImageUrl(imageContent: String): String {
    val startParenthesis = imageContent.indexOf('(')
    if (startParenthesis == -1) return ""

    val endParenthesis = imageContent.indexOf(')', startParenthesis)
    if (endParenthesis == -1) return ""

    return imageContent.substring(startParenthesis + 1, endParenthesis).trim()
}

private fun isLargeImage(url: String): Boolean {
    val largeImageExtensions = listOf(".jpg", ".jpeg", ".png", ".bmp", ".tiff", ".webp")
    return largeImageExtensions.any { url.lowercase().endsWith(it) }
}

@Composable
fun MarkdownImageRenderer(
        imageMarkdown: String,
        modifier: Modifier = Modifier,
        maxImageHeight: Int = 160 // moresmalldefaultmostlargehigh
) {
    if (!isCompleteImageMarkdown(imageMarkdown)) {
        return
    }

    val imageAlt = extractMarkdownImageAlt(imageMarkdown)
    val imageUrl = extractMarkdownImageUrl(imageMarkdown)

    if (imageUrl.isEmpty()) {
        return
    }

    var showFullScreen by remember { mutableStateOf(false) }

    val accessibilityDesc = if (imageAlt.isNotEmpty()) {
        "${stringResource(R.string.image_block)}: $imageAlt"
    } else {
        stringResource(R.string.image_block)
    }

    Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .semantics { contentDescription = accessibilityDesc }
    ) {
        Box(
                modifier =
                        Modifier.wrapContentHeight()
                            .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp)) // largesmallfor12dp
                                .clickable { showFullScreen = true }
        ) {
            SubcomposeAsyncImage(
                    model =
                            ImageRequest.Builder(LocalContext.current)
                                    .data(imageUrl)
                                    .crossfade(true)
                                    .build(),
                    contentDescription = null,
                    modifier =
                            Modifier.clip(RoundedCornerShape(12.dp))
                                .align(Alignment.Center)
                                    .heightIn(max = maxImageHeight.dp),
                    contentScale = ContentScale.Fit,
                    onSuccess = { /* complexcomplexwidehigh */},
                    loading = {
                        Box(
                                modifier =
                                        Modifier.fillMaxWidth()
                                                .height(50.dp) // moresmall
                                                .background(
                                                        Color.LightGray.copy(alpha = 0.1f)
                                                ), // more
                                contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp), // moresmall
                                    strokeWidth = 2.dp, // more
                                    color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    error = {
                        Text(
                                text = stringResource(R.string.image_load_failed),
                                color = Color.Red.copy(alpha = 0.7f), // more
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                        )
                    }
            )
        }

        if (imageAlt.isNotEmpty()) {
            Text(
                    text = imageAlt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier =
                            Modifier.fillMaxWidth() // correcttextaccordingwide
                                    .padding(horizontal = 2.dp, vertical = 1.dp),
                    textAlign = TextAlign.Center, // mediumpair
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (showFullScreen) {
        FullScreenImageDialog(
                imageUrl = imageUrl,
                imageAlt = imageAlt,
                onDismiss = { showFullScreen = false }
        )
    }
}

@Composable
private fun FullScreenImageDialog(imageUrl: String, imageAlt: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSaving by remember { mutableStateOf(false) }
    var savedSuccess by remember { mutableStateOf<Boolean?>(null) }

    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
            onDismissRequest = onDismiss,
            properties =
                    DialogProperties(
                            dismissOnBackPress = true,
                            dismissOnClickOutside = true,
                            usePlatformDefaultWidth = false
                    )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black.copy(alpha = 0.9f)) {
            Box(modifier = Modifier.fillMaxSize()) {
                // imagecontent
                SubcomposeAsyncImage(
                        model =
                                ImageRequest.Builder(context)
                                        .data(imageUrl)
                                        .crossfade(true)
                                        .build(),
                        contentDescription = imageAlt,
                        modifier =
                                Modifier.fillMaxSize()
                                        .graphicsLayer(
                                                scaleX = scale,
                                                scaleY = scale,
                                                translationX = offset.x,
                                                translationY = offset.y
                                        )
                                        .pointerInput(Unit) {
                                            detectTransformGestures { _, pan, zoom, _ ->
                                                scale = (scale * zoom).coerceIn(0.5f, 3f)

                                                val maxX =
                                                        (size.width * (scale - 1) / 2)
                                                                .coerceAtLeast(0f)
                                                val maxY =
                                                        (size.height * (scale - 1) / 2)
                                                                .coerceAtLeast(0f)

                                                offset =
                                                        Offset(
                                                                x =
                                                                        if (maxX > 0)
                                                                                (offset.x + pan.x)
                                                                                        .coerceIn(
                                                                                                -maxX,
                                                                                                maxX
                                                                                        )
                                                                        else 0f,
                                                                y =
                                                                        if (maxY > 0)
                                                                                (offset.y + pan.y)
                                                                                        .coerceIn(
                                                                                                -maxY,
                                                                                                maxY
                                                                                        )
                                                                        else 0f
                                                        )
                                            }
                                        },
                        contentScale = ContentScale.Fit,
                        loading = {
                            Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                        color = Color.White,
                                        modifier = Modifier.size(48.dp)
                                )
                            }
                        },
                        error = {
                            Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                            ) {
                                Text(
                                        stringResource(R.string.common_load_failed),
                                        color = Color.Red,
                                        style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                )

                Box(
                        modifier =
                                Modifier.fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.6f))
                                        .padding(8.dp)
                                        .align(Alignment.TopCenter)
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopStart)) {
                        Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.common_close),
                                tint = Color.White
                        )
                    }

                    Text(
                            text = imageAlt,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.align(Alignment.TopCenter),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                    )

                    IconButton(
                            onClick = {
                                if (!isSaving) {
                                    isSaving = true
                                    scope.launch {
                                        try {
                                            savedSuccess = saveImageFromUrl(context, imageUrl)
                                        } finally {
                                            isSaving = false
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    color = Color.White
                            )
                        } else {
                            Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = stringResource(R.string.save_image),
                                    tint = Color.White
                            )
                        }
                    }
                }

                // showsaveresult
                savedSuccess?.let { success ->
                    Box(
                            modifier =
                                    Modifier.align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .background(Color.Black.copy(alpha = 0.6f))
                                            .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                    ) {
                        Text(
                                text = if (success) stringResource(R.string.image_saved) else stringResource(R.string.save_failed),
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                if (scale != 1f || offset != Offset.Zero) {
                    IconButton(
                            onClick = {
                                scale = 1f
                                offset = Offset.Zero
                            },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
                    ) {
                        Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = stringResource(R.string.common_reset_zoom),
                                tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

private suspend fun saveImageFromUrl(context: Context, imageUrl: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val fileName =
                        "markdown_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.jpg"

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val contentValues =
                            ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                                put(
                                        MediaStore.MediaColumns.RELATIVE_PATH,
                                        "${Environment.DIRECTORY_PICTURES}/Markdown"
                                )
                            }

                    val uri =
                            context.contentResolver.insert(
                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                    contentValues
                            )
                    uri?.let { imageUri ->
                        context.contentResolver.openOutputStream(imageUri)?.use { outputStream ->
                            // downloadimage
                            val connection = java.net.URL(imageUrl).openConnection()
                            connection.connect()
                            connection.getInputStream().use { input -> input.copyTo(outputStream) }
                            return@withContext true
                        }
                    }
                } else {
                    val imagesDir =
                            Environment.getExternalStoragePublicDirectory(
                                    Environment.DIRECTORY_PICTURES
                            )
                    val markdownDir = File(imagesDir, "Markdown").apply { if (!exists()) mkdirs() }

                    val imageFile = File(markdownDir, fileName)
                    FileOutputStream(imageFile).use { outputStream ->
                        // downloadimage
                        val connection = java.net.URL(imageUrl).openConnection()
                        connection.connect()
                        connection.getInputStream().use { input -> input.copyTo(outputStream) }
                        return@withContext true
                    }
                }

                return@withContext false
            } catch (e: Exception) {
                AppLogger.e(TAG, "saveimagefailed", e)
                return@withContext false
            }
        }
