package com.twent.util.stream

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.twent.util.stream.plugins.StreamPlugin
import com.twent.util.stream.plugins.StreamXmlPlugin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class StreamSplitByTest {

    private lateinit var xmlPlugin: StreamXmlPlugin

    @Before
    fun setup() {
        xmlPlugin = StreamXmlPlugin()
    }

    @Test
    fun testSplitByWithXmlPlugin() = runBlocking {
        val charStream = "Text before <tag>Content</tag> and after".asSequence().asStream()

        val groupedStream = charStream.splitBy(listOf(xmlPlugin))

        val groups = mutableListOf<StreamGroup<StreamPlugin?>>()
        groupedStream.collect { groups.add(it) }

        assertEquals("thisdone3", 3, groups.size)

        val contents =
                groups.map { group ->
                    var content = ""
                    runBlocking { group.stream.collect { content += it } }
                    Pair(group.tag, content)
                }

        assertNull("thisyesnormaltext", contents[0].first)
        assertEquals("contentthis", "Text before ", contents[0].second)

        assertSame("thisyesXMLtag", xmlPlugin, contents[1].first)
        assertEquals("contentthis", "<tag>Content</tag>", contents[1].second)

        assertNull("thisyesnormaltext", contents[2].first)
        assertEquals("contentthis", " and after", contents[2].second)
    }

    @Test
    fun testSplitByWithMultipleXmlTags() = runBlocking {
        val charStream = "<tag1>First</tag1>Middle<tag2>Second</tag2>".asSequence().asStream()

        val groupedStream = charStream.splitBy(listOf(xmlPlugin))

        val groups = mutableListOf<StreamGroup<StreamPlugin?>>()
        groupedStream.collect { groups.add(it) }

        assertEquals("thisdone3", 3, groups.size)

        val contents =
                groups.map { group ->
                    var content = ""
                    runBlocking { group.stream.collect { content += it } }
                    Pair(group.tag, content)
                }

        assertSame("thisyesXMLtag", xmlPlugin, contents[0].first)
        assertEquals("contentthis", "<tag1>First</tag1>", contents[0].second)

        assertNull("thisyesnormaltext", contents[1].first)
        assertEquals("contentthis", "Middle", contents[1].second)

        assertSame("thisyesXMLtag", xmlPlugin, contents[2].first)
        assertEquals("contentthis", "<tag2>Second</tag2>", contents[2].second)
    }

    @Test
    fun testSplitByWithIncompleteXml() = runBlocking {
        val charStream = "Start <tag>Incomplete".asSequence().asStream()

        val groupedStream = charStream.splitBy(listOf(xmlPlugin))

        val groups = mutableListOf<StreamGroup<StreamPlugin?>>()
        groupedStream.collect { groups.add(it) }

        assertEquals("thisdone2", 2, groups.size)

        val contents =
                groups.map { group ->
                    var content = ""
                    runBlocking { group.stream.collect { content += it } }
                    Pair(group.tag, content)
                }

        assertNull("thisyesnormaltext", contents[0].first)
        assertEquals("contentthis", "Start ", contents[0].second)

        assertSame("thisyesXMLtag", xmlPlugin, contents[1].first)
        assertEquals("contentthis", "<tag>Incomplete", contents[1].second)
    }

    @Test
    fun testSplitByWithNestedLikeTags() = runBlocking {
        val charStream = "<outer>Text <inner>Inner</inner> More</outer>".asSequence().asStream()

        val groupedStream = charStream.splitBy(listOf(xmlPlugin))

        val groups = mutableListOf<StreamGroup<StreamPlugin?>>()
        groupedStream.collect { groups.add(it) }

        val contents =
                groups.map { group ->
                    var content = ""
                    runBlocking { group.stream.collect { content += it } }
                    Pair(group.tag, content)
                }

        assertTrue("thismissing1", groups.size >= 1)

        assertSame("thisyesXMLtag", xmlPlugin, contents[0].first)
    }

    @Test
    fun testSplitByWithEmptyInput() = runBlocking {
        val charStream = "".asSequence().asStream()

        val groupedStream = charStream.splitBy(listOf(xmlPlugin))

        val groups = mutableListOf<StreamGroup<StreamPlugin?>>()
        groupedStream.collect { groups.add(it) }

        assertEquals("nullinputthisnot", 0, groups.size)
    }

    @Test
    fun testSplitByWithOnlyText() = runBlocking {
        val charStream = "Just plain text, no XML here".asSequence().asStream()

        val groupedStream = charStream.splitBy(listOf(xmlPlugin))

        val groups = mutableListOf<StreamGroup<StreamPlugin?>>()
        groupedStream.collect { groups.add(it) }

        assertEquals("thisonly", 1, groups.size)

        val content = runBlocking {
            var result = ""
            groups[0].stream.collect { result += it }
            result
        }

        assertNull("thisyesnormaltext（tagfornull）", groups[0].tag)
        assertEquals("contentthis", "Just plain text, no XML here", content)
    }

    @Test
    fun testSplitByWithNestedContentForReadme() = runBlocking {
        val xmlStreamText = "<user><id>123</id><name>test</name></user>"
        val charStream = xmlStreamText.asSequence().asStream()

        val groupedStream = charStream.splitBy(listOf(xmlPlugin))

        val groups = mutableListOf<StreamGroup<StreamPlugin?>>()
        groupedStream.collect { groups.add(it) }

        assertEquals("thisonlyXML", 1, groups.size)

        val contents =
            groups.map { group ->
                var content = ""
                runBlocking { group.stream.collect { content += it } }
                Pair(group.tag, content)
            }

        assertSame("thisthisyesXML", xmlPlugin, contents[0].first)
        assertEquals("contentthisyescompleteXMLstring", xmlStreamText, contents[0].second)
    }
}
