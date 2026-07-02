package com.twent.ui.common.displays

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.twent.util.AppLogger
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.twent.services.ServiceLifecycleOwner
import java.util.UUID
import kotlinx.coroutines.delay

/**
 */
class UIOperationOverlay private constructor(private val context: Context) {
    private val TAG = "UIOperationOverlay"
    
    companion object {
        @Volatile
        private var instance: UIOperationOverlay? = null
        
        fun getInstance(context: Context): UIOperationOverlay {
            return instance ?: synchronized(this) {
                instance ?: UIOperationOverlay(context.applicationContext).also { instance = it }
            }
        }
    }
    
    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var lifecycleOwner: ServiceLifecycleOwner? = null
    
    data class TapEvent(val x: Int, val y: Int, val id: UUID = UUID.randomUUID())
    data class SwipeEvent(val startX: Int, val startY: Int, val endX: Int, val endY: Int, val id: UUID = UUID.randomUUID())
    data class TextInputEvent(val x: Int, val y: Int, val text: String, val id: UUID = UUID.randomUUID())
    
    private val tapEvents = mutableStateListOf<TapEvent>()
    private val swipeEvents = mutableStateListOf<SwipeEvent>()
    private val textInputEvents = mutableStateListOf<TextInputEvent>()
    
    // autohidetimer
    private val handler = Handler(Looper.getMainLooper())
    
    private val AUTO_CLEANUP_DELAY_MS = 500L

    private val HIDE_DELAY_MS = 600L
    
    sealed class OperationType {
        object None : OperationType()
        object Tap : OperationType()
        object Swipe : OperationType()
        object TextInput : OperationType()
    }
    
