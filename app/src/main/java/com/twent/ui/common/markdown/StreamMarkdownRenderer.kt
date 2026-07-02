package com.twent.ui.common.markdown

import com.twent.util.AppLogger
import android.widget.ImageView
import androidx.collection.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import com.twent.R
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.twent.ui.common.displays.LatexCache
import com.twent.util.markdown.MarkdownNode
import com.twent.util.markdown.MarkdownNodeStable
import com.twent.util.markdown.MarkdownProcessorType
import com.twent.util.markdown.SmartString
import com.twent.util.stream.Stream
import com.twent.util.stream.StreamInterceptor
import com.twent.util.stream.splitBy as streamSplitBy
import com.twent.util.stream.stream
import com.twent.util.streamnative.nativeMarkdownSplitByBlock
import com.twent.util.streamnative.nativeMarkdownSplitByInline
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.noties.jlatexmath.JLatexMathDrawable

private const val TAG = "MarkdownRenderer"
private const val RENDER_INTERVAL_MS = 200L // between 0.2 
private const val FADE_IN_DURATION_MS = 800 // whenbetween

/**
 * Converts a mutable [MarkdownNode] to an immutable, stable [MarkdownNodeStable].
 * This function is recursive and converts the entire node tree.
 */
private fun MarkdownNode.toStableNode(): MarkdownNodeStable {
    return MarkdownNodeStable(
        type = this.type,
        content = this.content.toString(),
        children = this.children.map { it.toStableNode() }
    )
}

interface XmlContentRenderer {
    @Composable fun RenderXmlContent(xmlContent: String, modifier: Modifier, textColor: Color)
}

