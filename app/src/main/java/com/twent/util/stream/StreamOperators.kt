package com.twent.util.stream

import com.twent.util.AppLogger
import com.twent.util.stream.plugins.PluginState
import com.twent.util.stream.plugins.StreamPlugin
import kotlin.collections.ArrayDeque
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

fun <T, R> Stream<T>.map(transform: suspend (T) -> R): Stream<R> = stream {
    collect { value -> emit(transform(value)) }
}

fun <T> Stream<T>.filter(predicate: suspend (T) -> Boolean): Stream<T> = stream {
    collect { value ->
        if (predicate(value)) {
            emit(value)
        }
    }
}

fun <T> Stream<T>.take(count: Int): Stream<T> = stream {
    var remaining = count
    collect { value ->
        if (remaining > 0) {
            emit(value)
            remaining--
        }
    }
}

fun <T> Stream<T>.drop(count: Int): Stream<T> = stream {
    var dropped = 0
    collect { value ->
        if (dropped < count) {
            dropped++
        } else {
            emit(value)
        }
    }
}

fun <T, R> Stream<T>.flatMap(transform: suspend (T) -> Stream<R>): Stream<R> = stream {
    collect { value -> transform(value).collect { transformedValue -> emit(transformedValue) } }
}

fun <T> Stream<T>.onEach(action: suspend (T) -> Unit): Stream<T> = stream {
    collect { value ->
        action(value)
        emit(value)
    }
}

fun <T> Stream<T>.timeout(timeout: Duration): Stream<T> = stream {
    var lastEmissionTime = System.currentTimeMillis()
    collect { value ->
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastEmissionTime > timeout.inWholeMilliseconds) {
            throw TimeoutException("Stream timed out after $timeout")
        }
        lastEmissionTime = currentTime
        emit(value)
    }
}

fun <T> Stream<T>.merge(other: Stream<T>): Stream<T> = stream {
    coroutineScope {
        launch { this@merge.collect { value -> emit(value) } }
        launch { other.collect { value -> emit(value) } }
    }
}

fun <T1, T2, R> Stream<T1>.combine(other: Stream<T2>, transform: suspend (T1, T2) -> R): Stream<R> =
        stream {
            val latest1 = mutableListOf<T1>()
            val latest2 = mutableListOf<T2>()
            val channel = Channel<Pair<T1?, T2?>>(Channel.BUFFERED)

            coroutineScope {
                launch {
                    this@combine.collect { value ->
                        val latest2Value: T2? =
                                synchronized(latest2) {
                                    if (latest2.isNotEmpty()) latest2.last() else null
                                }

                        synchronized(latest1) {
                            if (latest1.isNotEmpty()) latest1.clear()
                            latest1.add(value)
                        }

                        if (latest2Value != null) {
                            channel.send(value to latest2Value)
                        }
                    }
                }

                launch {
                    other.collect { value ->
                        val latest1Value: T1? =
                                synchronized(latest1) {
                                    if (latest1.isNotEmpty()) latest1.last() else null
                                }

                        synchronized(latest2) {
                            if (latest2.isNotEmpty()) latest2.clear()
                            latest2.add(value)
                        }

                        if (latest1Value != null) {
                            channel.send(latest1Value to value)
                        }
                    }
                }

                launch {
                    for (pair in channel) {
                        emit(transform(pair.first!!, pair.second!!))
                    }
                }
            }
        }

fun <T> Stream<T>.concatWith(other: Stream<T>): Stream<T> = stream {
    this@concatWith.collect { value -> emit(value) }
    other.collect { value -> emit(value) }
}

fun <T> Stream<T>.catch(action: suspend (Throwable) -> Unit): Stream<T> = stream {
    try {
        this@catch.collect { value -> emit(value) }
    } catch (e: Throwable) {
        if (e is CancellationException) {
            throw e
        }
        action(e)
    }
}

fun <T> Stream<T>.finally(action: suspend () -> Unit): Stream<T> = stream {
    try {
        this@finally.collect { value -> emit(value) }
    } finally {
        action()
    }
}

