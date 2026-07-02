package com.ai.assistance.mnn

import android.util.Log

/**
 * MNN Net Instance
 */
class MNNNetInstance private constructor(private var netInstance: Long) {

    companion object {
        private const val TAG = "MNNNetInstance"

        /**
         * @param fileName modelfile path
         */
        @JvmStatic
        fun createFromFile(fileName: String): MNNNetInstance? {
            val instance = MNNNetNative.nativeCreateNetFromFile(fileName)
            if (instance == 0L) {
                Log.e(TAG, "Create Net Failed from file $fileName")
                return null
            }
            return MNNNetInstance(instance)
        }

        /**
         * @param buffer modeldata
         */
        @JvmStatic
        fun createFromBuffer(buffer: ByteArray): MNNNetInstance? {
            val instance = MNNNetNative.nativeCreateNetFromBuffer(buffer)
            if (instance == 0L) {
                Log.e(TAG, "Create Net Failed from buffer, buffer maybe null or invalid")
                return null
            }
            return MNNNetInstance(instance)
        }
    }

    /**
     * Session configuration
     */
    data class Config(
        var forwardType: Int = MNNForwardType.FORWARD_CPU.type,
        var numThread: Int = 4,
        var saveTensors: Array<String>? = null,
        var outputTensors: Array<String>? = null
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as Config

            if (forwardType != other.forwardType) return false
            if (numThread != other.numThread) return false
            if (saveTensors != null) {
                if (other.saveTensors == null) return false
                if (!saveTensors.contentEquals(other.saveTensors)) return false
            } else if (other.saveTensors != null) return false
            if (outputTensors != null) {
                if (other.outputTensors == null) return false
                if (!outputTensors.contentEquals(other.outputTensors)) return false
            } else if (other.outputTensors != null) return false

            return true
        }

        override fun hashCode(): Int {
            var result = forwardType
            result = 31 * result + numThread
            result = 31 * result + (saveTensors?.contentHashCode() ?: 0)
            result = 31 * result + (outputTensors?.contentHashCode() ?: 0)
            return result
        }
    }

    /**
     * Session session
     */
    inner class Session internal constructor(private var sessionInstance: Long) {

        /**
         */
        inner class Tensor internal constructor(private val tensorInstance: Long) {
            private var data: FloatArray? = null
            private var intData: IntArray? = null
            private var uint8Data: ByteArray? = null

            internal fun instance(): Long = tensorInstance

            /**
             */
            fun reshape(dims: IntArray) {
                MNNNetNative.nativeReshapeTensor(netInstance, tensorInstance, dims)
                data = null
            }

            /**
             */
            fun setInputIntData(data: IntArray) {
                MNNNetNative.nativeSetInputIntData(netInstance, tensorInstance, data)
                this.data = null
            }

            /**
             */
            fun setInputFloatData(data: FloatArray) {
                MNNNetNative.nativeSetInputFloatData(netInstance, tensorInstance, data)
                this.data = null
            }

            /**
             */
            fun getDimensions(): IntArray {
                return MNNNetNative.nativeTensorGetDimensions(tensorInstance)
            }

            /**
             */
            fun getFloatData(): FloatArray {
                getData()
                return data!!
            }

            /**
             */
            fun getIntData(): IntArray {
                if (intData == null) {
                    val size = MNNNetNative.nativeTensorGetIntData(tensorInstance, null)
                    intData = IntArray(size)
                }
                MNNNetNative.nativeTensorGetIntData(tensorInstance, intData)
                return intData!!
            }

            /**
             * getdata
             */
            fun getData() {
                if (data == null) {
                    val size = MNNNetNative.nativeTensorGetData(tensorInstance, null)
                    data = FloatArray(size)
                }
                MNNNetNative.nativeTensorGetData(tensorInstance, data)
            }

            /**
             * get UINT8 data
             */
            fun getUINT8Data(): ByteArray {
                if (uint8Data == null) {
                    val size = MNNNetNative.nativeTensorGetUINT8Data(tensorInstance, null)
                    uint8Data = ByteArray(size)
                }
                MNNNetNative.nativeTensorGetUINT8Data(tensorInstance, uint8Data)
                return uint8Data!!
            }
        }

        /**
         */
        fun reshape() {
            MNNNetNative.nativeReshapeSession(netInstance, sessionInstance)
        }

        /**
         */
        fun run() {
            MNNNetNative.nativeRunSession(netInstance, sessionInstance)
        }

        /**
         */
        fun runWithCallback(names: Array<String>): Array<Tensor> {
            val tensorPtr = LongArray(names.size)
            MNNNetNative.nativeRunSessionWithCallback(netInstance, sessionInstance, names, tensorPtr)
            return Array(names.size) { i -> Tensor(tensorPtr[i]) }
        }

        /**
         */
        fun getInput(name: String?): Tensor? {
            val tensorPtr = MNNNetNative.nativeGetSessionInput(netInstance, sessionInstance, name)
            if (tensorPtr == 0L) {
                Log.e(TAG, "Can't find session input: $name")
                return null
            }
            return Tensor(tensorPtr)
        }

        /**
         */
        fun getOutput(name: String?): Tensor? {
            val tensorPtr = MNNNetNative.nativeGetSessionOutput(netInstance, sessionInstance, name)
            if (tensorPtr == 0L) {
                Log.e(TAG, "Can't find session output: $name")
                return null
            }
            return Tensor(tensorPtr)
        }

        /**
         */
        fun release() {
            checkValid()
            MNNNetNative.nativeReleaseSession(netInstance, sessionInstance)
            sessionInstance = 0
        }
    }

    /**
     * createsession
     */
    fun createSession(config: Config? = null): Session? {
        checkValid()

        val actualConfig = config ?: Config()
        val sessionId = MNNNetNative.nativeCreateSession(
            netInstance,
            actualConfig.forwardType,
            actualConfig.numThread,
            actualConfig.saveTensors,
            actualConfig.outputTensors
        )

        if (sessionId == 0L) {
            Log.e(TAG, "Create Session Error")
            return null
        }
        return Session(sessionId)
    }

    private fun checkValid() {
        if (netInstance == 0L) {
            throw RuntimeException("MNNNetInstance native pointer is null, it may has been released")
        }
    }

    /**
     */
    fun release() {
        checkValid()
        MNNNetNative.nativeReleaseNet(netInstance)
        netInstance = 0
    }
}

