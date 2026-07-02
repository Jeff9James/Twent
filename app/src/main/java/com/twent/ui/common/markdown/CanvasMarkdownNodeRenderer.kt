package com.twent.ui.common.markdown

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import com.twent.util.AppLogger
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.twent.R
import com.twent.ui.common.displays.LatexCache
import com.twent.util.markdown.MarkdownNode
import com.twent.util.markdown.MarkdownNodeStable
import com.twent.util.markdown.MarkdownProcessorType
import java.util.concurrent.ConcurrentHashMap
import android.graphics.Typeface
import android.widget.TextView
import ru.noties.jlatexmath.JLatexMathDrawable
import kotlin.math.floor

private const val TAG = "CanvasMarkdownRenderer"
private const val MAX_CANVAS_HEIGHT_PX = 250_000f
private const val MAX_COMPOSE_CONSTRAINT_HEIGHT_PX = 262_000f
private const val TYPEWRITER_WINDOW_MS = 200

private const val FALLBACK_MAX_TEXT_CHARS = 20_000

/**
 * 
 *
 */
@Composable
private fun Modifier.drawOnlyWhenVisible(): Modifier {
    var isVisible by remember { mutableStateOf(false) }
    val view = LocalView.current

    return this
            .onGloballyPositioned { layoutCoordinates ->
                val windowRect = android.graphics.Rect()
                view.getGlobalVisibleRect(windowRect)

                val componentBounds = layoutCoordinates.boundsInWindow()

                val newVisibility = componentBounds.top < windowRect.bottom && componentBounds.bottom > windowRect.top

                if (newVisibility != isVisible) {
                    isVisible = newVisibility
                }
            }
            .drawWithContent {
                if (isVisible) {
                    drawContent()
                }
            }
}

private fun String.trimAll(): String {
    return this.trim { it.isWhitespace() }
}

/**
 */
private object PaintCache {
    private data class PaintKey(
        val colorArgb: Int,
        val textSize: Float,
        val typeface: Typeface
    )
    
    private val paintCache = ConcurrentHashMap<PaintKey, android.graphics.Paint>()
    private val textPaintCache = ConcurrentHashMap<PaintKey, TextPaint>()
    
    fun getPaint(color: Color, textSize: Float, typeface: Typeface): android.graphics.Paint {
        val key = PaintKey(color.toArgb(), textSize, typeface)
        return paintCache.getOrPut(key) {
            android.graphics.Paint().apply {
                this.color = key.colorArgb
                this.textSize = textSize
                this.isAntiAlias = true
                this.typeface = key.typeface
            }
        }
    }
    
    fun getTextPaint(color: Color, textSize: Float, typeface: Typeface): TextPaint {
        val key = PaintKey(color.toArgb(), textSize, typeface)
        return textPaintCache.getOrPut(key) {
            TextPaint().apply {
                this.color = key.colorArgb
                this.textSize = textSize
                this.isAntiAlias = true
                this.typeface = key.typeface
            }
        }
    }
    
    fun clear() {
        paintCache.clear()
        textPaintCache.clear()
    }
}

/**
 */
private fun safeLayoutWidth(width: Int): Int = width.coerceAtLeast(1)

private object LayoutCache {
    private data class LayoutKey(
        val text: String,
        val colorArgb: Int,
        val textSize: Float,
        val width: Int,
        val typeface: Typeface
    )
    
    private val cache = LruCache<LayoutKey, StaticLayout>(100)
    
    fun getLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        color: Color,
        typeface: Typeface
    ): StaticLayout {
        val safeWidth = safeLayoutWidth(width)
        val key = LayoutKey(
            text = text,
            colorArgb = color.toArgb(),
            textSize = paint.textSize,
            width = safeWidth,
            typeface = paint.typeface
        )
        
        return cache.get(key) ?: createStaticLayout(text, paint, safeWidth).also {
            cache.put(key, it)
        }
    }
    
    fun clear() {
        cache.evictAll()
    }
    
    private fun createStaticLayout(text: String, paint: TextPaint, width: Int): StaticLayout {
        val safeWidth = safeLayoutWidth(width)
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
                .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.3f)
                .setIncludePad(false)
                .build()
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(
                text,
                paint,
                safeWidth,
                android.text.Layout.Alignment.ALIGN_NORMAL,
                1.3f,
                0f,
                false
            )
        }
    }
}

/**
 */
private sealed class DrawInstruction {
    data class Text(
        val text: String,
        val x: Float,
        val y: Float,
        val paint: android.graphics.Paint
    ) : DrawInstruction()
    
    data class Line(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val paint: android.graphics.Paint
    ) : DrawInstruction()
    
    data class TextLayout(
        val layout: StaticLayout,
        val x: Float,
        val y: Float,
        val text: CharSequence? = null // addfieldwithstorageSpannable
    ) : DrawInstruction()
}

/**
 */
private data class LayoutResult(
    val height: Float,
    val actualWidth: Float,  // actuallyusingmostlargewide
    val instructions: List<DrawInstruction>
)

/**
 */
private fun extractAccessibleText(instructions: List<DrawInstruction>): String {
    return buildString {
        instructions.forEach { instruction ->
            when (instruction) {
                is DrawInstruction.Text -> {
                    if (isNotEmpty()) append(" ")
                    append(instruction.text)
                }
                is DrawInstruction.TextLayout -> {
                    if (isNotEmpty()) append(" ")
                    if (instruction.text != null) {
                        append(instruction.text.toString())
                    } else {
                        append(instruction.layout.text.toString())
                    }
                }
                is DrawInstruction.Line -> {
                }
            }
        }
    }.trim()
}