fun <T> Stream<T>.throttleFirst(windowDuration: Duration): Stream<T> = stream {
    var lastEmitTime = 0L
    collect { value ->
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastEmitTime >= windowDuration.inWholeMilliseconds) {
            lastEmitTime = currentTime
            emit(value)
        }
    }
}

fun <T> Stream<T>.distinctUntilChanged(): Stream<T> = stream {
    var lastValue: Any? = NoValue
    collect { value ->
        if (lastValue === NoValue || lastValue != value) {
            lastValue = value
            emit(value)
        }
    }
}

/**
 *
 */
fun <T> Stream<T>.chunked(size: Int): Stream<List<T>> {
    require(size > 0) { "Size must be positive." }
    return stream {
        val currentChunk = mutableListOf<T>()
        this@chunked.collect { value ->
            currentChunk.add(value)
            if (currentChunk.size == size) {
                emit(currentChunk.toList()) // Emit a copy of the chunk
                currentChunk.clear()
            }
        }
        // Emit the last chunk if it's not empty
        if (currentChunk.isNotEmpty()) {
            emit(currentChunk.toList())
        }
    }
}

/**
 *
 *
 */
fun Stream<Char>.splitBy(plugins: List<StreamPlugin>): Stream<StreamGroup<StreamPlugin?>> {
    val upstream = this
    val TAG = "StreamSplitter"

    return object : Stream<StreamGroup<StreamPlugin?>> {
        override val isLocked: Boolean
            get() = upstream.isLocked
        override val bufferedCount: Int
            get() = upstream.bufferedCount

        override suspend fun lock() = upstream.lock()
        override suspend fun unlock() = upstream.unlock()
        override fun clearBuffer() = upstream.clearBuffer()

        override suspend fun collect(collector: StreamCollector<StreamGroup<StreamPlugin?>>) {
            coroutineScope {
                val groupChannel = Channel<StreamGroup<StreamPlugin?>>(Channel.UNLIMITED)

                launch { // Producer Coroutine
                    try {
                        plugins.forEach {
                            it.initPlugin()
                        }

                        var defaultTextChannel: Channel<Char>? = null
                        var activePlugin: StreamPlugin? = null
                        var activePluginChannel: Channel<Char>? = null

                        val evaluationBuffer = mutableListOf<Char>()
                        val evaluationShouldEmit = mutableListOf<Map<StreamPlugin, Boolean>>()

                        val pendingChars = ArrayDeque<Char>()
                        val upstreamChannel = Channel<Char>(Channel.UNLIMITED)
                        var atStartOfLine = true

                        launch {
                            try {
                                upstream.collect { upstreamChannel.send(it) }
                            } finally {
                                upstreamChannel.close()
                            }
                        }

                        suspend fun openDefaultChannel() {
                            if (defaultTextChannel == null) {
                                val newChannel = Channel<Char>(Channel.UNLIMITED)
                                defaultTextChannel = newChannel
                                val stream =
                                        newChannel.consumeAsFlow().map { it.toString() }.asStream()
                                groupChannel.send(StreamGroup(null, stream))
                            }
                        }

                        suspend fun closeDefaultChannel() {
                            defaultTextChannel?.close()
                            defaultTextChannel = null
                        }

                        suspend fun openPluginChannel(plugin: StreamPlugin) {
                            val newChannel = Channel<Char>(Channel.UNLIMITED)
                            activePluginChannel = newChannel
                            activePlugin = plugin
                            val stream = newChannel.consumeAsFlow().map { it.toString() }.asStream()
                            groupChannel.send(StreamGroup(plugin, stream))
                        }

                        suspend fun closePluginChannel() {
                            activePluginChannel?.close()
                            activePluginChannel = null
                            activePlugin = null
                        }

                        while (coroutineContext.isActive) {
                            val char: Char =
                                    if (pendingChars.isNotEmpty()) {
                                        pendingChars.removeFirst()
                                    } else {
                                        upstreamChannel.receiveCatching().getOrNull() ?: break
                                    }

                            val isAtStartOfLineForCurrentChar = atStartOfLine
                            atStartOfLine = (char == '\n')

                            val currentActivePlugin = activePlugin

                            if (currentActivePlugin != null) {
                                // --- state：processmedium ---
                                val shouldEmit =
                                        currentActivePlugin.processChar(
                                                char,
                                                isAtStartOfLineForCurrentChar
                                        )
                                if (shouldEmit) {
                                    activePluginChannel?.send(char)
                                }

                                if (currentActivePlugin.state != PluginState.PROCESSING) {
                                    if (currentActivePlugin.state == PluginState.WAITFOR) {
                                        // createWAITFORbuffer
                                        val waitforBuffer = mutableListOf<Char>()
                                        if (shouldEmit) {
                                            waitforBuffer.add(char)
                                        }

                                        var nextChar: Char? = null
                                        try {
                                            nextChar = upstreamChannel.receiveCatching().getOrNull()
                                        } catch (e: Exception) {
                                        }

                                        if (nextChar != null) {
                                            val isNextAtStartOfLine = (char == '\n')
                                            val nextShouldEmit =
                                                    currentActivePlugin.processChar(
                                                            nextChar,
                                                            isNextAtStartOfLine
                                                    )

                                            if (currentActivePlugin.state == PluginState.PROCESSING
                                            ) {
                                                if (nextShouldEmit) {
                                                    activePluginChannel?.send(nextChar)
                                                }
                                                atStartOfLine = (nextChar == '\n')
                                                continue
                                            } else {
                                                pendingChars.addFirst(nextChar)
                                                waitforBuffer.reversed().forEach {
                                                    pendingChars.addFirst(it)
                                                }
                                            }
                                        } else {
                                            waitforBuffer.reversed().forEach {
                                                pendingChars.addFirst(it)
                                            }
                                        }
                                    }

                                    closePluginChannel()
                                }
                            } else {
                                evaluationBuffer.add(char)
                                val shouldEmitMap =
                                        plugins.associateWith {
                                            it.processChar(char, isAtStartOfLineForCurrentChar)
                                        }
                                evaluationShouldEmit.add(shouldEmitMap)

                                val tryingPlugins =
                                        plugins.filter { it.state == PluginState.TRYING }

                                val successfulPlugin =
                                        plugins.find { it.state == PluginState.PROCESSING }

                                if (successfulPlugin != null) {
                                    
                                    val otherTryingPlugins =
                                            plugins.filter {
                                                it != successfulPlugin &&
                                                        it.state == PluginState.TRYING
                                            }

                                    closeDefaultChannel()
                                    openPluginChannel(successfulPlugin)

                                    evaluationBuffer.forEachIndexed { index, bufferedChar ->
                                        val shouldEmit =
                                                evaluationShouldEmit[index][successfulPlugin]
                                        if (shouldEmit == true) {
                                            activePluginChannel?.send(bufferedChar)
                                        }
                                    }
                                    evaluationBuffer.clear()
                                    evaluationShouldEmit.clear()

                                    plugins.forEach { if (it != successfulPlugin) it.reset() }
                                } else if (plugins.none { it.state == PluginState.TRYING }) {
                                    openDefaultChannel()
                                    evaluationBuffer.forEach { defaultTextChannel?.send(it) }
                                    evaluationBuffer.clear()
                                    evaluationShouldEmit.clear()

                                    plugins.forEach { it.reset() }
                                }
                            }
                        }

                        closeDefaultChannel()
                        closePluginChannel()

                        if (evaluationBuffer.isNotEmpty()) {
                            openDefaultChannel()
                            evaluationBuffer.forEach { defaultTextChannel?.send(it) }
                            closeDefaultChannel()
                        }
                    } finally {
                        groupChannel.close()
                    }
                }

                for (group in groupChannel) {
                    collector.emit(group)
                }
            }
        }
    }
}

