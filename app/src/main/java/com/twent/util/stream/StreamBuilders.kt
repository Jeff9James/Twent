package com.twent.util.stream

import kotlinx.coroutines.delay
import kotlin.time.Duration

/**
 */
fun <T> emptyStream(): Stream<T> = object : AbstractStream<T>() {
    override suspend fun collect(collector: StreamCollector<T>) {
        StreamLogger.d("emptyStream", "nullStream")
    }
    
    override suspend fun emitBufferedItem(item: T) {
    }
}

/**
 */
fun <T> streamOf(value: T): Stream<T> = object : AbstractStream<T>() {
    private var activeCollector: StreamCollector<T>? = null
    
    override suspend fun collect(collector: StreamCollector<T>) {
        StreamLogger.d("streamOf", "createsimplevalueStream: $value")
        activeCollector = collector
        if (!tryBuffer(value)) {
            collector.emit(value)
        }
    }
    
    override suspend fun emitBufferedItem(item: T) {
        activeCollector?.emit(item)
    }
}

/**
 */
fun <T> streamOf(vararg values: T): Stream<T> = object : AbstractStream<T>() {
    private var activeCollector: StreamCollector<T>? = null
    
    override suspend fun collect(collector: StreamCollector<T>) {
        StreamLogger.d("streamOf", "createmanyvalueStream, : ${values.size}")
        activeCollector = collector
        for (value in values) {
            StreamLogger.v("streamOf", ": $value")
            if (!tryBuffer(value)) {
                collector.emit(value)
            }
        }
    }
    
    override suspend fun emitBufferedItem(item: T) {
        activeCollector?.emit(item)
    }
}

/**
 * fromsetcreateStream
 */
fun <T> Collection<T>.asStream(): Stream<T> = object : AbstractStream<T>() {
    private var activeCollector: StreamCollector<T>? = null
    
    override suspend fun collect(collector: StreamCollector<T>) {
        StreamLogger.d("Collection.asStream", "fromsetcreateStream, : ${this@asStream.size}")
        activeCollector = collector
        
        for (item in this@asStream) {
            StreamLogger.v("Collection.asStream", ": $item")
            if (!tryBuffer(item)) {
                collector.emit(item)
            }
        }
    }
    
    override suspend fun emitBufferedItem(item: T) {
        activeCollector?.emit(item)
    }
}

/**
 */
fun <T> Sequence<T>.asStream(): Stream<T> = object : AbstractStream<T>() {
    private var activeCollector: StreamCollector<T>? = null
    
    override suspend fun collect(collector: StreamCollector<T>) {
        StreamLogger.d("Sequence.asStream", "fromcreateStream")
        activeCollector = collector
        var count = 0
        for (item in this@asStream) {
            count++
            StreamLogger.v("Sequence.asStream", "[$count]: $item")
            if (!tryBuffer(item)) {
                collector.emit(item)
            }
        }
        StreamLogger.d("Sequence.asStream", "Streamdone, $count ")
    }
    
    override suspend fun emitBufferedItem(item: T) {
        activeCollector?.emit(item)
    }
}

/**
 */
fun <T> stream(block: suspend StreamCollector<T>.() -> Unit): Stream<T> = object : AbstractStream<T>() {
    private var activeCollector: StreamCollector<T>? = null
    private val wrappedCollector = object : StreamCollector<T> {
        override suspend fun emit(value: T) {
            if (!isClosed() && !tryBuffer(value)) {
                activeCollector?.emit(value)
            }
        }
    }
    
    override suspend fun collect(collector: StreamCollector<T>) {
        try {
            activeCollector = collector
            block(wrappedCollector)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                StreamLogger.d("stream", "builderStreambycancel")
                throw e
            }
            StreamLogger.e("stream", "builderStreamoutwrong", e)
            throw e
        } finally {
            markClosed()
            
            if (isLocked) {
                StreamLogger.i("stream", "streamoffwhenplaceatlockstate，unlockprocessdata")
                try {
                    unlock()
                } catch (e: Exception) {
                    StreamLogger.w("stream", "streamoffwhenunlockfailed: ${e.message}")
                }
            }
        }
    }
    
    override suspend fun emitBufferedItem(item: T) {
        activeCollector?.emit(item)
    }
}

/**
 */
fun intervalStream(period: Duration, initialDelay: Duration = Duration.ZERO): Stream<Long> = stream {
    var count = 0L
    StreamLogger.d("intervalStream", "createbetweenStream, : $period, start: $initialDelay")
    delay(initialDelay)
    while (true) {
        StreamLogger.v("intervalStream", ": $count")
        emit(count++)
        delay(period)
    }
}

/**
 */
fun rangeStream(start: Int, count: Int): Stream<Int> = stream {
    StreamLogger.d("rangeStream", "createStream, startstart: $start, : $count")
    for (i in start until start + count) {
        StreamLogger.v("rangeStream", "value: $i")
        emit(i)
    }
    StreamLogger.d("rangeStream", "Streamdone")
}

/**
 * fromexceptioncreateStream
 */
fun <T> streamError(exception: Throwable): Stream<T> = stream {
    StreamLogger.e("streamError", "createerrorStream, exception: ${exception.message}", exception)
    throw exception
} 