/**
 * 
 * 
 */
@Composable
fun CanvasMarkdownNodeRenderer(
    nodeKey: String,
    node: MarkdownNodeStable,
    textColor: Color,
    modifier: Modifier = Modifier,
    onLinkClick: ((String) -> Unit)? = null,
    index: Int,
    xmlRenderer: XmlContentRenderer,
    fillMaxWidth: Boolean = true,
    isLastNode: Boolean = false
) {
    
    val density = LocalDensity.current
    
    val typography = MaterialTheme.typography
    val fontSizes = remember(typography) {
        FontSizes(
            bodyMedium = typography.bodyMedium.fontSize,
            headlineLarge = typography.headlineLarge.fontSize,
            headlineMedium = typography.headlineMedium.fontSize,
            headlineSmall = typography.headlineSmall.fontSize,
            titleLarge = typography.titleLarge.fontSize,
            titleMedium = typography.titleMedium.fontSize,
            titleSmall = typography.titleSmall.fontSize
        )
    }
    
    val currentXmlRenderer = rememberUpdatedState(xmlRenderer)
    val currentOnLinkClick = rememberUpdatedState(onLinkClick)
    
    val content = node.content
    
    renderNodeContent(
        nodeKey = nodeKey,
        node = node,
        content = content,
        textColor = textColor,
        fontSizes = fontSizes,
        density = density,
        modifier = modifier,
        onLinkClick = currentOnLinkClick.value,
        xmlRenderer = currentXmlRenderer.value,
        index = index,
        fillMaxWidth = fillMaxWidth,
        isLastNode = isLastNode
    )
}

private data class FontSizes(
    val bodyMedium: TextUnit,
    val headlineLarge: TextUnit,
    val headlineMedium: TextUnit,
    val headlineSmall: TextUnit,
    val titleLarge: TextUnit,
    val titleMedium: TextUnit,
    val titleSmall: TextUnit
)