/**
 *
 *
 */
@JvmName("splitByString")
fun Stream<String>.splitBy(plugins: List<StreamPlugin>): Stream<StreamGroup<StreamPlugin?>> {
    val TAG = "StringStreamSplitter"
    val upstream = this

    val delegatingStream =
            object : Stream<String> by upstream {
                override suspend fun collect(collector: StreamCollector<String>) {
                    upstream.collect(collector)
                }
            }

    return delegatingStream
            .flatMap { str ->
                stream {
                    for (char in str) {
                        emit(char)
                    }
                }
            }
            .splitBy(plugins) // complexstreamsplitByactuallynow
}

private object NoValue

private class TakeCompletedException : Exception()

/** timeoutexception */
class TimeoutException(message: String) : Exception(message)

fun <T> Stream<T>.delay(duration: Duration): Stream<T> = stream {
    collect { value ->
        delay(duration.inWholeMilliseconds)
        emit(value)
    }
}

fun <T> Stream<T>.debounce(timeout: Duration): Stream<T> = stream {
    var lastValue: T? = null
    var lastEmitJob: Job? = null

    coroutineScope {
        collect { value ->
            lastValue = value
            lastEmitJob?.cancel()
            lastEmitJob = launch {
                delay(timeout.inWholeMilliseconds)
                lastValue?.let {
                    emit(it)
                }
            }
        }
    }
}