    private val statusBarHeight: Int by lazy {
        val resourceId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resourceId > 0) {
            context.resources.getDimensionPixelSize(resourceId)
        } else {
            0
        }
    }
    
    /**
     */
    private fun hasOverlayPermission(): Boolean {
        return Settings.canDrawOverlays(context)
    }
    
    /**
     * requestfloating windowpermission
     */
    fun requestOverlayPermission() {
        if (!hasOverlayPermission()) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error requesting overlay permission", e)
            }
        }
    }
    
    /**
     */
    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            Handler(Looper.getMainLooper()).post {
                try {
                    action()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error executing action on main thread", e)
                }
            }
        }
    }
    
    /**
     */
    private fun initOverlay() {
        if (overlayView != null) return
        
        if (!hasOverlayPermission()) {
            AppLogger.e(TAG, "Cannot show overlay without permission")
            requestOverlayPermission()
            return
        }
        
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnMainThread { initOverlay() }
            return
        }
        
        try {
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            
            val params = WindowManager.LayoutParams().apply {
                width = WindowManager.LayoutParams.MATCH_PARENT
                height = WindowManager.LayoutParams.MATCH_PARENT
                type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                format = PixelFormat.TRANSLUCENT
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    windowAnimations = android.R.style.Animation_Toast
                }
            }
            
            lifecycleOwner = ServiceLifecycleOwner().apply {
                handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
                handleLifecycleEvent(Lifecycle.Event.ON_START)
                handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            
            overlayView = ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeViewModelStoreOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                
                setContent {
                    MaterialTheme {
                        OperationFeedbackContent(
                            tapEvents = tapEvents,
                            swipeEvents = swipeEvents,
                            textInputEvents = textInputEvents
                        )
                    }
                }
            }
            
            windowManager?.addView(overlayView, params)
            AppLogger.d(TAG, "Overlay view added successfully")
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error adding overlay view", e)
            lifecycleOwner = null
            overlayView = null
            windowManager = null
        }
    }
    
    /**
     */
    fun showTap(x: Int, y: Int, autoHideDelayMs: Long = 1500) {
        AppLogger.d(TAG, "Showing tap at ($x, $y)")
        
        val newTapEvent = TapEvent(x, y - statusBarHeight)
        
        runOnMainThread {
            initOverlay()
            tapEvents.add(newTapEvent)
            handler.postDelayed({ 
                tapEvents.remove(newTapEvent)
                scheduleAutoCleanup()
            }, autoHideDelayMs)
        }
    }
    
    /**
     */
    fun showSwipe(startX: Int, startY: Int, endX: Int, endY: Int, autoHideDelayMs: Long = 1500) {
        AppLogger.d(TAG, "Showing swipe from ($startX, $startY) to ($endX, $endY)")
        
        val newSwipeEvent = SwipeEvent(startX, startY - statusBarHeight, endX, endY - statusBarHeight)

        runOnMainThread {
            initOverlay()
            swipeEvents.add(newSwipeEvent)
            handler.postDelayed({ 
                swipeEvents.remove(newSwipeEvent)
                scheduleAutoCleanup()
            }, autoHideDelayMs)
        }
    }
    
    /**
     */
    fun showTextInput(x: Int, y: Int, text: String, autoHideDelayMs: Long = 2000) {
        AppLogger.d(TAG, "Showing text input at ($x, $y): $text")
        
        val newTextInputEvent = TextInputEvent(x, y - statusBarHeight, text)
        
        runOnMainThread {
            initOverlay()
            textInputEvents.add(newTextInputEvent)
            handler.postDelayed({ 
                textInputEvents.remove(newTextInputEvent)
                scheduleAutoCleanup()
            }, autoHideDelayMs)
        }
    }
    
    /**
     */
    private fun scheduleAutoCleanup() {
        handler.postDelayed({
            if (tapEvents.isEmpty() && swipeEvents.isEmpty() && textInputEvents.isEmpty()) {
                AppLogger.d(TAG, "All events cleared, auto-cleaning overlay window")
                hide()
            }
        }, AUTO_CLEANUP_DELAY_MS)
    }
    
    /**
     */
    fun hide() {
        runOnMainThread {
            handler.postDelayed({
                try {
                    handler.removeCallbacksAndMessages(null)
                    tapEvents.clear()
                    swipeEvents.clear()
                    textInputEvents.clear()

                    if (overlayView != null) {
                        lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                        lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                        lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)

                        try {
                            windowManager?.removeView(overlayView)
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "Error removing overlay view", e)
                        }

                        overlayView = null
                        lifecycleOwner = null
                        windowManager = null
                        AppLogger.d(TAG, "Overlay view dismissed")
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error dismissing overlay view", e)
                }
            }, HIDE_DELAY_MS)
        }
    }
}

/**
 */
@Composable
private fun OperationFeedbackContent(
    tapEvents: List<UIOperationOverlay.TapEvent>,
    swipeEvents: List<UIOperationOverlay.SwipeEvent>,
    textInputEvents: List<UIOperationOverlay.TextInputEvent>
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Transparent
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            tapEvents.forEach { event ->
                key(event.id) {
                    TapIndicator(event.x, event.y, density)
                }
            }

            swipeEvents.forEach { event ->
                key(event.id) {
                    SwipeIndicator(event.startX, event.startY, event.endX, event.endY, density)
                }
            }

            textInputEvents.forEach { event ->
                key(event.id) {
                    TextInputIndicator(event.x, event.y, event.text, density)
                }
            }
        }
    }
}

/**
 */
@Composable
private fun TapIndicator(
    x: Int, 
    y: Int,
    density: androidx.compose.ui.unit.Density
) {
    val progress = remember { Animatable(0f) }

    // This LaunchedEffect will run once when the composable enters the composition.
    // The `key` in the parent composable ensures this is a new composition each time.
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing)
        )
    }

    val p = progress.value
    val radius = lerp(10.dp, 50.dp, p)
    val alpha = (1f - p).coerceIn(0f, 1f)
    val strokeWidth = lerp(6.dp, 0.dp, p)

    Canvas(modifier = Modifier.fillMaxSize()) {
        val centerX = x.toFloat()
        val centerY = y.toFloat()

        drawCircle(
            color = Color(0xFF00BCD4), // 
            radius = with(density) { radius.toPx() },
            center = Offset(centerX, centerY),
            style = Stroke(width = with(density) { strokeWidth.toPx() }),
            alpha = alpha
        )
    }
}

