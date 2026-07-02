package com.ai.assistance.mnn

import android.graphics.Bitmap
import android.graphics.Matrix

/**
 * MNN Image Process
 */
object MNNImageProcess {

    /**
     */
    enum class Format(val type: Int) {
        /** RGBA */
        RGBA(0),
        /** RGB */
        RGB(1),
        /** BGR */
        BGR(2),
        /** GRAY */
        GRAY(3),
        /** BGRA */
        BGRA(4),
        /** YUV420 */
        YUV_420(10),
        /** YUVNV21 */
        YUV_NV21(11)
    }

    /**
     */
    enum class Filter(val type: Int) {
        NEAREST(0),
        BILINEAL(1),
        BICUBIC(2)
    }

    /**
     */
    enum class Wrap(val type: Int) {
        CLAMP_TO_EDGE(0),
        ZERO(1),
        /** repeat */
        REPEAT(2)
    }

    /**
     */
    data class Config(
        var mean: FloatArray = floatArrayOf(0f, 0f, 0f, 0f),
        var normal: FloatArray = floatArrayOf(1f, 1f, 1f, 1f),
        var source: Format = Format.RGBA,
        var dest: Format = Format.BGR,
        var filter: Filter = Filter.NEAREST,
        var wrap: Wrap = Wrap.CLAMP_TO_EDGE
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as Config

            if (!mean.contentEquals(other.mean)) return false
            if (!normal.contentEquals(other.normal)) return false
            if (source != other.source) return false
            if (dest != other.dest) return false
            if (filter != other.filter) return false
            if (wrap != other.wrap) return false

            return true
        }

        override fun hashCode(): Int {
            var result = mean.contentHashCode()
            result = 31 * result + normal.contentHashCode()
            result = 31 * result + source.hashCode()
            result = 31 * result + dest.hashCode()
            result = 31 * result + filter.hashCode()
            result = 31 * result + wrap.hashCode()
            return result
        }
    }

    /**
     * settingsinput buffer
     * @return yesnosuccess
     */
    @JvmStatic
    fun convertBuffer(
        buffer: ByteArray,
        width: Int,
        height: Int,
        tensor: MNNNetInstance.Session.Tensor,
        config: Config,
        matrix: Matrix? = null
    ): Boolean {
        val actualMatrix = matrix ?: Matrix()
        val value = FloatArray(9)
        actualMatrix.getValues(value)

        return MNNNetNative.nativeConvertBufferToTensor(
            buffer, width, height, tensor.instance(),
            config.source.type, config.dest.type, config.filter.type, config.wrap.type,
            value, config.mean, config.normal
        )
    }

    /**
     * settings bitmap input
     * @param sourceBitmap bitmap
     * @return yesnosuccess
     */
    @JvmStatic
    fun convertBitmap(
        sourceBitmap: Bitmap,
        tensor: MNNNetInstance.Session.Tensor,
        config: Config,
        matrix: Matrix? = null
    ): Boolean {
        val actualMatrix = matrix ?: Matrix()
        val value = FloatArray(9)
        actualMatrix.getValues(value)

        return MNNNetNative.nativeConvertBitmapToTensor(
            sourceBitmap, tensor.instance(),
            config.dest.type, config.filter.type, config.wrap.type,
            value, config.mean, config.normal
        )
    }
}

