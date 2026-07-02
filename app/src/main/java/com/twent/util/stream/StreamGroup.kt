package com.twent.util.stream

import android.content.Context
import com.twent.R
import com.twent.util.AppLogger

/**
 * @param T inputdatatype
 * @param R processresulttype
 */
interface StreamProcessor<T, R> {
    /**
     * processstreamdata
     * @param stream inputstream
     * @return processresult
     */
    suspend fun process(stream: Stream<T>): R
}

/**
 * @param T inputdatatype
 * @param R finalresulttype
 */
class CompositeStreamProcessor<T, R>(
        private val processors: List<StreamProcessor<T, *>>,
        private val finalProcessor: StreamProcessor<T, R>
) : StreamProcessor<T, R> {
    override suspend fun process(stream: Stream<T>): R {
        processors.forEach { it.process(stream) }
        return finalProcessor.process(stream)
    }

    companion object {
        fun <T, R> compose(
                vararg processors: StreamProcessor<T, *>,
                final: StreamProcessor<T, R>
        ): CompositeStreamProcessor<T, R> {
            return CompositeStreamProcessor(processors.toList(), final)
        }
    }
}

/**
 *
 * @param TAG tagtype
 */
class StreamGroup<TAG>(
        val tag: TAG,
        val stream: Stream<String>,
        val processor: StreamProcessor<String, *>? = null,
        val children: MutableList<StreamGroup<*>> = mutableListOf()
) {
    /**
     */
    suspend fun collect(collector: suspend (String) -> Unit) {
        StreamLogger.d("StreamGroup", "start[$tag]")
        stream.collect { value ->
            StreamLogger.v("StreamGroup", "[$tag]to: $value")
            collector(value)
        }
        StreamLogger.d("StreamGroup", "done[$tag]")
    }

    /**
     */
    suspend fun collect(collector: StreamCollector<String>) {
        StreamLogger.d("StreamGroup", "startusingStreamCollector[$tag]")
        stream.collect(collector)
    }

    /**
     */
    fun addChild(child: StreamGroup<*>): StreamGroup<TAG> {
        children.add(child)
        return this
    }

    /**
     */
    suspend fun processRecursively(action: suspend (StreamGroup<*>) -> Unit) {
        action(this)
        children.forEach { it.processRecursively(action) }
    }

    /**
     */
    suspend fun <R> processWithBoundProcessor(): R? {
        @Suppress("UNCHECKED_CAST") return processor?.process(stream) as? R
    }

    /**
     */
    fun toPair(): Pair<TAG, Stream<String>> = tag to stream

    override fun toString(): String = "StreamGroup(tag=$tag, childrenCount=${children.size})"
}

class StreamGroupBuilder<TAG> {
    private var tag: TAG? = null
    private var stream: Stream<String>? = null
    private var processor: StreamProcessor<String, *>? = null
    private val children = mutableListOf<StreamGroup<*>>()

    fun tag(tag: TAG): StreamGroupBuilder<TAG> {
        this.tag = tag
        return this
    }

    fun stream(stream: Stream<String>): StreamGroupBuilder<TAG> {
        this.stream = stream
        return this
    }

    fun processor(processor: StreamProcessor<String, *>): StreamGroupBuilder<TAG> {
        this.processor = processor
        return this
    }

    fun addChild(child: StreamGroup<*>): StreamGroupBuilder<TAG> {
        children.add(child)
        return this
    }

    fun <CHILD_TAG> child(init: StreamGroupBuilder<CHILD_TAG>.() -> Unit): StreamGroupBuilder<TAG> {
        val childBuilder = StreamGroupBuilder<CHILD_TAG>().apply(init)
        val childGroup = childBuilder.build(null)
        children.add(childGroup)
        return this
    }

    /**
     * according toconfigurationbuildStreamGroup
     */
    fun build(context: Context? = null): StreamGroup<TAG> {
        requireNotNull(tag) {
            context?.getString(R.string.stream_group_tag_must_be_set) ?: "tag must be set"
        }
        requireNotNull(stream) {
            context?.getString(R.string.stream_group_stream_must_be_set) ?: "data stream must be set"
        }

        return StreamGroup(
                tag = tag!!,
                stream = stream!!,
                processor = processor,
                children = children.toMutableList()
        )
    }
}

fun <TAG> streamGroup(init: StreamGroupBuilder<TAG>.() -> Unit): StreamGroup<TAG> {
    return StreamGroupBuilder<TAG>().apply(init).build(null)
}

fun <TAG> Stream<String>.asNestedGroup(
        tag: TAG,
        processor: StreamProcessor<String, *>? = null,
        init: (StreamGroupBuilder<TAG>.() -> Unit)? = null
): StreamGroup<TAG> {
    val builder = StreamGroupBuilder<TAG>().tag(tag).stream(this)

    processor?.let { builder.processor(it) }
    init?.let { builder.apply(it) }

    return builder.build(null)
}

fun <TAG> Pair<TAG, Stream<String>>.asStreamGroup(
        processor: StreamProcessor<String, *>? = null
): StreamGroup<TAG> = StreamGroup(first, second, processor)


class StreamInterceptor<T, R>(
    sourceStream: Stream<T>,
    private var onEach: (T) ->  R
) {
    val interceptedStream: Stream<R> = stream { 
        sourceStream.collect { value ->
            emit(onEach(value))
        }
        AppLogger.d("StreamInterceptor", "upstreamdone")
    }

    fun setOnEach(onEach: (T) -> R) {
        this.onEach = onEach
    }
}