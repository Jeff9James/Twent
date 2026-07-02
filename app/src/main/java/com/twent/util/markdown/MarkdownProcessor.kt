package com.twent.util.markdown

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.twent.util.stream.*
import com.twent.util.stream.plugins.*
import com.twent.util.stream.plugins.StreamXmlPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class StringCollectorProcessor : StreamProcessor<String, String> {
    override suspend fun process(stream: Stream<String>): String {
        val content = StringBuilder()
        stream.collect { content.append(it) }
        return content.toString()
    }
}

enum class MarkdownProcessorType {
    HEADER,
    BLOCK_QUOTE,
    CODE_BLOCK,
    ORDERED_LIST,
    UNORDERED_LIST,
    HORIZONTAL_RULE,
    BLOCK_LATEX, // LaTeXblocklevel
    TABLE, // tablesupport
    XML_BLOCK, // XMLblocklevel
    PLAN_EXECUTION, // block
 
    BOLD,
    ITALIC,
    INLINE_CODE,
    LINK,
    IMAGE,
    STRIKETHROUGH,
    UNDERLINE,
    INLINE_LATEX, // LaTeXinner

    PLAIN_TEXT
}

/** 
 * Markdowndatamodel 
 * 
 */
class MarkdownNode(val type: MarkdownProcessorType, initialContent: String = "") {
    val content: SmartString = SmartString(initialContent)
    val children: SnapshotStateList<MarkdownNode> = mutableStateListOf()
}

@Stable
data class MarkdownNodeStable(
    val type: MarkdownProcessorType,
    val content: String,
    val children: List<MarkdownNodeStable>
)

fun String.toCharStream(): Stream<Char> {
    return stream {
        for (c in this@toCharStream) {
            emit(c)
        }
    }
}

fun Stream<String>.toCharStream(): Stream<Char> {
    return stream {
        this@toCharStream.collect { str ->
            for (c in str) {
                emit(c)
            }
        }
    }
}

class MarkdownNodeProcessor(private val type: MarkdownProcessorType) :
        StreamProcessor<String, MarkdownNode> {
    override suspend fun process(stream: Stream<String>): MarkdownNode =
            withContext(Dispatchers.Default) {
                val contentBuilder = StringBuilder()
                stream.collect { contentBuilder.append(it) }
                MarkdownNode(type, initialContent = contentBuilder.toString())
            }
}

object NestedMarkdownProcessor {

    fun getBlockPlugins(): List<StreamPlugin> =
            listOf(
                    StreamPlanExecutionPlugin(includeTagsInOutput = true), // plugin，levelmosthigh
                    StreamMarkdownHeaderPlugin(),
                    StreamMarkdownFencedCodeBlockPlugin(),
                    StreamMarkdownBlockQuotePlugin(includeMarker = false),
                    StreamMarkdownOrderedListPlugin(),
                    StreamMarkdownUnorderedListPlugin(includeMarker = false),
                    StreamMarkdownHorizontalRulePlugin(),
                    StreamMarkdownBlockLaTeXPlugin(includeDelimiters = false),
                    StreamMarkdownBlockBracketLaTeXPlugin(includeDelimiters = false),
                    StreamMarkdownTablePlugin(),
                    StreamMarkdownImagePlugin(),
                    StreamXmlPlugin(includeTagsInOutput = true) // usingnowStreamXmlPlugin
            )

    fun getInlinePlugins(): List<StreamPlugin> =
            listOf(
                    StreamMarkdownBoldPlugin(includeAsterisks = false),
                    StreamMarkdownItalicPlugin(includeAsterisks = false),
                    StreamMarkdownInlineCodePlugin(includeTicks = false),
                    StreamMarkdownLinkPlugin(),
                    StreamMarkdownStrikethroughPlugin(includeDelimiters = false),
                    StreamMarkdownUnderlinePlugin(),
                    StreamMarkdownInlineLaTeXPlugin(includeDelimiters = false),
                    StreamMarkdownInlineParenLaTeXPlugin(includeDelimiters = false)
            )

    internal fun getTypeForPlugin(plugin: StreamPlugin?): MarkdownProcessorType {
        return when (plugin) {
            is StreamPlanExecutionPlugin -> MarkdownProcessorType.PLAN_EXECUTION
            is StreamMarkdownHeaderPlugin -> MarkdownProcessorType.HEADER
            is StreamMarkdownBlockQuotePlugin -> MarkdownProcessorType.BLOCK_QUOTE
            is StreamMarkdownFencedCodeBlockPlugin -> MarkdownProcessorType.CODE_BLOCK
            is StreamMarkdownOrderedListPlugin -> MarkdownProcessorType.ORDERED_LIST
            is StreamMarkdownUnorderedListPlugin -> MarkdownProcessorType.UNORDERED_LIST
            is StreamMarkdownHorizontalRulePlugin -> MarkdownProcessorType.HORIZONTAL_RULE
            is StreamMarkdownBoldPlugin -> MarkdownProcessorType.BOLD
            is StreamMarkdownItalicPlugin -> MarkdownProcessorType.ITALIC
            is StreamMarkdownInlineCodePlugin -> MarkdownProcessorType.INLINE_CODE
            is StreamMarkdownLinkPlugin -> MarkdownProcessorType.LINK
            is StreamMarkdownImagePlugin -> MarkdownProcessorType.IMAGE
            is StreamMarkdownStrikethroughPlugin -> MarkdownProcessorType.STRIKETHROUGH
            is StreamMarkdownUnderlinePlugin -> MarkdownProcessorType.UNDERLINE
            is StreamMarkdownInlineLaTeXPlugin -> MarkdownProcessorType.INLINE_LATEX
            is StreamMarkdownInlineParenLaTeXPlugin -> MarkdownProcessorType.INLINE_LATEX
            is StreamMarkdownBlockLaTeXPlugin -> MarkdownProcessorType.BLOCK_LATEX
            is StreamMarkdownBlockBracketLaTeXPlugin -> MarkdownProcessorType.BLOCK_LATEX
            is StreamMarkdownTablePlugin -> MarkdownProcessorType.TABLE
            is StreamXmlPlugin -> MarkdownProcessorType.XML_BLOCK
            else -> MarkdownProcessorType.PLAIN_TEXT
        }
    }
}

class MarkdownUIBinder<T>(
        private val component: T,
        private val renderStrategy: suspend (T, MarkdownNode) -> Unit
) {
    suspend fun bind(group: StreamGroup<MarkdownProcessorType>) {
        val nodes = processGroupToNodes(group)
        renderStrategy(component, nodes)
    }

    private suspend fun processGroupToNodes(
            group: StreamGroup<MarkdownProcessorType>
    ): MarkdownNode {
        val content = StringBuilder()
        group.stream.collect { content.append(it) }

        val node = MarkdownNode(group.tag, initialContent = content.toString())

        for (child in group.children) {
            @Suppress("UNCHECKED_CAST") val childGroup = child as StreamGroup<MarkdownProcessorType>
            val childNode = processGroupToNodes(childGroup)
            node.children.add(childNode)
        }

        return node
    }
}
