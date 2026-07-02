package com.twent.util.stream.plugins

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.twent.util.stream.asCharStream
import com.twent.util.stream.splitBy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamMarkdownPluginTest {

    @Test
    fun testBoldPlugin() = runBlocking {
        val boldText = "yessegment****normal"
        val stream = boldText.asCharStream()
        val plugin = StreamMarkdownBoldPlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertEquals("yessegment", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("****", groups[1].content)

        assertNull(groups[2].tag)
        assertEquals("normal", groups[2].content)
    }

    @Test
    fun testItalicPlugin() = runBlocking {
        val italicText = "normal*content*back"
        val stream = italicText.asCharStream()
        val plugin = StreamMarkdownItalicPlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertEquals("normal", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("*content*", groups[1].content)

        assertNull(groups[2].tag)
        assertEquals("back", groups[2].content)
    }

    @Test
    fun testInlineCodePlugin() = runBlocking {
        val codeText = "yes`innercode`"
        val stream = codeText.asCharStream()
        val plugin = StreamMarkdownInlineCodePlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)
        assertNull(groups[0].tag)
        assertEquals("yes", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("`innercode`", groups[1].content)

        assertNull(groups[2].tag)
        assertEquals("", groups[2].content)
    }

    @Test
    fun testFencedCodeBlockPlugin() = runBlocking {
        val codeBlock =
                """
            fronttext
            ```
            codeblockcontent
            manycode
            ```
            backtext
        """.trimIndent()

        val stream = codeBlock.asCharStream()
        val plugin = StreamMarkdownFencedCodeBlockPlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertTrue(groups[0].content.contains("fronttext"))

        assertSame(plugin, groups[1].tag)
        assertTrue(groups[1].content.contains("```"))
        assertTrue(groups[1].content.contains("codeblockcontent"))
        assertTrue(groups[1].content.contains("manycode"))

        assertNull(groups[2].tag)
        assertTrue(groups[2].content.contains("backtext"))
    }

    // --- testtitleplugin ---
    @Test
    fun testHeaderPlugin() = runBlocking {
        val headerText =
                """
            normal
            morecontent
        """.trimIndent()

        val stream = headerText.asCharStream()
        val plugin = StreamMarkdownHeaderPlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(4, groups.size)

        assertSame(plugin, groups[0].tag)
        assertTrue(groups[0].content.contains("# leveltitle"))

        assertNull(groups[1].tag)
        assertEquals("normal\n", groups[1].content)

        assertSame(plugin, groups[2].tag)
        assertTrue(groups[2].content.contains("## leveltitle"))

        assertNull(groups[3].tag)
        assertEquals("morecontent", groups[3].content)
    }

    // --- testlinkplugin ---
    @Test
    fun testLinkPlugin() = runBlocking {
        val linkText = "yes[linktext](https://example.com)"
        val stream = linkText.asCharStream()
        val plugin = StreamMarkdownLinkPlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertEquals("yes", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("[linktext](https://example.com)", groups[1].content)

        assertNull(groups[2].tag)
        assertEquals("", groups[2].content)
    }

    // --- testimageplugin ---
    @Test
    fun testImagePlugin() = runBlocking {
        val imageText = "yesimage![imagedescription](image.jpg)"
        val stream = imageText.asCharStream()
        val plugin = StreamMarkdownImagePlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertEquals("yesimage", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("![imagedescription](image.jpg)", groups[1].content)

        assertNull(groups[2].tag)
        assertEquals("", groups[2].content)
    }

    @Test
    fun testBlockQuotePlugin() = runBlocking {
        val quoteText =
                """
            fronttext
            > yessegmentreference
            > yesreference
            normal
        """.trimIndent()

        val stream = quoteText.asCharStream()
        val plugin = StreamMarkdownBlockQuotePlugin()

        val groups = collectGroups(stream, plugin)

        assertTrue("missingincluding3", groups.size >= 3)

        assertNull(groups[0].tag)
        assertTrue(groups[0].content.contains("fronttext"))

        var foundQuote = false
        for (i in 1 until groups.size - 1) {
            if (groups[i].tag === plugin) {
                foundQuote = true
                assertTrue(groups[i].content.contains("> yes"))
            }
        }
        assertTrue("toreferenceblock", foundQuote)

        assertNull(groups.last().tag)
        assertTrue(groups.last().content.contains("normal"))
    }

    @Test
    fun testHorizontalRulePlugin() = runBlocking {
        val hrText = """
            fronttext
            ---
            backtext
        """.trimIndent()

        val stream = hrText.asCharStream()
        val plugin = StreamMarkdownHorizontalRulePlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertEquals("fronttext\n", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("---\n", groups[1].content)

        assertNull(groups[2].tag)
        assertEquals("backtext", groups[2].content)

        val otherHrText = """
            ***
            ___
        """.trimIndent()

        val otherStream = otherHrText.asCharStream()
        val otherGroups = collectGroups(otherStream, plugin)

        assertTrue("missingto", otherGroups.count { it.tag === plugin } >= 2)
    }

    @Test
    fun testStrikethroughPlugin() = runBlocking {
        val strikeText = "yes~~delete~~text"
        val stream = strikeText.asCharStream()
        val plugin = StreamMarkdownStrikethroughPlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertEquals("yes", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("~~delete~~", groups[1].content)

        assertNull(groups[2].tag)
        assertEquals("text", groups[2].content)
    }

    @Test
    fun testUnderlinePlugin() = runBlocking {
        val underlineText = "yes__down__text"
        val stream = underlineText.asCharStream()
        val plugin = StreamMarkdownUnderlinePlugin()

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertEquals("yes", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("__down__", groups[1].content)

        assertNull(groups[2].tag)
        assertEquals("text", groups[2].content)
    }

    @Test
    fun testOrderedListPlugin() = runBlocking {
        val listText =
                """
            fronttext
            1. item
            2. item
            backtext
        """.trimIndent()

        val stream = listText.asCharStream()
        val plugin = StreamMarkdownOrderedListPlugin()

        val groups = collectGroups(stream, plugin)

        assertTrue("missingincluding3", groups.size >= 3)

        assertNull(groups[0].tag)
        assertTrue(groups[0].content.contains("fronttext"))

        var listItemCount = 0
        for (group in groups) {
            if (group.tag === plugin) {
                listItemCount++
            }
        }
        assertEquals("to2listitem", 2, listItemCount)

        assertNull(groups.last().tag)
        assertTrue(groups.last().content.contains("backtext"))
    }

    @Test
    fun testUnorderedListPlugin() = runBlocking {
        val listText =
                """
            fronttext
            - item
            + item
            backtext
        """.trimIndent()

        val stream = listText.asCharStream()
        val plugin = StreamMarkdownUnorderedListPlugin()

        val groups = collectGroups(stream, plugin)

        assertTrue("missingincluding4", groups.size >= 4)

        assertNull(groups[0].tag)
        assertTrue(groups[0].content.contains("fronttext"))

        var listItemCount = 0
        for (group in groups) {
            if (group.tag === plugin) {
                listItemCount++
            }
        }
        assertEquals("to2listitem", 2, listItemCount)

        assertNull(groups.last().tag)
        assertTrue(groups.last().content.contains("backtext"))
    }

    @Test
    fun testMultipleMarkdownPlugins() = runBlocking {
        val markdownText =
                """
            # title
            
            yes****and**，also`code`。
            
            ```
            codeblock
            ```
            
            > referenceblock
            
            [link](https://example.com)
            
            ![image](image.jpg)
            
            1. list
            - nonelist
            
            ---
            
            ~~delete~~and__down__
        """.trimIndent()

        val stream = markdownText.asCharStream()
        val plugins =
                listOf(
                        StreamMarkdownFencedCodeBlockPlugin(),
                        StreamMarkdownUnderlinePlugin(),
                        StreamMarkdownBoldPlugin(),
                        StreamMarkdownStrikethroughPlugin(),
                        StreamMarkdownItalicPlugin(),
                        StreamMarkdownInlineCodePlugin(),
                        StreamMarkdownHeaderPlugin(),
                        StreamMarkdownLinkPlugin(),
                        StreamMarkdownImagePlugin(),
                        StreamMarkdownBlockQuotePlugin(),
                        StreamMarkdownHorizontalRulePlugin(),
                        StreamMarkdownOrderedListPlugin(),
                        StreamMarkdownUnorderedListPlugin()
                )

        val groupList = mutableListOf<GroupInfo>()
        stream.splitBy(plugins).collect { group ->
            val content = StringBuilder()
            group.stream.collect { content.append(it) }
            groupList.add(GroupInfo(group.tag, content.toString()))
        }

        assertTrue("totitleplugin", groupList.any { it.tag is StreamMarkdownHeaderPlugin })
        assertTrue("toplugin", groupList.any { it.tag is StreamMarkdownBoldPlugin })
        assertTrue("toplugin", groupList.any { it.tag is StreamMarkdownItalicPlugin })
        assertTrue("toinnercodeplugin", groupList.any { it.tag is StreamMarkdownInlineCodePlugin })
        assertTrue("tocodeblockplugin", groupList.any { it.tag is StreamMarkdownFencedCodeBlockPlugin })
        assertTrue("tolinkplugin", groupList.any { it.tag is StreamMarkdownLinkPlugin })
        assertTrue("toimageplugin", groupList.any { it.tag is StreamMarkdownImagePlugin })
        assertTrue("toreferenceblockplugin", groupList.any { it.tag is StreamMarkdownBlockQuotePlugin })
        assertTrue("toplugin", groupList.any { it.tag is StreamMarkdownHorizontalRulePlugin })
        assertTrue("todeleteplugin", groupList.any { it.tag is StreamMarkdownStrikethroughPlugin })
        assertTrue("todownplugin", groupList.any { it.tag is StreamMarkdownUnderlinePlugin })
        assertTrue("tolistplugin", groupList.any { it.tag is StreamMarkdownOrderedListPlugin })
        assertTrue("tononelistplugin", groupList.any { it.tag is StreamMarkdownUnorderedListPlugin })
    }

    @Test
    fun testPluginsWithoutDelimiters() = runBlocking {
        val boldText = "yessegment****normal"
        val stream = boldText.asCharStream()
        val plugin = StreamMarkdownBoldPlugin(includeAsterisks = false)

        val groups = collectGroups(stream, plugin)

        assertEquals(3, groups.size)

        assertNull(groups[0].tag)
        assertEquals("yessegment", groups[0].content)

        assertSame(plugin, groups[1].tag)
        assertEquals("", groups[1].content) // not**

        assertNull(groups[2].tag)
        assertEquals("normal", groups[2].content)

        val linkText = "yes[link](https://example.com)"
        val linkStream = linkText.asCharStream()
        val linkPlugin = StreamMarkdownLinkPlugin()

        val linkGroups = collectGroups(linkStream, linkPlugin)
        assertEquals(2, linkGroups.size)
        assertSame(linkPlugin, linkGroups[1].tag)
        assertNotEquals("link", linkGroups[1].content)
    }

    @Test
    fun testEdgeCases() = runBlocking {
        val unclosedBold = "yes**not"
        val boldPlugin = StreamMarkdownBoldPlugin()

        val unclosedGroups = collectGroups(unclosedBold.asCharStream(), boldPlugin)

        assertEquals(2, unclosedGroups.size)
        assertNull(unclosedGroups[0].tag)

        val newlineInCode = "yes`inner\ncode`test"
        val codePlugin = StreamMarkdownInlineCodePlugin()

        val newlineGroups = collectGroups(newlineInCode.asCharStream(), codePlugin)
        assertEquals(4, newlineGroups.size)
        assertNull(newlineGroups[0].tag)

        val tooLongHeader = "####### notyesvalidtitle"
        val headerPlugin = StreamMarkdownHeaderPlugin()

        val headerGroups = collectGroups(tooLongHeader.asCharStream(), headerPlugin)
        println(headerGroups[0].content)
        assertEquals(1, headerGroups.size)
        assertNull(headerGroups[0].tag)

        val invalidLink = "yes[linktext](https://example"
        val linkPlugin = StreamMarkdownLinkPlugin()

        val linkGroups = collectGroups(invalidLink.asCharStream(), linkPlugin)
        assertEquals(2, linkGroups.size)
        assertNull(linkGroups[0].tag)
    }

    // --- Helper function ---
    private suspend fun collectGroups(
            stream: com.twent.util.stream.Stream<Char>,
            plugin: StreamPlugin
    ): List<GroupInfo> {
        val groupList = mutableListOf<GroupInfo>()
        stream.splitBy(listOf(plugin)).collect { group ->
            val content = StringBuilder()
            group.stream.collect { content.append(it) }
            groupList.add(GroupInfo(group.tag, content.toString()))
        }
        return groupList
    }

    private data class GroupInfo(val tag: StreamPlugin?, val content: String)
}
