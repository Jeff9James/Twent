package com.ai.assistance.mnn

/**
 * MNN Module Native JNI interface
 */
object MNNModuleNative {
    
    init {
        MNNLibraryLoader.loadLibraries()
    }
    
    /**
     * fromfilecreate Module
     * @param filePath modelfile path
     * @param memoryMode memorymode
     * @return Module pointer，failedback 0
     */
    @JvmStatic
    external fun nativeCreateModuleFromFile(
        filePath: String,
        inputs: Array<String>,
        outputs: Array<String>,
        forwardType: Int,
        numThread: Int,
        precision: Int,
        memoryMode: Int
    ): Long
    
    /**
     * release Module
     * @param modulePtr Module pointer
     */
    @JvmStatic
    external fun nativeReleaseModule(modulePtr: Long)
    
    /**
     * @param modulePtr Module pointer
     * @param inputVarPtrs input VARP pointerarray
     * @return output VARP pointerarray
     */
    @JvmStatic
    external fun nativeForward(modulePtr: Long, inputVarPtrs: LongArray): LongArray?
    
    /**
     * createinputvariables
     * @param dataType datatype
     * @return VARP pointer，failedback 0
     */
    @JvmStatic
    external fun nativeCreateInputVar(shape: IntArray, dataFormat: Int, dataType: Int): Long
    
    /**
     * @param varPtr VARP pointer
     * @return yesnosuccess
     */
    @JvmStatic
    external fun nativeSetVarFloatData(varPtr: Long, data: FloatArray): Boolean
    
    /**
     * @param varPtr VARP pointer
     * @return yesnosuccess
     */
    @JvmStatic
    external fun nativeSetVarIntData(varPtr: Long, data: IntArray): Boolean
    
    /**
     * @param varPtr VARP pointer
     */
    @JvmStatic
    external fun nativeGetVarFloatData(varPtr: Long): FloatArray?
    
    /**
     * @param varPtr VARP pointer
     */
    @JvmStatic
    external fun nativeGetVarShape(varPtr: Long): IntArray?
    
    /**
     * releasevariables
     * @param varPtr VARP pointer
     */
    @JvmStatic
    external fun nativeReleaseVar(varPtr: Long)
}

