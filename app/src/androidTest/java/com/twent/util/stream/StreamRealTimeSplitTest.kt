package com.twent.util.stream

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.twent.util.stream.plugins.StreamXmlPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.system.measureTimeMillis

@RunWith(AndroidJUnit4::class)
class StreamRealTimeSplitTest {

    @Before
    fun setup() {
        // enablelog
        StreamLogger.setEnabled(true)
        StreamLogger.setVerboseEnabled(false)
    }

    /**
     */
    private fun generateLargeTestText(sizeMultiplier: Int = 20): String {
        val block = """
            <user id="1">
                <name>user1</name>
                <email>user1@example.com</email>
            </user>
            yessegmentnormaltext，itnotatXMLblock。
            <message read="true">
                yesmessagecontent。
            </message>
            yessegmentnormaltext，used forXMLblock。
        """.trimIndent()

        return (1..sizeMultiplier).joinToString("\n\n") {
            "---  $it partial ---\n$block"
        }
    }

    /**
     */
    @Test
    fun testRealTimeSplitByProcessing() = runBlocking {
        println("\n===== starttestactuallywhenstreamprocess =====")
        
        val largeText = generateLargeTestText()
        println("donetesttextlargesmall: ${largeText.length} ")
        
        // XMLplugin
        val xmlPlugin = StreamXmlPlugin()
        
        val totalTime = measureTimeMillis {
            var charCount = 0
            var textGroupCount = 0
            var xmlGroupCount = 0
            var totalReceivedChars = 0
            
            val charStream = largeText.asCharStream()
            
            // usingsplitByprocessstream
            val groupedStream = charStream.splitBy(listOf(xmlPlugin))
            
            val collectJob = async(Dispatchers.IO) {
                groupedStream.collect { group ->
                    when (group.tag) {
                        is StreamXmlPlugin -> {
                            xmlGroupCount++
                            println("➡️ start XML  #$xmlGroupCount")
                            
                            var groupCharCount = 0
                            val groupStartTime = System.currentTimeMillis()
                            
                            group.stream.collect { char ->
                                groupCharCount++
                                totalReceivedChars++
                                
                                if (groupCharCount % 100 == 0) {
                                    val now = System.currentTimeMillis()
                                    println("   ⏱️ XMLto $groupCharCount ， $totalReceivedChars，when ${now - groupStartTime}ms")
                                }
                            }
                            
                            println("⬅️ done XML  #$xmlGroupCount， $groupCharCount ")
                        }
                        null -> {
                            textGroupCount++
                            println("➡️ starttext #$textGroupCount")
                            
                            var groupCharCount = 0
                            val groupStartTime = System.currentTimeMillis()
                            
                            group.stream.collect { char ->
                                groupCharCount++
                                totalReceivedChars++
                                
                                if (groupCharCount % 100 == 0) {
                                    val now = System.currentTimeMillis()
                                    println("   ⏱️ textto $groupCharCount ， $totalReceivedChars，when ${now - groupStartTime}ms")
                                }
                            }
                            
                            println("⬅️ donetext #$textGroupCount， $groupCharCount ")
                        }
                    }
                }
                
                totalReceivedChars
            }
            
            val totalProcessed = collectJob.await()
            
            println("\n🔍 process:")
            println("input: ${largeText.length}")
            println("process: $totalProcessed")
            println("XML: $xmlGroupCount")
            println("text: $textGroupCount")
        }
        
        println("\n⏱️ processwhenbetween: ${totalTime}ms")
        println("===== testdone =====\n")
    }
    
    /**
     */
    @Test
    fun testRealTimeSplitByWithSlowProducer() = runBlocking {
        println("\n===== starttestslowactuallywhenstreamprocess =====")
        
        val testText = generateLargeTestText(2)
        println("donetesttextlargesmall: ${testText.length} ")
        
        val xmlPlugin = StreamXmlPlugin()
        
        val slowCharStream = stream<Char> {
            testText.forEach { char ->
                emit(char)
                if (testText.indexOf(char) % 10 == 0) {
                    delay(5)
                }
            }
        }
        
        val groupedStream = slowCharStream.splitBy(listOf(xmlPlugin))
        
        var textGroupCount = 0
        var xmlGroupCount = 0
        
        groupedStream.collect { group ->
            val isXml = group.tag is StreamXmlPlugin
            val groupId = if (isXml) {
                xmlGroupCount++
                "XML #$xmlGroupCount"
            } else {
                textGroupCount++
                "text #$textGroupCount"
            }
            
            println("\n🆕 start $groupId ")
            val startTime = System.currentTimeMillis()
            var charCount = 0
            
            group.stream.collect { char ->
                charCount++
                if (charCount % 20 == 0) {
                    val now = System.currentTimeMillis()
                    val elapsed = now - startTime
                    println("   📊 $groupId already $charCount ，when ${elapsed}ms")
                    
                    if (Math.random() > 0.7) {
                        delay(10)
                    }
                }
            }
            
            val endTime = System.currentTimeMillis()
            println("✅ done $groupId ， $charCount ，when ${endTime - startTime}ms")
        }
        
        println("\n📈 process:")
        println("XML: $xmlGroupCount")
        println("text: $textGroupCount")
        println("===== testdone =====\n")
    }
} 