/**
 */
@Composable
private fun SwipeIndicator(
    startX: Int, 
    startY: Int, 
    endX: Int, 
    endY: Int,
    density: androidx.compose.ui.unit.Density
) {
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing)
        )
    }

    val p = progress.value
    val swipeProgress = (p / 0.8f).coerceIn(0f, 1f)
    val alpha = ((1f - p) / 0.4f).coerceIn(0f, 1f)
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        with(density) {
            val startOffset = Offset(startX.toFloat(), startY.toFloat())

            val currentOffset = Offset(
                x = startX + (endX - startX) * swipeProgress,
                y = startY + (endY - startY) * swipeProgress
            )
            
            drawLine(
                color = Color(0xFFFFA726), // orange
                start = startOffset,
                end = currentOffset,
                strokeWidth = 10.dp.toPx(),
                cap = StrokeCap.Round,
                alpha = alpha
            )
            
            drawCircle(
                color = Color(0xFFFFE0B2), // morebright
                radius = 15.dp.toPx(),
                center = currentOffset,
                alpha = alpha
            )
            
            drawCircle(
                color = Color(0xFFEF6C00),
                radius = 12.dp.toPx(),
                center = startOffset,
                alpha = alpha * (1 - swipeProgress) // intofastout
            )
        }
    }
}

/**
 */
@Composable
private fun TextInputIndicator(
    x: Int, 
    y: Int, 
    text: String,
    density: androidx.compose.ui.unit.Density
) {
    val fadeIn by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 300, easing = LinearEasing),
        label = "fadeIn"
    )
    
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        with(density) {
            val centerX = x.toFloat()
            val centerY = y.toFloat() - 60.dp.toPx() // up
            val bubbleWidth = 220.dp.toPx()
            val bubbleHeight = 50.dp.toPx()
            val cornerRadius = 12.dp.toPx()
            
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.25f),
                topLeft = Offset(centerX - bubbleWidth/2 + 4.dp.toPx(), 
                               centerY - bubbleHeight/2 + 4.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(bubbleWidth, bubbleHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadius),
                alpha = fadeIn * pulseAlpha
            )
            
            drawRoundRect(
                color = Color(0xEE000000), // morenotlightblack
                topLeft = Offset(centerX - bubbleWidth/2, centerY - bubbleHeight/2),
                size = androidx.compose.ui.geometry.Size(bubbleWidth, bubbleHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadius),
                alpha = fadeIn * pulseAlpha
            )
            
            val arrowPath = androidx.compose.ui.graphics.Path().apply {
                moveTo(centerX, centerY + bubbleHeight/2 + 10.dp.toPx())
                lineTo(centerX - 10.dp.toPx(), centerY + bubbleHeight/2)
                lineTo(centerX + 10.dp.toPx(), centerY + bubbleHeight/2)
                close()
            }
            
            drawPath(
                path = arrowPath,
                color = Color(0xEE000000),
                alpha = fadeIn * pulseAlpha
            )
            
            drawRoundRect(
                color = Color(0x77FFFFFF),
                topLeft = Offset(centerX - bubbleWidth/2, centerY - bubbleHeight/2),
                size = androidx.compose.ui.geometry.Size(bubbleWidth, bubbleHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadius),
                style = Stroke(width = 1.5.dp.toPx()),
                alpha = fadeIn * pulseAlpha
            )
        }
    }
    
    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        with(density) {
            val bubbleWidth = 220.dp.toPx()
            val targetY = y.toFloat() - 85.dp.toPx()
            
            Text(
                text = "\"$text\"",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .offset(
                        (x.toFloat() - bubbleWidth/2).toDp(),
                        targetY.toDp()
                    )
                    .width(bubbleWidth.toDp())
                    .alpha(fadeIn * pulseAlpha),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
} 