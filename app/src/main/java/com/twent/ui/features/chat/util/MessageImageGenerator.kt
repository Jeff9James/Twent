package com.twent.ui.features.chat.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.os.Build
import com.twent.R
import com.twent.util.AppLogger
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.LocalImageLoader
import coil.request.CachePolicy
import com.twent.data.model.ChatMessage
import com.twent.ui.features.chat.components.ChatStyle
import com.twent.ui.features.chat.components.style.bubble.BubbleStyleChatMessage
import com.twent.ui.features.chat.components.style.cursor.CursorStyleChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 
 */
object MessageImageGenerator {
    
    private const val TAG = "MessageImageGenerator"
    
    /**
     * 
     * @param context Android context
     */
    suspend fun generateMessageImage(
        context: Context,
        messages: List<ChatMessage>,
        userMessageColor: Color,
        aiMessageColor: Color,
        userTextColor: Color,
        aiTextColor: Color,
        systemMessageColor: Color,
        systemTextColor: Color,
        thinkingBackgroundColor: Color,
        thinkingTextColor: Color,
        chatStyle: ChatStyle = ChatStyle.CURSOR,
        width: Int = 1080
    ): File {
        try {
            AppLogger.d(TAG, "startdonemessageimage（using Capturable），message: ${messages.size}, wide: $width, : $chatStyle")

            if (messages.isEmpty()) {
                throw IllegalArgumentException("Message list cannot be empty")
            }
            
            val activity = context.findActivity() ?: throw IllegalStateException("Context is not an Activity.")
            val rootView = activity.findViewById<ViewGroup>(android.R.id.content)
            
            val bitmap = withContext(Dispatchers.Main) {
                val isDarkTheme = (context.resources.configuration.uiMode and 
                    Configuration.UI_MODE_NIGHT_MASK) == 
                    Configuration.UI_MODE_NIGHT_YES
                
                val colorScheme = if (isDarkTheme) {
                    darkColorScheme()
                } else {
                    lightColorScheme()
                }
                
                val composeView = ComposeView(context).apply {
                    setContent {
                        val softwareImageLoader = ImageLoader.Builder(context)
                            .allowHardware(false)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .build()

                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalImageLoader provides softwareImageLoader
                        ) {
                        MaterialTheme(colorScheme = colorScheme) {
                            val density = LocalDensity.current
                            val widthDp = with(density) { width.toDp() }
                            val colorScheme = MaterialTheme.colorScheme
                            
                            Column(
                                modifier = Modifier
                                    .width(widthDp)
                                    .wrapContentHeight()
                                    .background(colorScheme.background)
                                    .padding(12.dp) // missingouterleveledge：24dp -> 12dp
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp)) // missing：16dp -> 12dp
                                        .border(
                                            width = 1.5.dp, // missingedgewide：2dp -> 1.5dp
                                            color = colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .background(colorScheme.surface)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(colorScheme.surfaceVariant)
                                            .padding(horizontal = 12.dp, vertical = 8.dp), // missingedge
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        // Logo
                                        Image(
                                            painter = painterResource(id = com.twent.R.drawable.ic_launcher_foreground),
                                            contentDescription = "Twent Logo",
                                            modifier = Modifier.size(48.dp) // missing Logo ：64dp -> 48dp
                                        )
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text(
                                            text = "Twent",
                                            fontSize = 16.sp, // missinglargesmall：18sp -> 16sp
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface
                                        )
                                    }
                                    
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(colorScheme.outlineVariant)
                                    )
                                    
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .wrapContentHeight()
                                            .background(colorScheme.surface)
                                            .padding(12.dp), // missingcontentedge：16dp -> 12dp
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val staticMessages = messages.map { message ->
                                            message.copy(contentStream = null)
                                        }
                                        
                                        staticMessages.forEach { message ->
                                            when (chatStyle) {
                                                ChatStyle.BUBBLE -> {
                                                    BubbleStyleChatMessage(
                                                        message = message,
                                                        userMessageColor = userMessageColor,
                                                        aiMessageColor = aiMessageColor,
                                                        userTextColor = userTextColor,
                                                        aiTextColor = aiTextColor,
                                                        systemMessageColor = systemMessageColor,
                                                        systemTextColor = systemTextColor,
                                                        enableDialogs = false // disable，becauseyesstaticimage
                                                    )
                                                }
                                                ChatStyle.CURSOR -> {
                                                    CursorStyleChatMessage(
                                                        message = message,
                                                        userMessageColor = userMessageColor,
                                                        aiMessageColor = aiMessageColor,
                                                        userTextColor = userTextColor,
                                                        aiTextColor = aiTextColor,
                                                        systemMessageColor = systemMessageColor,
                                                        systemTextColor = systemTextColor,
                                                        thinkingBackgroundColor = thinkingBackgroundColor,
                                                        thinkingTextColor = thinkingTextColor,
                                                        supportToolMarkup = true,
                                                        initialThinkingExpanded = false,
                                                        enableDialogs = false // disable，becauseyesstaticimage
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }
                }
                
                val scrollView = ScrollView(context).apply {
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    addView(composeView, ViewGroup.LayoutParams(
                        width,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ))
                }
                
                scrollView.layoutParams = ViewGroup.LayoutParams(
                    width,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                
                rootView.addView(scrollView)
                
                val widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
                val heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                scrollView.measure(widthMeasureSpec, heightMeasureSpec)
                scrollView.layout(0, 0, scrollView.measuredWidth, scrollView.measuredHeight)
                
                AppLogger.d(TAG, "ScrollView done，: ${scrollView.measuredWidth}x${scrollView.measuredHeight}")
                
                delay(500)
                
                val capturedBitmap: Bitmap
                try {
                    val contentHeight = scrollView.getChildAt(0).height
                    AppLogger.d(TAG, "contentcompletehigh: $contentHeight")
                    
                    var tempBitmap = Bitmap.createBitmap(
                        scrollView.width,
                        contentHeight,
                        Bitmap.Config.ARGB_8888
                    )
                    val canvas = Canvas(tempBitmap)
                    
                    val backgroundColor = if (isDarkTheme) {
                        AndroidColor.rgb(18, 18, 18) // Material3 darkmode
                    } else {
                        AndroidColor.WHITE // brightmode
                    }
                    canvas.drawColor(backgroundColor)
                    
                    scrollView.draw(canvas)
                    
                    capturedBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && tempBitmap.config == Bitmap.Config.HARDWARE) {
                        AppLogger.d(TAG, "toitem Bitmap，convertforitem Bitmap")
                        val softwareBitmap = tempBitmap.copy(Bitmap.Config.ARGB_8888, false)
                        tempBitmap.recycle()
                        softwareBitmap
                    } else {
                        tempBitmap
                    }
                    
                    AppLogger.d(TAG, "success，image: ${capturedBitmap.width}x${capturedBitmap.height}")
                } catch (e: Throwable) {
                    AppLogger.e(TAG, "failed", e)
                    throw RuntimeException(context.getString(R.string.message_image_capture_failed, e.message ?: ""), e)
                } finally {
                    AppLogger.d(TAG, "from ScrollView")
                    rootView.removeView(scrollView)
                }
                capturedBitmap
            }
            
            // in IO threadupsavefile
            return withContext(Dispatchers.IO) {
                val outputDir = File(context.cacheDir, "shared_images")
                if (!outputDir.exists()) {
                    outputDir.mkdirs()
                }
                
                val timestamp = System.currentTimeMillis()
                val outputFile = File(outputDir, "messages_$timestamp.png")
                
                FileOutputStream(outputFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                }
                
                AppLogger.d(TAG, "imagealreadysaveto: ${outputFile.absolutePath}, largesmall: ${outputFile.length()} bytes")
                
                bitmap.recycle()
                
                outputFile
            }
            
        } catch (e: Exception) {
            AppLogger.e(TAG, "donemessageimagefailed", e)
            throw e
        }
    }
}


private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

