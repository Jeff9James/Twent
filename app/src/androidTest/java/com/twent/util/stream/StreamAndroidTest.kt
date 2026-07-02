package com.twent.util.stream

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class StreamAndroidTest {

    // getappcontext
    private val appContext by lazy { 
        InstrumentationRegistry.getInstrumentation().targetContext
    }
    
    @Before
    fun setUp() {
    }

    @Test
    fun testStreamCreation() = runBlocking {
        val collected = mutableListOf<Int>()
        streamOf(1).collect { collected.add(it) }
        assertEquals(listOf(1), collected)

        collected.clear()
        streamOf(1, 2, 3).collect { collected.add(it) }
        assertEquals(listOf(1, 2, 3), collected)

        // testfromsetcreate
        collected.clear()
        listOf(1, 2, 3).asStream().collect { collected.add(it) }
        assertEquals(listOf(1, 2, 3), collected)
    }

    @Test
    fun testStreamMap() = runBlocking {
        val collected = mutableListOf<Int>()
        streamOf(1, 2, 3).map { it * 2 }.collect { collected.add(it) }
        assertEquals(listOf(2, 4, 6), collected)
    }

    @Test
    fun testStreamFilter() = runBlocking {
        val collected = mutableListOf<Int>()
        streamOf(1, 2, 3, 4, 5).filter { it % 2 == 0 }.collect { collected.add(it) }
        assertEquals(listOf(2, 4), collected)
    }

    @Test
    fun testStreamTakeAndDrop() = runBlocking {
        // testtake
        val collected1 = mutableListOf<Int>()
        streamOf(1, 2, 3, 4, 5).take(3).collect { collected1.add(it) }
        assertEquals(listOf(1, 2, 3), collected1)

        // testdrop
        val collected2 = mutableListOf<Int>()
        streamOf(1, 2, 3, 4, 5).drop(2).collect { collected2.add(it) }
        assertEquals(listOf(3, 4, 5), collected2)
    }

    @Test
    fun testStreamFlatMap() = runBlocking {
        val collected = mutableListOf<String>()
        streamOf(1, 2, 3).flatMap { streamOf("a$it", "b$it") }.collect { collected.add(it) }
        assertEquals(listOf("a1", "b1", "a2", "b2", "a3", "b3"), collected)
    }

    @Test
    fun testStreamOnEach() = runBlocking {
        val sideEffects = mutableListOf<Int>()
        val collected = mutableListOf<Int>()
        streamOf(1, 2, 3).onEach { sideEffects.add(it * 10) }.collect { collected.add(it) }
        assertEquals(listOf(10, 20, 30), sideEffects)
        assertEquals(listOf(1, 2, 3), collected)
    }

    @Test
    fun testStreamConcatenation() = runBlocking {
        val stream1 = streamOf(1, 2, 3)
        val stream2 = streamOf(4, 5, 6)
        val collected = mutableListOf<Int>()

        stream1.concatWith(stream2).collect { collected.add(it) }
        assertEquals(listOf(1, 2, 3, 4, 5, 6), collected)
    }

    @Test
    fun testStreamErrorHandling() = runBlocking {
        val collected = mutableListOf<String>()
        val errors = mutableListOf<String>()

        stream<String> {
            emit("start")
            throw RuntimeException("testerror")
            emit("notthistoinside")
        }
        .catch { errors.add(it.message ?: "unknownerror") }
        .collect { collected.add(it) }

        assertEquals(listOf("start"), collected)
        assertEquals(listOf("testerror"), errors)
    }

    @Test
    fun testStreamDistinct() = runBlocking {
        val collected = mutableListOf<Int>()
        streamOf(1, 2, 2, 3, 3, 3, 4).distinctUntilChanged().collect { collected.add(it) }
        assertEquals(listOf(1, 2, 3, 4), collected)
    }

    @Test
    fun testStreamFlowInteroperation() = runBlocking {
        val myFlow = flow<Int> {
            emit(1)
            emit(2)
            emit(3)
        }

        val collected1 = mutableListOf<Int>()
        myFlow.asStream().collect { collected1.add(it) }
        assertEquals(listOf(1, 2, 3), collected1)

        val collected2 = mutableListOf<Int>()
        streamOf(4, 5, 6).asFlow().collect { collected2.add(it) }
        assertEquals(listOf(4, 5, 6), collected2)
    }

    @Test
    fun testStreamFinally() = runBlocking {
        var finallyExecuted = false
        streamOf(1, 2, 3).finally { finallyExecuted = true }.collect { /* ignore */ }
        assertTrue("finallyblockthis", finallyExecuted)

        finallyExecuted = false
        try {
            stream<Int> {
                emit(1)
                throw RuntimeException("testerror")
            }
            .finally { finallyExecuted = true }
            .collect { /* ignore */ }
        } catch (e: RuntimeException) {
            // ignoreexception
        }

        assertTrue("exceptiondownfinallyblockalsothis", finallyExecuted)
    }

    @Test
    fun testStreamThrottle() = runBlocking {
        val latch = CountDownLatch(1)
        val collected = mutableListOf<Int>()
        
        val scope = CoroutineScope(Dispatchers.IO)

        val job = scope.launch {
            try {
                withTimeout(3000) {
                    streamOf(1, 2, 3, 4, 5).throttleFirst(100.milliseconds).collect {
                        collected.add(it)
                        delay(30) // processwhenbetween
                    }
                }
            } finally {
                latch.countDown()
            }
        }

        assertTrue("thisin5innerdone", latch.await(5, TimeUnit.SECONDS))
        
        runBlocking {
            job.cancelAndJoin()
        }
        
        assertTrue("thismissingtovalue", collected.size >= 1)
    }
}