@Composable
private fun renderNodeContent(
    nodeKey: String,
    node: MarkdownNodeStable,
    content: String,
    textColor: Color,
    fontSizes: FontSizes,
    density: Density,
    modifier: Modifier,
    onLinkClick: ((String) -> Unit)?,
    xmlRenderer: XmlContentRenderer,
    index: Int,
    fillMaxWidth: Boolean,
    isLastNode: Boolean = false
) {
    val stableNode = remember(content) { node }

    when (stableNode.type) {
        MarkdownProcessorType.HEADER,
        MarkdownProcessorType.PLAIN_TEXT,
        MarkdownProcessorType.ORDERED_LIST,
        MarkdownProcessorType.UNORDERED_LIST -> {
            UnifiedCanvasRenderer(
                nodeKey = nodeKey,
                node = stableNode,
                textColor = textColor,
                bodyMediumSize = fontSizes.bodyMedium,
                headlineLargeSize = fontSizes.headlineLarge,
                headlineMediumSize = fontSizes.headlineMedium,
                headlineSmallSize = fontSizes.headlineSmall,
                titleLargeSize = fontSizes.titleLarge,
                titleMediumSize = fontSizes.titleMedium,
                titleSmallSize = fontSizes.titleSmall,
                density = density,
                modifier = modifier,
                onLinkClick = onLinkClick,
                fillMaxWidth = fillMaxWidth,
                isLastNode = isLastNode
            )
        }
        
        MarkdownProcessorType.CODE_BLOCK -> {
            val codeLines = content.trimAll().lines()
            val firstLine = codeLines.firstOrNull() ?: ""
            val language = if (firstLine.startsWith("```")) {
                firstLine.removePrefix("```").trim()
            } else ""
            
            val codeContent = codeLines
                .dropWhile { it.startsWith("```") }
                .dropLastWhile { it.endsWith("```") }
                .joinToString("\n")
            
            EnhancedCodeBlock(
                code = codeContent,
                language = language,
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        MarkdownProcessorType.TABLE -> {
            EnhancedTableBlock(
                tableContent = content,
                textColor = textColor,
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        MarkdownProcessorType.BLOCK_QUOTE -> {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
                shape = RoundedCornerShape(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(4.dp)
                        )
                        .padding(4.dp)
                ) {
                    val quoteText = content.lines().joinToString("\n") {
                        it.removePrefix("> ").removePrefix(">")
                    }
                    
                    SingleTextCanvas(
                        text = quoteText,
                        textColor = textColor,
                        fontSize = fontSizes.bodyMedium,
                        fontWeight = FontWeight.Normal,
                        density = density,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        
        MarkdownProcessorType.HORIZONTAL_RULE -> {
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            )
        }
        
        MarkdownProcessorType.XML_BLOCK -> {
            xmlRenderer.RenderXmlContent(
                xmlContent = content,
                modifier = Modifier.fillMaxWidth(),
                textColor = textColor
            )
        }
        
        MarkdownProcessorType.PLAN_EXECUTION -> {
            PlanExecutionRenderer(
                content = content,
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        MarkdownProcessorType.IMAGE -> {
            val imageContent = content.trimAll()
            if (isCompleteImageMarkdown(imageContent)) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
                ) {
                    MarkdownImageRenderer(
                        imageMarkdown = imageContent,
                        modifier = Modifier.fillMaxWidth(),
                        maxImageHeight = 140
                    )
                }
            } else {
                SingleTextCanvas(
                    text = content,
                    textColor = textColor,
                    fontSize = fontSizes.bodyMedium,
                    fontWeight = FontWeight.Normal,
                    density = density,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 0.dp)
                )
            }
        }
        
        MarkdownProcessorType.BLOCK_LATEX -> {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                color = Color.Transparent,
                shape = RoundedCornerShape(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 0.dp, horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val latexContent = extractLatexContent(content.trimAll())
                    val horizontalScrollState = rememberScrollState()
                    
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(horizontalScrollState),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        AndroidView(
                            factory = { context ->
                                TextView(context).apply {
                                    text = ""
                                }
                            },
                            update = { textView ->
                                try {
                                    val drawable = LatexCache.getDrawable(
                                        latexContent.trim(),
                                        JLatexMathDrawable.builder(latexContent)
                                            .textSize(14f * textView.resources.displayMetrics.density)
                                            .padding(2)
                                            .background(0x00000000)
                                            .align(JLatexMathDrawable.ALIGN_CENTER)
                                            .color(textColor.toArgb())
                                    )
                                    
                                    drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
                                    textView.setCompoundDrawables(null, drawable, null, null)
                                } catch (e: Exception) {
                                    textView.text = e.message ?: textView.context.getString(R.string.common_render_failed)
                                    textView.setTextColor(textColor.toArgb())
                                    textView.textSize = 16f
                                    textView.typeface = android.graphics.Typeface.MONOSPACE
                                }
                            },
                            modifier = Modifier.wrapContentWidth(unbounded = true)
                        )
                    }
                }
            }
        }
        
        else -> {
            if (content.trimAll().isEmpty()) return
            
            SingleTextCanvas(
                text = content.trimAll(),
                textColor = textColor,
                fontSize = fontSizes.bodyMedium,
                fontWeight = FontWeight.Normal,
                density = density,
                modifier = Modifier.fillMaxWidth().padding(vertical = 0.dp)
            )
        }
    }
}

/**
 */
@Composable
private fun UnifiedCanvasRenderer(
    nodeKey: String,
    node: MarkdownNodeStable,
    textColor: Color,
    bodyMediumSize: TextUnit,
    headlineLargeSize: TextUnit,
    headlineMediumSize: TextUnit,
    headlineSmallSize: TextUnit,
    titleLargeSize: TextUnit,
    titleMediumSize: TextUnit,
    titleSmallSize: TextUnit,
    density: Density,
    modifier: Modifier = Modifier,
    onLinkClick: ((String) -> Unit)?,
    fillMaxWidth: Boolean = true,
    isLastNode: Boolean = false
) {
    val primaryColor = MaterialTheme.colorScheme.primary

    val fontFamily = MaterialTheme.typography.bodyMedium.fontFamily
    val resolver = LocalFontFamilyResolver.current

    val normalTypeface = remember(resolver, fontFamily) {
        (resolver.resolve(fontFamily = fontFamily, fontWeight = FontWeight.Normal).value as? android.graphics.Typeface)
            ?: android.graphics.Typeface.DEFAULT
    }
    val boldTypeface = remember(resolver, fontFamily) {
        (resolver.resolve(fontFamily = fontFamily, fontWeight = FontWeight.Bold).value as? android.graphics.Typeface)
            ?: android.graphics.Typeface.DEFAULT_BOLD
    }

    BoxWithConstraints(modifier = modifier) {
        val localDensity = LocalDensity.current
        val availableWidthPx = with(localDensity) { maxWidth.toPx() }.toInt()
        if (availableWidthPx <= 0) return@BoxWithConstraints

        val enableTypewriter = !nodeKey.startsWith("static-node-") && isLastNode && (node.content.isNotEmpty() || node.children.isNotEmpty()) &&
                (node.type == MarkdownProcessorType.PLAIN_TEXT ||
                        node.type == MarkdownProcessorType.HEADER ||
                        node.type == MarkdownProcessorType.ORDERED_LIST ||
                        node.type == MarkdownProcessorType.UNORDERED_LIST)

        val contentKey = node.content.length

        val layoutResult = remember(contentKey, textColor, availableWidthPx, node.type, normalTypeface, boldTypeface, isLastNode, node.children) {
            calculateLayout(
                node = node,
                textColor = textColor,
                primaryColor = primaryColor,
                bodyMediumSize = bodyMediumSize,
                headlineLargeSize = headlineLargeSize,
                headlineMediumSize = headlineMediumSize,
                headlineSmallSize = headlineSmallSize,
                titleLargeSize = titleLargeSize,
                titleMediumSize = titleMediumSize,
                titleSmallSize = titleSmallSize,
                normalTypeface = normalTypeface,
                boldTypeface = boldTypeface,
                density = localDensity,
                availableWidthPx = availableWidthPx,
                isLastNode = isLastNode
            )
        }

        val revealInstruction = layoutResult.instructions.filterIsInstance<DrawInstruction.TextLayout>().firstOrNull()
        val targetLength = revealInstruction?.layout?.text?.length ?: 0
        val revealAnim = remember(nodeKey) { Animatable(0f) }
        val lastLoggedTargetLength = remember(nodeKey) { mutableStateOf(-1) }
        LaunchedEffect(enableTypewriter) {
            if (!enableTypewriter) {
                revealAnim.snapTo(targetLength.toFloat())
            }
        }
        LaunchedEffect(targetLength, enableTypewriter) {
            val prevTarget = lastLoggedTargetLength.value
            if (prevTarget != -1 && targetLength < prevTarget) {
                AppLogger.w(
                    TAG,
                    "[md-typewriter] nodeKey=$nodeKey targetLength decreased $prevTarget -> $targetLength enableTypewriter=$enableTypewriter type=${node.type.name} children=${node.children.size}"
                )
            }
            lastLoggedTargetLength.value = targetLength

            if (!enableTypewriter) {
                return@LaunchedEffect
            }
            if (targetLength <= 0) {
                AppLogger.w(
                    TAG,
                    "[md-typewriter] nodeKey=$nodeKey targetLength<=0 enableTypewriter=true type=${node.type.name} children=${node.children.size}"
                )
                return@LaunchedEffect
            }
            val current = revealAnim.value
            if (targetLength.toFloat() < current) {
                AppLogger.w(
                    TAG,
                    "[md-typewriter] nodeKey=$nodeKey snap backward current=${current.toInt()} targetLength=$targetLength type=${node.type.name}"
                )
                revealAnim.snapTo(targetLength.toFloat())
            } else {
                val deltaChars = (targetLength - floor(current).toInt()).coerceAtLeast(0)
                if (deltaChars <= 0) {
                    return@LaunchedEffect
                }
                val durationMs = TYPEWRITER_WINDOW_MS
                revealAnim.animateTo(
                    targetValue = targetLength.toFloat(),
                    animationSpec = tween(
                        durationMillis = durationMs,
                        easing = LinearEasing
                    )
                )
            }
        }

        val revealValue = if (enableTypewriter) revealAnim.value else targetLength.toFloat()
        val baseLen = floor(revealValue).toInt().coerceIn(0, targetLength)
        val partial = if (enableTypewriter) {
            (revealValue - baseLen.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        
        val accessibleText = remember(layoutResult.instructions) {
            extractAccessibleText(layoutResult.instructions)
        }
        val safeAccessibleText = remember(accessibleText) {
            if (accessibleText.length > FALLBACK_MAX_TEXT_CHARS) {
                accessibleText.substring(0, FALLBACK_MAX_TEXT_CHARS)
            } else {
                accessibleText
            }
        }
        val maxHeightPx = minOf(MAX_CANVAS_HEIGHT_PX, MAX_COMPOSE_CONSTRAINT_HEIGHT_PX)
        val clampedHeightDp = with(localDensity) {
            layoutResult.height.coerceIn(0f, maxHeightPx).toDp()
        }
        
        SafeMeasureOrFallback(
            fallback = {
                Text(
                    text = safeAccessibleText,
                    color = textColor,
                    maxLines = 200,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        ) {
            Canvas(
                modifier = (if (fillMaxWidth) {
                    Modifier.fillMaxWidth()
                } else {
                    if (layoutResult.actualWidth > 0f) {
                        Modifier.width(with(localDensity) { layoutResult.actualWidth.toDp() })
                    } else {
                        Modifier
                    }
                })
                    .height(clampedHeightDp)
                    .semantics {
                        contentDescription = safeAccessibleText
                    }
                    .pointerInput(layoutResult.instructions, onLinkClick) {
                        awaitEachGesture {
                            val down = awaitPointerEvent(PointerEventPass.Initial).changes.first()
                            val downTime = System.currentTimeMillis()
                            val downPosition = down.position
                            
                            val up = awaitPointerEvent(PointerEventPass.Initial).changes.first()
                            val upTime = System.currentTimeMillis()
                            val upPosition = up.position
                            
                            val isTap = (upTime - downTime) < 500 && // whenbetweensmallat500ms
                                        (upPosition - downPosition).getDistance() < 10f // smallat10px
                            
                            if (isTap) {
                                var clickedLink = false
                                layoutResult.instructions.forEach { instruction ->
                                    if (instruction is DrawInstruction.TextLayout) {
                                        val layout = instruction.layout
                                        val text = instruction.text
                                        if (text is Spanned) {
                                            val bounds = android.graphics.RectF(
                                                instruction.x,
                                                instruction.y,
                                                instruction.x + layout.width,
                                                instruction.y + layout.height
                                            )
                                            if (bounds.contains(upPosition.x, upPosition.y)) {
                                                val relativeX = upPosition.x - instruction.x
                                                val relativeY = upPosition.y - instruction.y
                                                val line = layout.getLineForVertical(relativeY.toInt())
                                                val lineOffset = layout.getOffsetForHorizontal(line, relativeX)

                                                val spans = text.getSpans(lineOffset, lineOffset, URLSpan::class.java)
                                                spans.firstOrNull()?.let { span ->
                                                    onLinkClick?.invoke(span.url)
                                                    clickedLink = true
                                                }
                                            }
                                        }
                                    }
                                }
                                
                                if (clickedLink) {
                                    up.consume()
                                }
                            }
                        }
                    }
            ) {
                drawIntoCanvas { canvas ->
                    val clipBounds = android.graphics.Rect()
                    canvas.nativeCanvas.getClipBounds(clipBounds)

                    layoutResult.instructions.forEach { instruction ->
                        when (instruction) {
                            is DrawInstruction.Text -> {
                                val textTop = instruction.y - instruction.paint.textSize
                                val textBottom = instruction.y + instruction.paint.descent()

                                if (textBottom >= clipBounds.top && textTop <= clipBounds.bottom) {
                                    canvas.nativeCanvas.drawText(
                                        instruction.text,
                                        instruction.x,
                                        instruction.y,
                                        instruction.paint
                                    )
                                }
                            }
                            is DrawInstruction.Line -> {
                                val lineTop = minOf(instruction.startY, instruction.endY)
                                val lineBottom = maxOf(instruction.startY, instruction.endY)

                                if (lineBottom >= clipBounds.top && lineTop <= clipBounds.bottom) {
                                    canvas.nativeCanvas.drawLine(
                                        instruction.startX,
                                        instruction.startY,
                                        instruction.endX,
                                        instruction.endY,
                                        instruction.paint
                                    )
                                }
                            }
                            is DrawInstruction.TextLayout -> {
                                val layoutTop = instruction.y
                                val layoutBottom = instruction.y + instruction.layout.height

                                if (layoutBottom >= clipBounds.top && layoutTop <= clipBounds.bottom) {
                                    canvas.nativeCanvas.save()
                                    canvas.nativeCanvas.translate(instruction.x, instruction.y)

                                    if (enableTypewriter && revealInstruction === instruction && targetLength > 0 && baseLen < targetLength) {
                                        val layout = instruction.layout

                                        val offsetForLine = baseLen.coerceIn(0, (targetLength - 1).coerceAtLeast(0))
                                        val line = layout.getLineForOffset(offsetForLine)
                                        val lineTopPx = layout.getLineTop(line).toFloat()
                                        val lineBottomPx = layout.getLineBottom(line).toFloat()

                                        val safeBaseLen = baseLen.coerceIn(0, targetLength)
                                        val safeNextLen = (baseLen + 1).coerceAtMost(targetLength)
                                        val x0 = layout.getPrimaryHorizontal(safeBaseLen)
                                        
                                        val lineOfNext = if (safeNextLen < layout.text.length) layout.getLineForOffset(safeNextLen) else line
                                        val x1 = if (lineOfNext != line) {
                                            val charWidthMeasured = layout.paint.measureText(layout.text, safeBaseLen, safeNextLen)
                                            if (layout.getParagraphDirection(line) == android.text.Layout.DIR_RIGHT_TO_LEFT) {
                                                x0 - charWidthMeasured
                                            } else {
                                                x0 + charWidthMeasured
                                            }
                                        } else {
                                            layout.getPrimaryHorizontal(safeNextLen)
                                        }

                                        val charMinX = minOf(x0, x1)
                                        val charMaxX = maxOf(x0, x1)
                                        val charWidth = (charMaxX - charMinX).coerceAtLeast(0f)

                                        val visibleRight = (charMinX + charWidth * partial).coerceIn(charMinX, charMaxX)

                                        canvas.nativeCanvas.save()
                                        canvas.nativeCanvas.clipRect(0f, 0f, layout.width.toFloat(), lineTopPx)
                                        layout.draw(canvas.nativeCanvas)
                                        canvas.nativeCanvas.restore()

                                        canvas.nativeCanvas.save()
                                        canvas.nativeCanvas.clipRect(0f, lineTopPx, charMinX, lineBottomPx)
                                        layout.draw(canvas.nativeCanvas)
                                        canvas.nativeCanvas.restore()

                                        if (charWidth > 0.01f) {
                                            val alphaInt = (partial * 255f).toInt().coerceIn(0, 255)
                                            canvas.nativeCanvas.save()
                                            canvas.nativeCanvas.clipRect(charMinX, lineTopPx, visibleRight, lineBottomPx)
                                            canvas.nativeCanvas.saveLayerAlpha(charMinX, lineTopPx, visibleRight, lineBottomPx, alphaInt)
                                            layout.draw(canvas.nativeCanvas)
                                            canvas.nativeCanvas.restore()
                                            canvas.nativeCanvas.restore()
                                        }
                                    } else {
                                        instruction.layout.draw(canvas.nativeCanvas)
                                    }
                                    canvas.nativeCanvas.restore()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 */
private inline fun calculateActualWidth(
    layout: StaticLayout,
    offsetX: Float = 0f,
    availableWidthPx: Int
): Float {
    var maxWidth = 0f
    for (line in 0 until layout.lineCount) {
        val lineWidth = offsetX + layout.getLineWidth(line)
        maxWidth = maxOf(maxWidth, lineWidth)
        if (lineWidth >= availableWidthPx) break
    }
    return maxWidth
}

/**
 */
private fun calculateLayout(
    node: MarkdownNodeStable,
    textColor: Color,
    primaryColor: Color,
    bodyMediumSize: TextUnit,
    headlineLargeSize: TextUnit,
    headlineMediumSize: TextUnit,
    headlineSmallSize: TextUnit,
    titleLargeSize: TextUnit,
    titleMediumSize: TextUnit,
    titleSmallSize: TextUnit,
    normalTypeface: Typeface,
    boldTypeface: Typeface,
    density: Density,
    availableWidthPx: Int,
    isLastNode: Boolean = false,
    disableLayoutCache: Boolean = false,
    typewriterTailAlpha: Float = 1f
): LayoutResult {
    if (availableWidthPx <= 0) return LayoutResult(0f, 0f, emptyList())

    val safeAvailableWidthPx = safeLayoutWidth(availableWidthPx)
    val content = node.content
    val instructions = mutableListOf<DrawInstruction>()
    var currentY = 0f
    var maxWidth = 0f  // actuallyusingmostlargewide
    
    when (node.type) {
        MarkdownProcessorType.HEADER -> {
            val level = determineHeaderLevel(content)
            val headerText = content.trimStart('#', ' ').trimAll()
            
            val fontSize = when (level) {
                1 -> headlineMediumSize  // ：headlineLargeSize
                2 -> headlineSmallSize   // ：headlineMediumSize
                3 -> titleLargeSize      // ：headlineSmallSize
                4 -> titleMediumSize     // ：titleLargeSize
                5 -> titleSmallSize      // ：titleMediumSize
                else -> bodyMediumSize   // ：titleSmallSize
            }
            
            val topPadding = when (level) {
                1 -> 12f  // ：8f
                2 -> 10f  // ：6f
                3 -> 8f   // ：4f
                else -> 6f // ：3f
            } * density.density
            
            val bottomPadding = when (level) {
                1, 2 -> 4f  // ：2f
                else -> 2f  // ：1f
            }
            val bottomPaddingPx = bottomPadding * density.density
            
            currentY += topPadding
            
            val textSizePx = with(density) { fontSize.toPx() }
            val textPaint = PaintCache.getTextPaint(textColor, textSizePx, boldTypeface)

            val layout = if (node.children.isNotEmpty()) {
                val modifiedChildren = node.children.toMutableList()
                val firstChild = modifiedChildren[0]
                val newContent = firstChild.content.trimStart('#', ' ')
                val newFirstChild = MarkdownNodeStable(firstChild.type, content = newContent, children = firstChild.children)
                modifiedChildren[0] = newFirstChild
                
                val spannable = buildSpannableFromChildren(
                    modifiedChildren, 
                    textColor, 
                    primaryColor,
                    density = density,
                    fontSize = fontSize
                )
                createStaticLayout(spannable, textPaint, safeAvailableWidthPx)
            } else {
                LayoutCache.getLayout(headerText, textPaint, safeAvailableWidthPx, textColor, boldTypeface)
            }
            
            instructions.add(DrawInstruction.TextLayout(layout, 0f, currentY, layout.text))
            currentY += layout.height
            maxWidth = maxOf(maxWidth, calculateActualWidth(layout, 0f, safeAvailableWidthPx))
            
            if (!isLastNode) {
                currentY += bottomPaddingPx
            }
        }
        
        MarkdownProcessorType.ORDERED_LIST -> {
            val itemContent = content.trimAll()
            val numberMatch = Regex("""^(\d+)\.\s*""").find(itemContent)
            val numberStr = numberMatch?.groupValues?.getOrNull(1) ?: ""
            val itemText = numberMatch?.let { 
                val startIndex = (it.range.last + 1).coerceAtMost(itemContent.length)
                itemContent.substring(startIndex)
            } ?: itemContent
            
            val startPadding = 4f * density.density
            val markerEndPadding = 4f * density.density
            
            val textSizePx = with(density) { bodyMediumSize.toPx() }
            val boldPaint = PaintCache.getPaint(textColor, textSizePx, boldTypeface)
            val textPaint = PaintCache.getTextPaint(textColor, textSizePx, normalTypeface)
            
            val markerWidth = boldPaint.measureText("$numberStr.")
            val contentX = startPadding + markerWidth + markerEndPadding
            
            val markerY = currentY + textSizePx
            instructions.add(DrawInstruction.Text("$numberStr.", startPadding, markerY, boldPaint))
            
            val contentWidth = (safeAvailableWidthPx - contentX.toInt()).coerceAtLeast(1)
            
            val layout = if (node.children.isNotEmpty()) {
                val modifiedChildren = node.children.toMutableList()
                val firstChild = modifiedChildren[0]
                val newContent = numberMatch?.let {
                    val startIndex = (it.range.last + 1).coerceAtMost(firstChild.content.length)
                    firstChild.content.substring(startIndex)
                } ?: firstChild.content
                val newFirstChild = MarkdownNodeStable(firstChild.type, content = newContent, children = firstChild.children)
                modifiedChildren[0] = newFirstChild
                
                val spannable = buildSpannableFromChildren(
                    modifiedChildren, 
                    textColor, 
                    primaryColor,
                    density = density,
                    fontSize = bodyMediumSize
                )
                createStaticLayout(spannable, textPaint, contentWidth)
            } else {
                LayoutCache.getLayout(itemText, textPaint, contentWidth, textColor, normalTypeface)
            }
            instructions.add(DrawInstruction.TextLayout(layout, contentX, currentY, layout.text))
            currentY += layout.height
            maxWidth = maxOf(maxWidth, calculateActualWidth(layout, contentX, safeAvailableWidthPx))
            
            if (!isLastNode) {
                currentY += 2f * density.density
            }
        }
        
        MarkdownProcessorType.UNORDERED_LIST -> {
            val itemContent = content.trimAll()
            val markerMatch = Regex("""^[-*+]\s+""").find(itemContent)
            val itemText = markerMatch?.let { 
                val startIndex = (it.range.last + 1).coerceAtMost(itemContent.length)
                itemContent.substring(startIndex)
            } ?: itemContent
            
            val startPadding = 4f * density.density
            val markerEndPadding = 4f * density.density
            
            val textSizePx = with(density) { bodyMediumSize.toPx() }
            val boldPaint = PaintCache.getPaint(textColor, textSizePx, boldTypeface)
            val textPaint = PaintCache.getTextPaint(textColor, textSizePx, normalTypeface)
            
            val markerWidth = boldPaint.measureText("•")
            val contentX = startPadding + markerWidth + markerEndPadding
            
            val markerY = currentY + textSizePx + (1f * density.density)
            instructions.add(DrawInstruction.Text("•", startPadding, markerY, boldPaint))
            
            val contentWidth = (safeAvailableWidthPx - contentX.toInt()).coerceAtLeast(1)
            
            val layout = if (node.children.isNotEmpty()) {
                val modifiedChildren = node.children.toMutableList()
                val firstChild = modifiedChildren[0]
                val newContent = markerMatch?.let {
                    val startIndex = (it.range.last + 1).coerceAtMost(firstChild.content.length)
                    firstChild.content.substring(startIndex)
                } ?: firstChild.content
                val newFirstChild = MarkdownNodeStable(firstChild.type, content = newContent, children = firstChild.children)
                modifiedChildren[0] = newFirstChild
                
                val spannable = buildSpannableFromChildren(
                    modifiedChildren, 
                    textColor, 
                    primaryColor,
                    density = density,
                    fontSize = bodyMediumSize
                )
                createStaticLayout(spannable, textPaint, contentWidth)
            } else {
                LayoutCache.getLayout(itemText, textPaint, contentWidth, textColor, normalTypeface)
            }
            instructions.add(DrawInstruction.TextLayout(layout, contentX, currentY, layout.text))
            currentY += layout.height
            maxWidth = maxOf(maxWidth, calculateActualWidth(layout, contentX, safeAvailableWidthPx))
            
            if (!isLastNode) {
                currentY += 2f * density.density
            }
        }
        
        MarkdownProcessorType.PLAIN_TEXT -> {
            if (content.trimAll().isEmpty()) return LayoutResult(0f, 0f, emptyList())
            
            val textSizePx = with(density) { bodyMediumSize.toPx() }
            val textPaint = PaintCache.getTextPaint(textColor, textSizePx, normalTypeface)
            
            val layout = if (node.children.isNotEmpty()) {
                val spannable = buildSpannableFromChildren(
                    node.children, 
                    textColor, 
                    primaryColor,
                    density = density,
                    fontSize = bodyMediumSize
                )
                createStaticLayout(spannable, textPaint, safeAvailableWidthPx)
            } else {
                if (disableLayoutCache) {
                    val trimmed = content.trimAll()
                    val tail = typewriterTailAlpha.coerceIn(0f, 1f)
                    if (tail < 0.999f && trimmed.isNotEmpty()) {
                        val spannable = SpannableStringBuilder(trimmed)
                        val lastIndex = spannable.length - 1
                        val fadedColor = textColor.copy(alpha = textColor.alpha * tail)
                        spannable.setSpan(
                            ForegroundColorSpan(fadedColor.toArgb()),
                            lastIndex,
                            lastIndex + 1,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        createStaticLayout(spannable, textPaint, safeAvailableWidthPx)
                    } else {
                        createStaticLayout(trimmed, textPaint, safeAvailableWidthPx)
                    }
                } else {
                    LayoutCache.getLayout(content.trimAll(), textPaint, safeAvailableWidthPx, textColor, normalTypeface)
                }
            }

            instructions.add(DrawInstruction.TextLayout(layout, 0f, currentY, layout.text))
            currentY += layout.height
            maxWidth = maxOf(maxWidth, calculateActualWidth(layout, 0f, safeAvailableWidthPx))
            
            if (!isLastNode) {
                currentY += 6f * density.density
            }
        }
        
        else -> {
        }
    }
    
    return LayoutResult(currentY, maxWidth, instructions)
}

/**
 */
private fun buildSpannableFromChildren(
    children: List<MarkdownNodeStable>,
    textColor: Color,
    primaryColor: Color,
    density: Density? = null,
    fontSize: TextUnit? = null
): SpannableStringBuilder {
    val builder = SpannableStringBuilder()
    
    children.forEach { child ->
        val content = child.content
        
        when (child.type) {
            MarkdownProcessorType.LINK -> {
                val linkText = extractLinkText(content)
                val linkUrl = extractLinkUrl(content)
                val start = builder.length
                builder.append(linkText)
                val end = builder.length
                builder.setSpan(URLSpan(linkUrl), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(ForegroundColorSpan(primaryColor.toArgb()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            MarkdownProcessorType.BOLD -> {
                val start = builder.length
                builder.append(content)
                val end = builder.length
                builder.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            MarkdownProcessorType.ITALIC -> {
                val start = builder.length
                builder.append(content)
                val end = builder.length
                builder.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            MarkdownProcessorType.INLINE_LATEX -> {
                val latexContent = extractLatexContent(content.trimAll())
                
                if (density != null && fontSize != null) {
                    try {
                        val textSizePx = with(density) { fontSize.toPx() }
                        val drawable = LatexCache.getDrawable(
                            latexContent,
                            JLatexMathDrawable.builder(latexContent)
                                .textSize(textSizePx)
                                .padding(2)
                                .color(textColor.toArgb())
                                .background(0x00000000)
                                .align(JLatexMathDrawable.ALIGN_LEFT)
                        )
                        
                        drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
                        
                        val start = builder.length
                        builder.append(" ")  // 
                        val end = builder.length
                        builder.setSpan(
                            ImageSpan(drawable, ImageSpan.ALIGN_BASELINE),
                            start,
                            end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    } catch (e: Exception) {
                        AppLogger.e("CanvasMarkdown", "innerLaTeXfailed: $latexContent", e)
                        val start = builder.length
                        builder.append("[$latexContent]")
                        val end = builder.length
                        builder.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        builder.setSpan(ForegroundColorSpan(primaryColor.toArgb()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                } else {
                    val start = builder.length
                    builder.append("[$latexContent]")
                    val end = builder.length
                    builder.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    builder.setSpan(ForegroundColorSpan(primaryColor.toArgb()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            MarkdownProcessorType.INLINE_CODE -> {
                val start = builder.length
                builder.append(content)
                val end = builder.length
                builder.setSpan(StyleSpan(Typeface.MONOSPACE.style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(ForegroundColorSpan(textColor.toArgb()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            else -> { // PLAIN_TEXT etc.
                builder.append(content)
            }
        }
    }
    return builder
}

/**
 */
@Composable
private fun SingleTextCanvas(
    text: String,
    textColor: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    density: Density,
    modifier: Modifier = Modifier
) {
    if (text.isEmpty()) return

    val fontFamily = MaterialTheme.typography.bodyMedium.fontFamily
    val resolver = LocalFontFamilyResolver.current
    val typeface = remember(resolver, fontFamily, fontWeight) {
        (resolver.resolve(fontFamily = fontFamily, fontWeight = fontWeight).value as? android.graphics.Typeface)
            ?: if (fontWeight == FontWeight.Bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    BoxWithConstraints(modifier = modifier) {
        val localDensity = LocalDensity.current
        val availableWidthPxRaw = with(localDensity) { maxWidth.toPx() }.toInt()
        if (availableWidthPxRaw <= 0) return@BoxWithConstraints
        val availableWidthPx = safeLayoutWidth(availableWidthPxRaw)
        val textSizePx = with(localDensity) { fontSize.toPx() }
        
        val textPaint = remember(textColor, textSizePx, typeface) {
            PaintCache.getTextPaint(textColor, textSizePx, typeface)
        }
        
        val layout = remember(text, textPaint, availableWidthPx, textColor, typeface) {
            LayoutCache.getLayout(text, textPaint, availableWidthPx, textColor, typeface)
        }
        
        val totalHeight = layout.height.toFloat()
        val maxHeightPx = minOf(MAX_CANVAS_HEIGHT_PX, MAX_COMPOSE_CONSTRAINT_HEIGHT_PX)
        val clampedHeightDp = with(localDensity) {
            totalHeight.coerceIn(0f, maxHeightPx).toDp()
        }

        val safeText = remember(text) {
            if (text.length > FALLBACK_MAX_TEXT_CHARS) {
                text.substring(0, FALLBACK_MAX_TEXT_CHARS)
            } else {
                text
            }
        }

        SafeMeasureOrFallback(
            fallback = {
                Text(
                    text = safeText,
                    color = textColor,
                    maxLines = 200,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(clampedHeightDp)
                    .semantics {
                        contentDescription = text
                    }
            ) {
                drawIntoCanvas { canvas ->
                    val clipBounds = android.graphics.Rect()
                    canvas.nativeCanvas.getClipBounds(clipBounds)
                    
                    if (totalHeight >= clipBounds.top && 0f <= clipBounds.bottom) {
                        layout.draw(canvas.nativeCanvas)
                    }
                }
            }
        }
    }
}

@Composable
private fun SafeMeasureOrFallback(
    fallback: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Layout(
        content = {
            Box { content() }
            Box { fallback() }
        }
    ) { measurables, constraints ->
        val primary = measurables[0]
        val fallbackMeasurable = measurables[1]
        try {
            val placeable = primary.measure(constraints)
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(0, 0)
            }
        } catch (t: Throwable) {
            AppLogger.e(TAG, "Markdown renderer measure failed, fallback to text", t)
            val placeable = fallbackMeasurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(0, 0)
            }
        }
    }
}

/**
 */
private fun determineHeaderLevel(content: String): Int {
    val headerPrefix = content.takeWhile { it == '#' }
    return headerPrefix.length.coerceIn(1, 6)
}

/**
 */
private fun extractLatexContent(content: String): String {
    return when {
        content.startsWith("$$") && content.endsWith("$$") -> content.removeSurrounding("$$")
        content.startsWith("\\[") && content.endsWith("\\]") -> content.removeSurrounding("\\[", "\\]")
        content.startsWith("$") && content.endsWith("$") -> content.removeSurrounding("$")
        content.startsWith("\\(") && content.endsWith("\\)") -> content.removeSurrounding("\\(", "\\)")
        else -> content
    }
}

private fun createStaticLayout(text: CharSequence, paint: TextPaint, width: Int): StaticLayout {
    val safeWidth = safeLayoutWidth(width)
    return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
        StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.3f)
            .setIncludePad(false)
            .build()
    } else {
        @Suppress("DEPRECATION")
        StaticLayout(
            text,
            paint,
            safeWidth,
            android.text.Layout.Alignment.ALIGN_NORMAL,
            1.3f,
            0f,
            false
        )
    }
}
