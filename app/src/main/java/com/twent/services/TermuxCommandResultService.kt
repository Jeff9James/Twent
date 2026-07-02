package com.twent.services

import android.app.IntentService
import android.content.Intent
import com.twent.util.AppLogger
import com.twent.core.tools.system.AndroidShellExecutor.CommandResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Termuxcommandresultservice
 */
class TermuxCommandResultService : IntentService("TermuxCommandResultService") {
    companion object {
        private const val TAG = "TermuxResultService"
        const val EXTRA_EXECUTION_ID = "execution_id"

        private val callbackMap = mutableMapOf<Int, ((CommandResult) -> Unit)>()
        
        /**
         * @param callback callbackfunction
         */
        fun registerCallback(executionId: Int, callback: (CommandResult) -> Unit) {
            callbackMap[executionId] = callback
            AppLogger.d(TAG, "alreadyregistercallback，ID: $executionId, currentcallback: ${callbackMap.size}")
        }
        
        /**
         */
        fun removeCallback(executionId: Int) {
            callbackMap.remove(executionId)
            AppLogger.d(TAG, "alreadycallback，ID: $executionId, currentcallback: ${callbackMap.size}")
        }
    }
    
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    override fun onHandleIntent(intent: Intent?) {
        if (intent == null) return
        
        val executionId = intent.getIntExtra(EXTRA_EXECUTION_ID, -1)
        
        if (executionId == -1) {
            AppLogger.e(TAG, "invalidID")
            return
        }
        
        // getresultBundle
        val resultBundle = intent.getBundleExtra("result")
        if (resultBundle == null) {
            AppLogger.e(TAG, "resultBundlefornull")
            return
        }
        
        // parseresult
        val stdout = resultBundle.getString("stdout", "")
        val stderr = resultBundle.getString("stderr", "")
        val exitCode = resultBundle.getInt("exitCode", -1)
        val errmsg = resultBundle.getString("errmsg", "")
        
        
        // buildresultobject
        val result = CommandResult(
            success = exitCode == 0,
            stdout = stdout,
            stderr = stderr,
            exitCode = exitCode
        )
        
        val callback = callbackMap[executionId]
        if (callback != null) {
            serviceScope.launch {
                callback(result)
                removeCallback(executionId)
            }
        } else {
        }
    }
} 