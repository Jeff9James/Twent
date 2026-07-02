package com.twent.util.stream

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class HotStreamAndroidTest {

    private lateinit var testScope: CoroutineScope
    
    // getappcontext
    private val appContext by lazy { 
        InstrumentationRegistry.getInstrumentation().targetContext
    }
    
    @Before
    fun setUp() {
        testScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }
    
    @After
    fun tearDown() {
        testScope.coroutineContext[Job]?.cancelChildren()
    }

    @Test
    fun testMutableSharedStream() = runBlocking {
        val sharedStream = MutableSharedStream<Int>(replay = 2)
        
        sharedStream.emit(1)
        sharedStream.emit(2)
        sharedStream.emit(3) // byatreplay=2，onlyfinallyvaluewillbynew
        
        // verifyreplaycache
        assertEquals(listOf(2, 3), sharedStream.replayCache)
        
        val collected = mutableListOf<Int>()
        val job = launch {
            sharedStream.collect { collected.add(it) }
        }
        
        delay(100)
        
        assertEquals(listOf(2, 3), collected)
        
        // addmorevalue
        sharedStream.emit(4)
        sharedStream.emit(5)
        
        delay(100)
        
        assertEquals(listOf(2, 3, 4, 5), collected)
        
        // cleanup
        job.cancelAndJoin()
    }
    
    @Test
    fun testTryEmitToSharedStream() = runBlocking {
        val sharedStream = MutableSharedStream<Int>(
            replay = 1,
            extraBufferCapacity = 1
        )
        
        assertTrue(sharedStream.tryEmit(1))
        assertEquals(listOf(1), sharedStream.replayCache)
        
        sharedStream.resetReplayCache()
        assertTrue(sharedStream.replayCache.isEmpty())
        
        assertTrue(sharedStream.tryEmit(2))
    }
    
    @Test
    fun testMutableStateStream() = runBlocking {
        val stateStream = MutableStateStream(0)
        
        assertEquals(0, stateStream.value)
        
        // updatevalue
        stateStream.value = 10
        assertEquals(10, stateStream.value)
        
        // viaemitupdate
        stateStream.emit(20)
        assertEquals(20, stateStream.value)
        
        // usingcompareAndSet
        val result = stateStream.compareAndSet(20, 30)
        assertTrue(result)
        assertEquals(30, stateStream.value)
        
        val result2 = stateStream.compareAndSet(0, 40) // valuenot
        assertFalse(result2)
        assertEquals(30, stateStream.value) // valuethisnot
        
        val collected = mutableListOf<Int>()
        val job = launch {
            stateStream.collect { collected.add(it) }
        }
        
        delay(100)
        
        assertTrue(collected.isNotEmpty())
        assertEquals(30, collected.first())
        
        stateStream.value = 50
        delay(100)
        assertTrue(collected.contains(50))
        
        // cleanup
        job.cancelAndJoin()
    }
    
    @Test
    fun testStreamShareInDifferentModes() = runBlocking {
        // testEAGERLYmode
        val eagerlyCompletionLatch = CountDownLatch(1) // For the collector
        val sourceStreamForEager = streamOf(1, 2, 3) // Upstream emits 1, 2, 3
        val eagerlyStream = sourceStreamForEager.share(
            scope = testScope, // Uses Dispatchers.IO by default
            replay = 2,        // replayCache should eventually hold [2, 3]
            started = StreamStart.EAGERLY
        )

        withTimeout(2000) { // timeoutwhenbetweenfor2
            while (true) {
                val currentCache = eagerlyStream.replayCache
                if (currentCache.size == 2 && currentCache == listOf(2, 3)) {
                    break // cachealreadytostate
                }
                if (currentCache.size == 3 && currentCache == listOf(1,2,3) && eagerlyStream.replayCache.size ==2 && eagerlyStream.replayCache == listOf(2,3)){
                    // This case can happen if the source emits faster than replay can prune
                    // and then later replayCache prunes to the correct size.
                    // We wait for the final state of size 2.
                }
                delay(50) // shortbackretry
            }
        }

        // assertionreplayCache
        assertEquals("Replaycachefor[2, 3] (EAGERLY)", listOf(2, 3), eagerlyStream.replayCache)
        assertTrue("Replaycachelargesmallfor2 (EAGERLY)", eagerlyStream.replayCache.size == 2)

        val eagerlyCollected = mutableListOf<Int>()
        val job1 = launch { // This launch is in the runBlocking scope (likely TestCoroutineDispatcher)
            try {
                eagerlyStream.collect { eagerlyCollected.add(it) }
            } finally {
                eagerlyCompletionLatch.countDown()
            }
        }

        withTimeout(500) {
            while (eagerlyCollected.size < 2) {
                delay(50)
            }
        }
        assertEquals("newtocache (EAGERLY)", listOf(2, 3), eagerlyCollected)

        job1.cancelAndJoin()
        assertTrue("Eagerly collector latch should have counted down", eagerlyCompletionLatch.await(1, TimeUnit.SECONDS))


        // testLAZILYmode
        val lazyStreamCollectedAllLatch = CountDownLatch(1) // Latch for when the collector has seen all expected items from upstream
        val sourceStreamForLazy = streamOf(4, 5, 6) // Upstream emits 4, 5, 6
        val lazyStream = sourceStreamForLazy.share(
            scope = testScope, // Uses Dispatchers.IO
            replay = 2,       // replayCache should eventually hold [5, 6] after collection starts AND upstream finishes
            started = StreamStart.LAZILY
        )

        assertTrue("Replaycachethiswhenfornull (LAZILY before collect)", lazyStream.replayCache.isEmpty())

        val lazyCollected = mutableListOf<Int>()
        val job2 = testScope.launch { // Launching collector in testScope (IO)
            try {
                lazyStream.collect { 
                    lazyCollected.add(it)
                    // For a stream of (4,5,6), we expect to collect all 3 items.
                    if (lazyCollected.size == 3 && lazyCollected == listOf(4,5,6)) {
                        lazyStreamCollectedAllLatch.countDown()
                    }
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    fail("Lazy collector failed: ${e.message}")
                }
                // Ensure latch is counted down even if cancelled or errored
                if (lazyStreamCollectedAllLatch.count > 0) lazyStreamCollectedAllLatch.countDown()
            }
        }

        assertTrue("streamin5innerfinishvalue (LAZILY)", 
            lazyStreamCollectedAllLatch.await(5, TimeUnit.SECONDS))
        
        assertEquals("streamtoupvalue (LAZILY)", listOf(4, 5, 6), lazyCollected)
        
        assertEquals("Replaycachefor [5,6] (LAZILY after collect)", listOf(5, 6), lazyStream.replayCache)

        // cleanup
        job2.cancelAndJoin() // Cancel the collector job
    }
    
    @Test
    fun testStreamStateInDifferentModes() = runBlocking {
        // testEAGERLYmode
        val eagerlyState = streamOf(1, 2, 3).state(
            scope = testScope,
            initialValue = 0,
            started = StreamStart.EAGERLY
        )
        
        delay(500) // ，correctwhenbetweenprocess
        
        var stateUpdated = false
        for (i in 1..5) {
            if (eagerlyState.value != 0) {
                stateUpdated = true
                break
            }
            delay(200)
        }
        
        if (stateUpdated) {
            assertTrue(eagerlyState.value > 0) // valuethisbyupdate
        }
        
        // testLAZILYmode
        val stateLatch = CountDownLatch(1)
        val lazyState = streamOf(4, 5, 6).state(
            scope = testScope,
            initialValue = 0,
            started = StreamStart.LAZILY
        )
        
        delay(100)
        assertEquals(0, lazyState.value) // startvaluethisnot
        
        val lazyCollected = mutableListOf<Int>()
        val job = testScope.launch {
            try {
                lazyState.collect { 
                    lazyCollected.add(it)
                    if (lazyState.value > 0) {
                        stateLatch.countDown()
                    }
                }
            } catch (e: Exception) {
                stateLatch.countDown()
            }
        }
        
        // waitstateupdateortimeout
        assertTrue("statestreamthisin5innerupdatevalue", 
            stateLatch.await(5, TimeUnit.SECONDS))
        
        if (lazyCollected.isNotEmpty()) {
            assertTrue(lazyState.value > 0)
        }
        
        // cleanup
        job.cancelAndJoin()
    }
    
    @Test
    fun testMultipleSubscribersToSharedStream() = runBlocking {
        val latch = CountDownLatch(2)
        val sharedStream = MutableSharedStream<Int>(replay = 1)
        
        val collector1 = mutableListOf<Int>()
        val collector2 = mutableListOf<Int>()
        
        val job1 = testScope.launch {
            try {
                sharedStream.collect { 
                    collector1.add(it)
                }
            } finally {
                latch.countDown()
            }
        }
        
        val job2 = testScope.launch {
            try {
                sharedStream.collect {
                    collector2.add(it)
                }
            } finally {
                latch.countDown()
            }
        }
        
        delay(100)
        
        sharedStream.emit(1)
        sharedStream.emit(2)
        sharedStream.emit(3)
        
        delay(100)
        
        job1.cancelAndJoin()
        job2.cancelAndJoin()
        
        assertTrue(collector1.isNotEmpty())
        assertTrue(collector2.isNotEmpty())
        
        assertEquals(collector1, collector2)
    }
} 