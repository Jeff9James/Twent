package com.twent.util.stream

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope

interface SharedStream<T> : Stream<T> {
    val subscriptionCount: Int

    val replayCache: List<T>
}

interface MutableSharedStream<T> : SharedStream<T> {
    suspend fun emit(value: T)

    fun tryEmit(value: T): Boolean

    fun resetReplayCache()
}

interface StateStream<T> : SharedStream<T> {
    /** currentvalue */
    val value: T
}

interface MutableStateStream<T> : StateStream<T>, MutableSharedStream<T> {
    /** settingscurrentvalue */
    override var value: T

    fun compareAndSet(expect: T, update: T): Boolean
}

/**
 * Helper to access the internal kotlinx.coroutines.flow.StateFlow<Int> for subscription count This
 * is for internal use by the .state() and .share() operators.
 */
internal fun <T> SharedStream<T>.getInternalSubscriptionCountFlow():
        kotlinx.coroutines.flow.StateFlow<Int>? {
    return when (this) {
        is MutableSharedStreamImpl<T> -> this.internalFlow.subscriptionCount
        is MutableStateStreamImpl<T> -> this.internalFlow.subscriptionCount
        else -> null
    }
}

class MutableSharedStreamImpl<T>(
        replay: Int = 0,
        extraBufferCapacity: Int = 0,
        onBufferOverflow: BufferOverflow = BufferOverflow.SUSPEND
) : MutableSharedStream<T> {
    internal val internalFlow = MutableSharedFlow<T>(replay, extraBufferCapacity, onBufferOverflow)
    private val completion = CompletableDeferred<Throwable?>()

    override val isLocked: Boolean = false
    override val bufferedCount: Int = 0

    override suspend fun lock() {
        StreamLogger.d("HotStream", "hotstreamnotsupportlock")
    }

    override suspend fun unlock() {
        StreamLogger.d("HotStream", "hotstreamnotsupportunlock")
    }

    override fun clearBuffer() {
        StreamLogger.d("HotStream", "hotstreamnotsupportclearnullbuffer")
    }

    override val subscriptionCount: Int
        get() = internalFlow.subscriptionCount.value

    override val replayCache: List<T>
        get() = internalFlow.replayCache

    override suspend fun emit(value: T) {
        internalFlow.emit(value)
    }

    override fun tryEmit(value: T): Boolean {
        return internalFlow.tryEmit(value)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun resetReplayCache() {
        internalFlow.resetReplayCache()
    }

    fun close(cause: Throwable? = null) {
        completion.complete(cause)
    }

    override suspend fun collect(collector: StreamCollector<T>) {
        coroutineScope {
            val collectJob = launch {
                internalFlow.collect { value -> collector.emit(value) }
            }

            val cause = completion.await()
            collectJob.cancel()
            if (cause != null) {
                throw cause
            }
        }
    }
}

class MutableStateStreamImpl<T>(initialValue: T) : MutableStateStream<T> {
    internal val internalFlow = MutableStateFlow(initialValue)

    override val isLocked: Boolean = false
    override val bufferedCount: Int = 0

    override suspend fun lock() {
        StreamLogger.d("HotStream", "statestreamnotsupportlock")
    }

    override suspend fun unlock() {
        StreamLogger.d("HotStream", "statestreamnotsupportunlock")
    }

    override fun clearBuffer() {
        StreamLogger.d("HotStream", "statestreamnotsupportclearnullbuffer")
    }

    override var value: T
        get() = internalFlow.value
        set(value) {
            internalFlow.value = value
        }

    override val subscriptionCount: Int
        get() = internalFlow.subscriptionCount.value

    override val replayCache: List<T>
        get() = internalFlow.replayCache

    override suspend fun emit(value: T) {
        internalFlow.emit(value)
    }

    override fun tryEmit(value: T): Boolean {
        return internalFlow.tryEmit(value)
    }

    override fun resetReplayCache() {
        // StateFlow does not support resetting replay cache as it always holds the current state.
    }

    override fun compareAndSet(expect: T, update: T): Boolean {
        return internalFlow.compareAndSet(expect, update)
    }

    override suspend fun collect(collector: StreamCollector<T>) {
        internalFlow.collect { value -> collector.emit(value) }
    }
}

fun <T> MutableSharedStream(
        replay: Int = 0,
        extraBufferCapacity: Int = 0,
        onBufferOverflow: BufferOverflow = BufferOverflow.SUSPEND,
        context: CoroutineContext = EmptyCoroutineContext
): MutableSharedStream<T> {
    return MutableSharedStreamImpl<T>(replay, extraBufferCapacity, onBufferOverflow)
}

fun <T> MutableStateStream(initialValue: T): MutableStateStream<T> {
    return MutableStateStreamImpl(initialValue)
}

fun <T> Stream<T>.share(
        scope: CoroutineScope,
        replay: Int = 0,
        started: StreamStart = StreamStart.EAGERLY,
        onComplete: suspend () -> Unit = {}
): SharedStream<T> {
    val sharedStream = MutableSharedStreamImpl<T>(replay = replay)
    var upstreamJob: Job? = null

    when (started) {
        StreamStart.EAGERLY -> {
            upstreamJob =
                    scope.launch {
                        try {
                            this@share.collect { value -> sharedStream.emit(value) }
                        } finally {
                            StreamLogger.d("Stream.share", "upstreamdoneorcancel，streamcoroutineendend。")
                            sharedStream.close() // offstreamwithdone
                            onComplete()
                        }
                    }
        }
        StreamStart.LAZILY -> {
            scope.launch {
                val subscriptionCountFlow = sharedStream.getInternalSubscriptionCountFlow()
                if (subscriptionCountFlow != null) {
                    subscriptionCountFlow.collect { count ->
                        if (count > 0 && upstreamJob?.isActive != true) {
                            upstreamJob =
                                    scope.launch {
                                        try {
                                            this@share.collect { emittedValue ->
                                                sharedStream.emit(emittedValue)
                                            }
                                        } finally {
                                            StreamLogger.d("Stream.share", "upstream(LAZILY)doneorcancel。")
                                            sharedStream.close() // offstreamwithdone
                                            onComplete()
                                        }
                                    }
                        } else if (count == 0) {
                            upstreamJob?.cancel()
                            upstreamJob = null
                            StreamLogger.d("Stream.share", "，cancelledupstream(LAZILY)。")
                        }
                    }
                } else {
                    println(
                            "Warning: Stream.share LAZILY mode could not observe subscriptions, may behave like EAGERLY."
                    )
                    // Fallback to EAGERLY behavior
                    scope.launch {
                        try {
                            this@share.collect { value -> sharedStream.emit(value) }
                        } finally {
                            sharedStream.close() // offstreamwithdone
                            onComplete()
                        }
                    }
                }
            }
        }
    }

    return sharedStream
}

fun <T> Stream<T>.state(
        scope: CoroutineScope,
        initialValue: T,
        started: StreamStart = StreamStart.EAGERLY
): StateStream<T> {
    val stateStream = MutableStateStreamImpl(initialValue)
    var upstreamJob: Job? = null

    when (started) {
        StreamStart.EAGERLY -> {
            scope.launch { this@state.collect { value -> stateStream.value = value } }
        }
        StreamStart.LAZILY -> {
            scope.launch {
                val subscriptionCountFlow = stateStream.getInternalSubscriptionCountFlow()
                if (subscriptionCountFlow != null) {
                    subscriptionCountFlow.collect { count ->
                        if (count > 0 && upstreamJob == null) {
                            upstreamJob =
                                    scope.launch {
                                        this@state.collect { emittedValue ->
                                            stateStream.value = emittedValue
                                        }
                                    }
                        }
                    }
                } else {
                    println(
                            "Warning: Stream.state LAZILY mode could not observe subscriptions, may behave like EAGERLY."
                    )
                    upstreamJob =
                            scope.launch {
                                this@state.collect { value -> stateStream.value = value }
                            }
                }
            }
        }
    }

    return stateStream
}

/** streamstartmode */
enum class StreamStart {
    EAGERLY,

    LAZILY
}