class DefaultXmlRenderer : XmlContentRenderer {
    @Composable
    override fun RenderXmlContent(xmlContent: String, modifier: Modifier, textColor: Color) {
        val xmlBlockDesc = stringResource(R.string.xml_block)
        
        Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .semantics { contentDescription = xmlBlockDesc },
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.1f),
                shape = RoundedCornerShape(4.dp)
        ) {
            Column(
                    modifier =
                            Modifier.fillMaxWidth()
                                    .padding(2.dp)
                                    .border(
                                            width = 1.dp,
                                            color =
                                                    MaterialTheme.colorScheme.outline.copy(
                                                            alpha = 0.5f
                                                    ),
                                            shape = RoundedCornerShape(2.dp)
                                    )
                                    .padding(8.dp)
            ) {
                Text(
                        text = stringResource(R.string.xml_content),
                        style = MaterialTheme.typography.titleSmall,
                        color = textColor,
                        fontWeight = FontWeight.Bold
                )

                Text(
                        text = xmlContent,
                        style =
                                MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = FontFamily.Monospace
                                ),
                        color = textColor,
                        modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

private fun String.trimAll(): String {
    return this.trim { it.isWhitespace() }
}

/**
 */
@Stable
class StreamMarkdownRendererState {
    val nodes = mutableStateListOf<MarkdownNode>()
    val renderNodes = mutableStateListOf<MarkdownNodeStable>()
    val nodeAnimationStates = mutableStateMapOf<String, Boolean>()
    val conversionCache = mutableStateMapOf<Int, Pair<Int, MarkdownNodeStable>>()
    val collectedContent = SmartString()
    var rendererId: String = ""
        private set
    
    /**
     */
    fun updateRendererId(id: String) {
        rendererId = id
    }
    
    /**
     */
    fun reset() {
        nodes.clear()
        renderNodes.clear()
        nodeAnimationStates.clear()
        conversionCache.clear()
        collectedContent.clear()
    }
}

@Composable
fun StreamMarkdownRenderer(
        markdownStream: Stream<Char>,
        modifier: Modifier = Modifier,
        textColor: Color = LocalContentColor.current,
        backgroundColor: Color = MaterialTheme.colorScheme.surface,
        onLinkClick: ((String) -> Unit)? = null,
        xmlRenderer: XmlContentRenderer = remember { DefaultXmlRenderer() },
        nodeGrouper: MarkdownNodeGrouper = NoopMarkdownNodeGrouper,
        state: StreamMarkdownRendererState? = null,
        fillMaxWidth: Boolean = true
) {
    val rendererState = state ?: remember { StreamMarkdownRendererState() }
    
    val nodes = rendererState.nodes
    val renderNodes = rendererState.renderNodes
    val nodeAnimationStates = rendererState.nodeAnimationStates
    val scope = rememberCoroutineScope()
    val conversionCache = rendererState.conversionCache

    val rendererId = remember(markdownStream) { 
        val id = "renderer-${System.identityHashCode(markdownStream)}"
        rendererState.updateRendererId(id)
        id
    }

    val interceptedStream =
            remember(markdownStream) {
                val processor =
                        StreamInterceptor<Char, Char>(
                                sourceStream = markdownStream,
                                onEach = { it } // usingsimplesimplefunction，backagainsettings
                        )

                val batchUpdater =
                        BatchNodeUpdater(
                                nodes = nodes,
                                renderNodes = renderNodes,
                                conversionCache = conversionCache,
                                nodeAnimationStates = nodeAnimationStates,
                                rendererId = rendererId,
                                isInterceptedStream = processor.interceptedStream,
                                scope = scope
                        )

                processor.setOnEach { char ->
                    rendererState.collectedContent + char
                    batchUpdater.startBatchUpdates()
                    char
                }

                processor.interceptedStream
            }

    LaunchedEffect(interceptedStream) {

        nodes.clear()
        renderNodes.clear()
        rendererState.collectedContent.clear()

        try {
            interceptedStream.nativeMarkdownSplitByBlock(flushIntervalMs = RENDER_INTERVAL_MS).collect { blockGroup ->
                val blockType = blockGroup.tag ?: MarkdownProcessorType.PLAIN_TEXT

                if (blockType == MarkdownProcessorType.HORIZONTAL_RULE) {
                    nodes.add(MarkdownNode(type = blockType, initialContent = "---"))
                    return@collect
                }

                val isLatexBlock = blockType == MarkdownProcessorType.BLOCK_LATEX
                val tempBlockType =
                    if (isLatexBlock) MarkdownProcessorType.PLAIN_TEXT else blockType

                val isInlineContainer =
                    tempBlockType != MarkdownProcessorType.CODE_BLOCK &&
                        tempBlockType != MarkdownProcessorType.BLOCK_LATEX &&
                        tempBlockType != MarkdownProcessorType.XML_BLOCK &&
                        tempBlockType != MarkdownProcessorType.PLAN_EXECUTION

                val newNode = MarkdownNode(type = tempBlockType)
                nodes.add(newNode)
                val nodeIndex = nodes.lastIndex

                if (isInlineContainer) {
                    var lastCharWasNewline = false

                    blockGroup.stream.nativeMarkdownSplitByInline(flushIntervalMs = RENDER_INTERVAL_MS).collect { inlineGroup ->
                        val originalInlineType = inlineGroup.tag ?: MarkdownProcessorType.PLAIN_TEXT
                        val isInlineLatex = originalInlineType == MarkdownProcessorType.INLINE_LATEX
                        val tempInlineType =
                            if (isInlineLatex) MarkdownProcessorType.PLAIN_TEXT else originalInlineType

                        var childNode: MarkdownNode? = null

                        inlineGroup.stream.collect { str ->
                            val isCurrentCharNewline = str == "\n" || str == "\r\n" || str == "\r"
                            if (isCurrentCharNewline) {
                                lastCharWasNewline = true
                                return@collect
                            }

                            if (childNode == null) {
                                childNode = MarkdownNode(type = tempInlineType)
                                newNode.children.add(childNode!!)
                            }

                            if (lastCharWasNewline) {
                                if (newNode.content.isNotEmpty()) {
                                    newNode.content + ("\n" + str)
                                    childNode!!.content + ("\n" + str)
                                } else {
                                    newNode.content + str
                                    childNode!!.content + str
                                }
                                lastCharWasNewline = false
                            } else {
                                newNode.content + str
                                childNode!!.content + str
                            }

                            lastCharWasNewline = isCurrentCharNewline
                        }

                        if (isInlineLatex && childNode != null) {
                            val latexContent = childNode!!.content.toString()
                            val latexChildNode =
                                MarkdownNode(type = MarkdownProcessorType.INLINE_LATEX, initialContent = latexContent)
                            val childIndex = newNode.children.lastIndexOf(childNode)
                            if (childIndex != -1) {
                                newNode.children[childIndex] = latexChildNode
                            }
                        }

                        if (childNode != null &&
                            childNode!!.content.toString().trimAll().isEmpty() &&
                            originalInlineType == MarkdownProcessorType.PLAIN_TEXT
                        ) {
                            val lastIndex = newNode.children.lastIndex
                            if (lastIndex >= 0 && newNode.children[lastIndex] == childNode) {
                                newNode.children.removeAt(lastIndex)
                            }
                        }
                    }
                } else {
                    blockGroup.stream.collect { contentChunk ->
                        newNode.content + contentChunk
                    }
                }

                if (isLatexBlock) {
                    val latexContent = newNode.content.toString()
                    val latexNode =
                        MarkdownNode(type = MarkdownProcessorType.BLOCK_LATEX, initialContent = latexContent)
                    nodes[nodeIndex] = latexNode
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "【stream】Markdownstreamprocessexception: ${e.message}", e)
        } finally {
            synchronizeRenderNodes(nodes, renderNodes, conversionCache, nodeAnimationStates, rendererId, scope)
        }
    }

    Surface(modifier = modifier, color = Color.Transparent, shape = RoundedCornerShape(4.dp)) {
        key(rendererId) {
            UnifiedMarkdownCanvas(
                nodes = renderNodes,
                rendererId = rendererId,
                nodeAnimationStates = nodeAnimationStates,
                textColor = textColor,
                onLinkClick = onLinkClick,
                xmlRenderer = xmlRenderer,
                nodeGrouper = nodeGrouper,
                modifier = if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier,
                fillMaxWidth = fillMaxWidth
            )
        }
    }
}

/** A cache for parsed markdown nodes to improve performance. */
private object MarkdownNodeCache {
    // Cache up to 100 parsed messages
    private val cache = LruCache<String, List<MarkdownNode>>(100)

    fun get(key: String): List<MarkdownNode>? {
        return cache.get(key)
    }

    fun put(key: String, value: List<MarkdownNode>) {
        cache.put(key, value)
    }
}

@Composable
fun StreamMarkdownRenderer(
        content: String,
        modifier: Modifier = Modifier,
        textColor: Color = LocalContentColor.current,
        backgroundColor: Color = MaterialTheme.colorScheme.surface,
        onLinkClick: ((String) -> Unit)? = null,
        xmlRenderer: XmlContentRenderer = remember { DefaultXmlRenderer() },
        nodeGrouper: MarkdownNodeGrouper = NoopMarkdownNodeGrouper,
        state: StreamMarkdownRendererState? = null,
        fillMaxWidth: Boolean = true
) {
    val rendererState = state ?: remember(content) { StreamMarkdownRendererState() }
    
    val rendererId = remember(content) { 
        val id = "static-renderer-${content.hashCode()}"
        rendererState.updateRendererId(id)
        id
    }

    val nodes = rendererState.nodes
    val renderNodes = rendererState.renderNodes
    val nodeAnimationStates = rendererState.nodeAnimationStates
    val scope = rememberCoroutineScope()
    val conversionCache = rendererState.conversionCache

    LaunchedEffect(content) {
        val collectedContentStr = rendererState.collectedContent.toString()
        if (collectedContentStr == content && nodes.isNotEmpty()) {
            return@LaunchedEffect
        }
        
        val cachedNodes = MarkdownNodeCache.get(content)

        if (cachedNodes != null) {
            nodes.clear()
            nodes.addAll(cachedNodes)
            renderNodes.clear()
            renderNodes.addAll(cachedNodes.map { it.toStableNode() })
            val newStates = mutableMapOf<String, Boolean>()
            cachedNodes.forEachIndexed { index, node ->
                val nodeKey = "static-node-$rendererId-$index"
                newStates[nodeKey] = true
            }
            nodeAnimationStates.putAll(newStates)
            return@LaunchedEffect
        }

        launch(Dispatchers.IO) {
            try {
                val parsedNodes = mutableListOf<MarkdownNode>()

                stream { emit(content) }.nativeMarkdownSplitByBlock().collect { blockGroup ->
                    val blockType = blockGroup.tag ?: MarkdownProcessorType.PLAIN_TEXT

                    if (blockType == MarkdownProcessorType.HORIZONTAL_RULE) {
                        parsedNodes.add(MarkdownNode(type = blockType, initialContent = "---"))
                        return@collect
                    }

                    val isLatexBlock = blockType == MarkdownProcessorType.BLOCK_LATEX
                    val tempBlockType =
                        if (isLatexBlock) MarkdownProcessorType.PLAIN_TEXT else blockType

                    val isInlineContainer =
                        tempBlockType != MarkdownProcessorType.CODE_BLOCK &&
                            tempBlockType != MarkdownProcessorType.BLOCK_LATEX &&
                            tempBlockType != MarkdownProcessorType.XML_BLOCK &&
                            tempBlockType != MarkdownProcessorType.PLAN_EXECUTION

                    val newNode = MarkdownNode(type = tempBlockType)
                    parsedNodes.add(newNode)
                    val nodeIndex = parsedNodes.lastIndex

                    if (isInlineContainer) {
                        val blockTextBuilder = StringBuilder()
                        blockGroup.stream.collect { s ->
                            blockTextBuilder.append(s)
                        }
                        val blockText = blockTextBuilder.toString()

                        var lastCharWasNewline = false

                        stream { emit(blockText) }.nativeMarkdownSplitByInline().collect { inlineGroup ->
                            val originalInlineType = inlineGroup.tag ?: MarkdownProcessorType.PLAIN_TEXT
                            val isInlineLatex = originalInlineType == MarkdownProcessorType.INLINE_LATEX
                            val tempInlineType =
                                if (isInlineLatex) MarkdownProcessorType.PLAIN_TEXT else originalInlineType

                            var childNode: MarkdownNode? = null

                            inlineGroup.stream.collect { str ->
                                val isCurrentCharNewline = str == "\n" || str == "\r\n" || str == "\r"
                                if (isCurrentCharNewline) {
                                    lastCharWasNewline = true
                                    return@collect
                                }

                                if (childNode == null) {
                                    childNode = MarkdownNode(type = tempInlineType)
                                    newNode.children.add(childNode!!)
                                }

                                if (lastCharWasNewline) {
                                    if (newNode.content.isNotEmpty()) {
                                        newNode.content + ("\n" + str)
                                        childNode!!.content + ("\n" + str)
                                    } else {
                                        newNode.content + str
                                        childNode!!.content + str
                                    }
                                    lastCharWasNewline = false
                                } else {
                                    newNode.content + str
                                    childNode!!.content + str
                                }

                                lastCharWasNewline = isCurrentCharNewline
                            }

                            if (isInlineLatex && childNode != null) {
                                val latexContent = childNode!!.content.toString()
                                val latexChildNode =
                                    MarkdownNode(type = MarkdownProcessorType.INLINE_LATEX, initialContent = latexContent)
                                val childIndex = newNode.children.lastIndexOf(childNode)
                                if (childIndex != -1) {
                                    newNode.children[childIndex] = latexChildNode
                                }
                            }

                            if (childNode != null &&
                                childNode!!.content.toString().trimAll().isEmpty() &&
                                originalInlineType == MarkdownProcessorType.PLAIN_TEXT
                            ) {
                                val lastIndex = newNode.children.lastIndex
                                if (lastIndex >= 0 && newNode.children[lastIndex] == childNode) {
                                    newNode.children.removeAt(lastIndex)
                                }
                            }
                        }
                    } else {
                        blockGroup.stream.collect { contentChunk ->
                            newNode.content + contentChunk
                        }
                    }

                    if (isLatexBlock) {
                        val latexContent = newNode.content.toString()
                        val latexNode =
                            MarkdownNode(type = MarkdownProcessorType.BLOCK_LATEX, initialContent = latexContent)
                        parsedNodes[nodeIndex] = latexNode
                    }
                }


                withContext(Dispatchers.Main) {
                    MarkdownNodeCache.put(content, parsedNodes)

                    // updateUIstate
                    nodes.clear()
                    nodes.addAll(parsedNodes)
                    renderNodes.clear()
                    renderNodes.addAll(parsedNodes.map { it.toStableNode() })
                    conversionCache.clear()

                    val newStates = mutableMapOf<String, Boolean>()
                    parsedNodes.forEachIndexed { index, node ->
                        val nodeKey = "static-node-$rendererId-$index"
                        newStates[nodeKey] = true
                    }
                    nodeAnimationStates.putAll(newStates)

                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "【static】parseMarkdowncontentoutwrong: ${e.message}", e)
            }
        }
    }

    Surface(modifier = modifier, color = Color.Transparent, shape = RoundedCornerShape(4.dp)) {
        key(rendererId) {
            UnifiedMarkdownCanvas(
                nodes = renderNodes,
                rendererId = rendererId,
                nodeAnimationStates = nodeAnimationStates,
                textColor = textColor,
                onLinkClick = onLinkClick,
                xmlRenderer = xmlRenderer,
                nodeGrouper = nodeGrouper,
                modifier = if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier,
                fillMaxWidth = fillMaxWidth
            )
        }
    }
}

/**
 * 
 */
/**
 * 
 */
@Composable
private fun AnimatedNode(
    nodeKey: String,
    node: MarkdownNodeStable,
    index: Int,
    isVisible: Boolean,
    textColor: Color,
    onLinkClick: ((String) -> Unit)?,
    xmlRenderer: XmlContentRenderer,
    fillMaxWidth: Boolean,
    isLastNode: Boolean = false
) {
    val alpha by animateFloatAsState(
        targetValue = if (isVisible) 1f else 0f,
        animationSpec = tween(durationMillis = FADE_IN_DURATION_MS),
        label = "fadeIn-$nodeKey"
    )
    Box(modifier = Modifier.graphicsLayer { this.alpha = alpha }) {
        
        CanvasMarkdownNodeRenderer(
            nodeKey = nodeKey,
            node = node,
            textColor = textColor,
            modifier = Modifier,
            onLinkClick = onLinkClick,
            index = index,
            xmlRenderer = xmlRenderer,
            fillMaxWidth = fillMaxWidth,
            isLastNode = isLastNode
        )
    }
}

@Composable
private fun UnifiedMarkdownCanvas(
    nodes: List<MarkdownNodeStable>,
    rendererId: String,
    nodeAnimationStates: Map<String, Boolean>,
    textColor: Color,
    onLinkClick: ((String) -> Unit)?,
    xmlRenderer: XmlContentRenderer,
    nodeGrouper: MarkdownNodeGrouper,
    modifier: Modifier = Modifier,
    fillMaxWidth: Boolean = true
) {
    
    val density = LocalDensity.current
    val typography = MaterialTheme.typography

    val lastRenderableIndex = run {
        val idx = nodes.indexOfLast { it.content.isNotEmpty() || it.children.isNotEmpty() }
        if (idx >= 0) idx else nodes.lastIndex
    }
    
    val fontSizes = remember(typography) {
        object {
            val bodyMedium = typography.bodyMedium.fontSize
            val headlineLarge = typography.headlineLarge.fontSize
            val headlineMedium = typography.headlineMedium.fontSize
            val headlineSmall = typography.headlineSmall.fontSize
            val titleLarge = typography.titleLarge.fontSize
            val titleMedium = typography.titleMedium.fontSize
            val titleSmall = typography.titleSmall.fontSize
        }
    }
    
    fun nodeKeyForIndex(index: Int): String {
        return if (rendererId.startsWith("static-")) {
            "static-node-$rendererId-$index"
        } else {
            "node-$rendererId-$index"
        }
    }

    val tailNode = nodes.lastOrNull()
    val groupingKey = remember(nodes.size, tailNode?.content?.length, tailNode?.type, rendererId, nodeGrouper) {
        Triple(nodes.size, tailNode?.content?.length ?: -1, tailNode?.type)
    }

    val groupedItems = remember(groupingKey, rendererId, nodeGrouper) {
        nodeGrouper.group(nodes, rendererId)
    }

    Column(modifier = modifier) {
        groupedItems.forEach { item ->
            when (item) {
                is MarkdownGroupedItem.Single -> {
                    val index = item.index
                    val node = nodes.getOrNull(index) ?: return@forEach
                    val nodeKey = nodeKeyForIndex(index)
                    key(nodeKey) {
                        AnimatedNode(
                            nodeKey = nodeKey,
                            node = node,
                            index = index,
                            isVisible = nodeAnimationStates[nodeKey] ?: true,
                            textColor = textColor,
                            onLinkClick = onLinkClick,
                            xmlRenderer = xmlRenderer,
                            fillMaxWidth = fillMaxWidth,
                            isLastNode = index == lastRenderableIndex
                        )
                    }
                }

                is MarkdownGroupedItem.Group -> {
                    val groupKey = "group-$rendererId-${item.stableKey}"
                    val firstNodeKey = nodeKeyForIndex(item.startIndex)
                    key(groupKey) {
                        nodeGrouper.RenderGroup(
                            group = item,
                            nodes = nodes,
                            rendererId = rendererId,
                            isVisible = nodeAnimationStates[firstNodeKey] ?: true,
                            isLastNode = item.endIndexInclusive == lastRenderableIndex,
                            modifier = if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier,
                            textColor = textColor,
                            onLinkClick = onLinkClick,
                            xmlRenderer = xmlRenderer,
                            fillMaxWidth = fillMaxWidth
                        )
                    }
                }
            }
        }
    }
}

private class BatchNodeUpdater(
        private val nodes: SnapshotStateList<MarkdownNode>,
        private val renderNodes: SnapshotStateList<MarkdownNodeStable>,
        private val conversionCache: MutableMap<Int, Pair<Int, MarkdownNodeStable>>,
        private val nodeAnimationStates: MutableMap<String, Boolean>,
        private val rendererId: String,
        private val isInterceptedStream: Stream<Char>,
        private val scope: CoroutineScope
) {
    private var updateJob: Job? = null

    private var lastLoggedNodesSize: Int = -1
    private var lastLoggedRenderNodesSize: Int = -1
    private var lastLoggedLastSourceLen: Int = -1
    private var lastLoggedLastRenderLen: Int = -1
    private var lastLoggedLastRenderType: MarkdownProcessorType? = null

    fun startBatchUpdates() {
        if (updateJob?.isActive == true) {
            return
        }

        updateJob =
                scope.launch {
                    isInterceptedStream.lock()
                    delay(RENDER_INTERVAL_MS)
                    isInterceptedStream.unlock()

                    performBatchUpdate()
                    updateJob = null
                }
    }

    private fun performBatchUpdate() {
        synchronizeRenderNodes(nodes, renderNodes, conversionCache, nodeAnimationStates, rendererId, scope)

        val currentNodesSize = nodes.size
        val currentRenderNodesSize = renderNodes.size
        val lastSource = nodes.lastOrNull()
        val lastRender = renderNodes.lastOrNull()
        val lastSourceLen = lastSource?.content?.length ?: -1
        val lastRenderLen = lastRender?.content?.length ?: -1
        val lastRenderType = lastRender?.type

        val shouldLog =
            currentNodesSize != lastLoggedNodesSize ||
                currentRenderNodesSize != lastLoggedRenderNodesSize ||
                lastSourceLen != lastLoggedLastSourceLen ||
                lastRenderLen != lastLoggedLastRenderLen ||
                lastRenderType != lastLoggedLastRenderType

        val hasRegression =
            (lastLoggedNodesSize != -1 && currentNodesSize < lastLoggedNodesSize) ||
                (lastLoggedRenderNodesSize != -1 && currentRenderNodesSize < lastLoggedRenderNodesSize) ||
                (lastLoggedLastSourceLen != -1 && lastSourceLen != -1 && lastSourceLen < lastLoggedLastSourceLen) ||
                (lastLoggedLastRenderLen != -1 && lastRenderLen != -1 && lastRenderLen < lastLoggedLastRenderLen)

        if (shouldLog || hasRegression) {
            val nodeKey = if (currentRenderNodesSize > 0) {
                "node-$rendererId-${currentRenderNodesSize - 1}"
            } else {
                "node-$rendererId--1"
            }
            val renderTail = lastRender?.content?.takeLast(24)
                ?.replace("\n", "\\n")
                ?.replace("\r", "\\r")
                ?.replace("\t", "\\t")
            val sourceTail = lastSource?.content?.toString()?.takeLast(24)
                ?.replace("\n", "\\n")
                ?.replace("\r", "\\r")
                ?.replace("\t", "\\t")

            val msg =
                "[md-batch] rendererId=$rendererId nodeKey=$nodeKey nodesSize=$currentNodesSize renderSize=$currentRenderNodesSize " +
                    "lastSourceLen=$lastSourceLen lastRenderLen=$lastRenderLen lastRenderType=${lastRenderType?.name} " +
                    "sourceTail=\"${sourceTail ?: ""}\" renderTail=\"${renderTail ?: ""}\""

            if (hasRegression) {
                AppLogger.w(TAG, msg)
            }

            lastLoggedNodesSize = currentNodesSize
            lastLoggedRenderNodesSize = currentRenderNodesSize
            lastLoggedLastSourceLen = lastSourceLen
            lastLoggedLastRenderLen = lastRenderLen
            lastLoggedLastRenderType = lastRenderType
        }
    }
}

private fun synchronizeRenderNodes(
    nodes: SnapshotStateList<MarkdownNode>,
    renderNodes: SnapshotStateList<MarkdownNodeStable>,
    conversionCache: MutableMap<Int, Pair<Int, MarkdownNodeStable>>,
    nodeAnimationStates: MutableMap<String, Boolean>,
    rendererId: String,
    scope: CoroutineScope
) {
    val keysToAnimate = mutableListOf<String>()

    nodes.forEachIndexed { i, sourceNode ->
        val contentLength = sourceNode.content.length
        val cached = conversionCache[i]

        val stableNode = if (cached != null && cached.first == contentLength) {
            cached.second
        } else {
            sourceNode.toStableNode().also {
                conversionCache[i] = contentLength to it
            }
        }

        if (i < renderNodes.size) {
            if (renderNodes[i] != stableNode) {
                val oldNode = renderNodes[i]
                val oldLen = oldNode.content.length
                val newLen = stableNode.content.length
                val oldType = oldNode.type
                val newType = stableNode.type
                val oldChildren = oldNode.children.size
                val newChildren = stableNode.children.size

                if (newLen < oldLen) {
                    val oldTail = oldNode.content.takeLast(24)
                        .replace("\n", "\\n")
                        .replace("\r", "\\r")
                        .replace("\t", "\\t")
                    val newTail = stableNode.content.takeLast(24)
                        .replace("\n", "\\n")
                        .replace("\r", "\\r")
                        .replace("\t", "\\t")
                    AppLogger.w(
                        TAG,
                        "[md-sync] rendererId=$rendererId index=$i nodeKey=node-$rendererId-$i contentLen decreased $oldLen -> $newLen type=$oldType->$newType children=$oldChildren->$newChildren oldTail=\"$oldTail\" newTail=\"$newTail\""
                    )
                }

                renderNodes[i] = stableNode
            }
        } else {
            // addnewnode
            renderNodes.add(stableNode)
            val nodeKey = "node-$rendererId-$i"
            nodeAnimationStates[nodeKey] = false // 
            keysToAnimate.add(nodeKey)
        }
    }

    if (renderNodes.size > nodes.size) {
        AppLogger.w(
            TAG,
            "[md-sync] rendererId=$rendererId renderNodes shrinks ${renderNodes.size} -> ${nodes.size}"
        )
    }
    while (renderNodes.size > nodes.size) {
        renderNodes.removeLast()
    }

    if (nodes.size < conversionCache.size) {
        (nodes.size until conversionCache.size).forEach {
            conversionCache.remove(it)
        }
    }


    if (keysToAnimate.isNotEmpty()) {
        scope.launch {
            delay(16.milliseconds)
            keysToAnimate.forEach { key ->
                if (nodeAnimationStates.containsKey(key)) {
                    nodeAnimationStates[key] = true
                }
            }
        }
    }
}

internal fun extractLinkText(linkContent: String): String {
    val startBracket = linkContent.indexOf('[')
    val endBracket = linkContent.indexOf(']')
    val result =
            if (startBracket != -1 && endBracket != -1 && startBracket < endBracket) {
                linkContent.substring(startBracket + 1, endBracket)
            } else {
                linkContent
            }
    return result
}

internal fun extractLinkUrl(linkContent: String): String {
    val startParenthesis = linkContent.indexOf('(')
    val endParenthesis = linkContent.indexOf(')')
    val result =
            if (startParenthesis != -1 && endParenthesis != -1 && startParenthesis < endParenthesis
            ) {
                linkContent.substring(startParenthesis + 1, endParenthesis)
            } else {
                ""
            }
    return result
}

