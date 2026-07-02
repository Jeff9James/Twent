package com.ai.assistance.mnn

import android.util.Log

/**
 */
internal object MNNLibraryLoader {
    private const val TAG = "MNNLibraryLoader"
    
    @Volatile
    private var loaded = false
    
    private val lock = Any()
    
    /**
     */
    fun loadLibraries() {
        if (loaded) {
            return
        }
        
        synchronized(lock) {
            if (loaded) {
                return
            }
            
            try {
                System.loadLibrary("MNN")
                Log.d(TAG, "MNN library loaded successfully")
                
                System.loadLibrary("MNNWrapper")
                Log.d(TAG, "MNNWrapper library loaded successfully")
                
                loaded = true
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load MNN libraries", e)
                throw e
            }
        }
    }
    
    /**
     */
    fun isLoaded(): Boolean = loaded
}