/**
 *
 */
fun <T> Stream<T>.sample(period: Duration): Stream<T> = stream {
    var latestValue: Any? = NoValue
    var hasValue = false

    coroutineScope {
        launch {
            while (true) {
                delay(period.inWholeMilliseconds)
                if (hasValue) {
                    @Suppress("UNCHECKED_CAST") emit(latestValue as T)
                }
            }
        }

        collect { value ->
            latestValue = value
            hasValue = true
        }
    }
}

/**
 *
 */
fun <T> Stream<T>.throttleLast(windowDuration: Duration): Stream<T> = stream {
    var lastEmitTime = 0L
    var pendingValue: T? = null
    var hasPending = false

    collect { value ->
        val currentTime = System.currentTimeMillis()
        pendingValue = value
        hasPending = true

        if (currentTime - lastEmitTime >= windowDuration.inWholeMilliseconds) {
            lastEmitTime = currentTime
            if (hasPending) {
                pendingValue?.let {
                    emit(it)
                    hasPending = false
                }
            }
        }
    }
}

/**
 *
 */
fun <T> Stream<T>.fixedRate(period: Duration): Stream<T> = stream {
    var nextEmitTime = 0L

    collect { value ->
        val currentTime = System.currentTimeMillis()

        if (nextEmitTime == 0L) {
            nextEmitTime = currentTime + period.inWholeMilliseconds
            emit(value)
        } else if (currentTime >= nextEmitTime) {
            emit(value)
            nextEmitTime = currentTime + period.inWholeMilliseconds
        } else {
            val waitTime = nextEmitTime - currentTime
            delay(waitTime)
            emit(value)
            nextEmitTime = System.currentTimeMillis() + period.inWholeMilliseconds
        }
    }
}

/**
 *
 */
fun <T> Stream<T>.timeoutTrigger(timeoutDuration: Duration, timeoutValue: T? = null): Stream<T> =
        stream {
            var timeoutJob: Job? = null

            try {
                coroutineScope {
                    timeoutJob = launch {
                        delay(timeoutDuration)
                        if (timeoutValue != null) {
                            emit(timeoutValue)
                        }
                        throw TimeoutException("Stream timeoutTrigger after $timeoutDuration")
                    }

                    this@timeoutTrigger.collect { value ->
                        timeoutJob?.cancel()
                        timeoutJob = launch {
                            delay(timeoutDuration)
                            if (timeoutValue != null) {
                                emit(timeoutValue)
                            }
                            throw TimeoutException("Stream timeoutTrigger after $timeoutDuration")
                        }
                        emit(value)
                    }
                }
            } catch (e: TimeoutException) {
                // streamalreadytimeout
            } finally {
                timeoutJob?.cancel()
            }
        }
