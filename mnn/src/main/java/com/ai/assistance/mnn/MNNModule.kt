package com.ai.assistance.mnn

import android.util.Log

/**
 */
class MNNModule private constructor(
    private var modulePtr: Long,
    private val inputNames: List<String>,
    private val outputNames: List<String>
) {
    companion object {
        private const val TAG = "MNNModule"
        
        /**
         * @param filePath modelfile path
         * @param config modelconfiguration
         * @return MNNModule instance，failedback null
         */
        @JvmStatic
        fun load(filePath: String, config: Config): MNNModule? {
            val modulePtr = MNNModuleNative.nativeCreateModuleFromFile(
                filePath = filePath,
                inputs = config.inputNames.toTypedArray(),
                outputs = config.outputNames.toTypedArray(),
                forwardType = config.forwardType,
                numThread = config.numThread,
                precision = config.precision,
                memoryMode = config.memoryMode
            )
            
            if (modulePtr == 0L) {
                Log.e(TAG, "Failed to create module from file: $filePath")
                return null
            }
            
            Log.d(TAG, "Module created successfully from: $filePath")
            return MNNModule(modulePtr, config.inputNames, config.outputNames)
        }
    }
    
    /**
     * modelconfiguration
     */
    data class Config(
        val inputNames: List<String>,
        val outputNames: List<String>,
        val forwardType: Int = MNNForwardType.FORWARD_CPU.type,
        val numThread: Int = 4,
        val precision: Int = PrecisionMode.NORMAL,
        val memoryMode: Int = MemoryMode.NORMAL
    )
    
    /**
     */
    object PrecisionMode {
        const val NORMAL = 0
        const val HIGH = 1
        const val LOW = 2
        const val LOW_BF16 = 3
    }
    
    /**
     * memorymode
     */
    object MemoryMode {
        const val NORMAL = 0
        const val LOW = 1
    }
    
    /**
     * dataformat
     */
    object DataFormat {
        const val NCHW = 0
        const val NHWC = 1
        const val NC4HW4 = 2
    }
    
    /**
     * datatypeencode
     */
    object DataType {
        // format: (code << 8) | bits
        const val FLOAT32 = (2 shl 8) or 32  // halide_type_float, 32 bits
        const val INT32 = (0 shl 8) or 32    // halide_type_int, 32 bits
        const val UINT8 = (1 shl 8) or 8     // halide_type_uint, 8 bits
        const val INT8 = (0 shl 8) or 8      // halide_type_int, 8 bits
    }
    
    /**
     */
    class Variable internal constructor(private var varPtr: Long) {
        
        /**
         */
        fun setFloatData(data: FloatArray): Boolean {
            checkValid()
            return MNNModuleNative.nativeSetVarFloatData(varPtr, data)
        }
        
        /**
         */
        fun setIntData(data: IntArray): Boolean {
            checkValid()
            return MNNModuleNative.nativeSetVarIntData(varPtr, data)
        }
        
        /**
         */
        fun getFloatData(): FloatArray? {
            checkValid()
            return MNNModuleNative.nativeGetVarFloatData(varPtr)
        }
        
        /**
         */
        fun getShape(): IntArray? {
            checkValid()
            return MNNModuleNative.nativeGetVarShape(varPtr)
        }
        
        /**
         * releasevariables
         */
        fun release() {
            if (varPtr != 0L) {
                MNNModuleNative.nativeReleaseVar(varPtr)
                varPtr = 0L
            }
        }
        
        internal fun getPtr(): Long = varPtr
        
        private fun checkValid() {
            if (varPtr == 0L) {
                throw RuntimeException("Variable has been released")
            }
        }
        
        protected fun finalize() {
            release()
        }
    }
    
    /**
     * createinputvariables
     * @param dataFormat dataformat（default NCHW）
     * @param dataType datatype（default FLOAT32）
     * @return Variable instance，failedback null
     */
    fun createInputVariable(
        shape: IntArray,
        dataFormat: Int = DataFormat.NCHW,
        dataType: Int = DataType.FLOAT32
    ): Variable? {
        checkValid()
        
        val varPtr = MNNModuleNative.nativeCreateInputVar(shape, dataFormat, dataType)
        if (varPtr == 0L) {
            Log.e(TAG, "Failed to create input variable")
            return null
        }
        
        return Variable(varPtr)
    }
    
    /**
     * @param inputs inputvariableslist
     * @return outputvariableslist，failedback null
     */
    fun forward(inputs: List<Variable>): List<Variable>? {
        checkValid()
        
        if (inputs.size != inputNames.size) {
            Log.e(TAG, "Input count mismatch: expected ${inputNames.size}, got ${inputs.size}")
            return null
        }
        
        // getinputpointerarray
        val inputPtrs = LongArray(inputs.size) { inputs[it].getPtr() }
        
        val outputPtrs = MNNModuleNative.nativeForward(modulePtr, inputPtrs)
        if (outputPtrs == null) {
            Log.e(TAG, "Forward inference failed")
            return null
        }
        
        // createoutputvariableslist
        return outputPtrs.map { Variable(it) }
    }
    
    /**
     * getinputnamelist
     */
    fun getInputNames(): List<String> = inputNames
    
    /**
     * getoutputnamelist
     */
    fun getOutputNames(): List<String> = outputNames
    
    /**
     * releasemodule
     */
    fun release() {
        if (modulePtr != 0L) {
            MNNModuleNative.nativeReleaseModule(modulePtr)
            modulePtr = 0L
            Log.d(TAG, "Module released")
        }
    }
    
    private fun checkValid() {
        if (modulePtr == 0L) {
            throw RuntimeException("Module has been released")
        }
    }
    
    protected fun finalize() {
        release()
    }
}

