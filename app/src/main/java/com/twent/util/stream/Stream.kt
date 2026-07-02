package com.twent.util.stream

import com.twent.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentLinkedQueue

object StreamLogger {
    private const val TAG = "StreamFramework"
    private var enabled = true
    private var verboseEnabled = false

    /** enableordisablelog */
    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    /** enableordisabledetailedlog */
    fun setVerboseEnabled(enabled: Boolean) {
        this.verboseEnabled = enabled
    }

    fun d(component: String, message: String) {
        if (enabled) {
            AppLogger.d(TAG, "[$component] $message")
        }
    }

    fun i(component: String, message: String) {
        if (enabled) {
            AppLogger.i(TAG, "[$component] $message")
        }
    }

    fun v(component: String, message: String) {
        if (enabled && verboseEnabled) {
            AppLogger.v(TAG, "[$component] $message")
        }
    }

    fun w(component: String, message: String) {
        if (enabled) {
            AppLogger.w(TAG, "[$component] $message")
        }
    }

    fun e(component: String, message: String, throwable: Throwable? = null) {
        if (enabled) {
            if (throwable != null) {
                AppLogger.e(TAG, "[$component] $message", throwable)
            } else {
                AppLogger.e(TAG, "[$component] $message")
            }
        }
    }
}

interface Stream<T> {
    val isLocked: Boolean
    
    val bufferedCount: Int
    
    suspend fun lock()
    
    suspend fun unlock()
    
    fun clearBuffer()
    
    suspend fun collect(collector: StreamCollector<T>)

    suspend fun collect(onEach: suspend (T) -> Unit) {
        collect(
            object : StreamCollector<T> {
                override suspend fun emit(value: T) {
                    StreamLogger.v("Stream", "to: $value")
                    onEach(value)
                }
            }
        )
    }
}

interface StreamCollector<in T> {
    suspend fun emit(value: T)
}

abstract class AbstractStream<T> : Stream<T> {
    private val mutex = Mutex()
    private val isLockedFlag = AtomicBoolean(false)
    private val isClosedFlag = AtomicBoolean(false)
    private val buffer = ConcurrentLinkedQueue<T>()
    
    override val isLocked: Boolean get() = isLockedFlag.get()
    override val bufferedCount: Int get() = buffer.size
    
    override suspend fun lock() {
        mutex.withLock {
            if (!isLockedFlag.get() && !isClosedFlag.get()) {
                // StreamLogger.d("Stream", "streamlocked")
                isLockedFlag.set(true)
            } else if (isClosedFlag.get()) {
            }
        }
    }
    
    override suspend fun unlock() {
        mutex.withLock {
            if (isLockedFlag.compareAndSet(true, false)) {
                val bufferSize = buffer.size
                if (bufferSize > 0) {
                    val tempList = ArrayList<T>(buffer)
                    buffer.clear()
                
                    for (item in tempList) {
                        try {
                            emitBufferedItem(item)
                        } catch (e: Exception) {
                            StreamLogger.w("Stream", "processcacheitemwhenexception: ${e.message}")
                            throw e
                        }
                    }
                } else {
                    // StreamLogger.d("Stream", "streamunlocked，nonecachedata")
                }
            }
        }
    }
    
    override fun clearBuffer() {
        val size = buffer.size
        buffer.clear()
        StreamLogger.d("Stream", "alreadyclearnullbuffer ($size item)")
    }
    
    protected suspend fun tryBuffer(value: T): Boolean {
        if (isLockedFlag.get() && !isClosedFlag.get()) {
            buffer.offer(value)
            StreamLogger.v("Stream", "lockmedium，valuealreadycache")
            return true
        }
        return false
    }
    
    protected abstract suspend fun emitBufferedItem(item: T)
    
    /**
     */
    protected fun markClosed() {
        isClosedFlag.set(true)
    }
    
    /**
     */
    protected fun isClosed(): Boolean = isClosedFlag.get()
}

class FlowAsStream<T>(private val flow: Flow<T>) : AbstractStream<T>() {
    private var activeCollector: StreamCollector<T>? = null

    override suspend fun collect(collector: StreamCollector<T>) {
        activeCollector = collector
        
        try {
            flow.collect { value ->
                if (!isClosed() && !tryBuffer(value)) {
                    collector.emit(value)
                }
            }
        } finally {
            markClosed()
            
            if (isLocked) {
                StreamLogger.i("FlowAsStream", "streamoffwhenplaceatlockstate，unlockprocessdata")
                try {
                    unlock()
                } catch (e: Exception) {
                    StreamLogger.w("FlowAsStream", "streamoffwhenunlockfailed: ${e.message}")
                }
            }
        }
    }
    
    override suspend fun emitBufferedItem(item: T) {
        activeCollector?.emit(item)
    }
}

class StreamAsFlow<T>(private val stream: Stream<T>) : Flow<T> {
    override suspend fun collect(collector: FlowCollector<T>) {
        stream.collect { value ->
            collector.emit(value)
        }
    }
}

fun <T> Flow<T>.asStream(): Stream<T> = FlowAsStream(this)

fun <T> Stream<T>.asFlow(): Flow<T> = StreamAsFlow(this)

fun <T> Stream<T>.launchIn(scope: CoroutineScope, onEach: suspend (T) -> Unit = {}): Job {
    StreamLogger.d("Stream.launchIn", "incoroutinescopemediumstartStream")
    return scope.launch {
        collect { value ->
            StreamLogger.v("Stream.launchIn", "to: $value")
            onEach(value)
        }
    }
}

