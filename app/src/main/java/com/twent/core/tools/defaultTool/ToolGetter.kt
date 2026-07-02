package com.twent.core.tools.defaultTool

import android.content.Context
import com.twent.core.tools.defaultTool.accessbility.*
import com.twent.core.tools.defaultTool.standard.*
import com.twent.data.repository.UIHierarchyManager
import com.twent.util.AppLogger

object ToolGetter {

    /**
     * getfilesystemtool
     * @param context appcontext
     */
    fun getFileSystemTools(context: Context): StandardFileSystemTools {
        return AccessibilityFileSystemTools(context)
    }

    /**
     * @param context appcontext
     */
    fun getShellToolExecutor(context: Context): StandardShellToolExecutor {
        return StandardShellToolExecutor(context)
    }

    /**
     * getUItool
     * @param context appcontext
     */
    fun getUITools(context: Context): StandardUITools {
        return AccessibilityUITools(context)
    }

    /**
     * @param context appcontext
     */
    fun getSystemOperationTools(context: Context): StandardSystemOperationTools {
        return AccessibilitySystemOperationTools(context)
    }

    /**
     * @param context appcontext
     */
    fun getDeviceInfoToolExecutor(context: Context): StandardDeviceInfoToolExecutor {
        return AccessibilityDeviceInfoToolExecutor(context)
    }

    /**
     * getHTTPtool
     * @param context appcontext
     */
    fun getHttpTools(context: Context): StandardHttpTools {
        return StandardHttpTools(context)
    }

    /**
     * @param context appcontext
     */
    fun getWebVisitTool(context: Context): StandardWebVisitTool {
        return StandardWebVisitTool(context)
    }

    /**
     * @param context appcontext
     */
    fun getIntentToolExecutor(context: Context): StandardIntentToolExecutor {
        return StandardIntentToolExecutor(context)
    }

    /**
     * @param context appcontext
     */
    fun getSendBroadcastToolExecutor(context: Context): StandardSendBroadcastToolExecutor {
        return StandardSendBroadcastToolExecutor(context)
    }

    /**
     * @param context appcontext
     */
    fun getTerminalCommandExecutor(context: Context): StandardTerminalCommandExecutor {
        return StandardTerminalCommandExecutor(context)
    }

    /**
     * @param context appcontext
     */
    fun getMemoryQueryToolExecutor(context: Context): MemoryQueryToolExecutor {
        return MemoryQueryToolExecutor(context)
    }

    /**
     * @param context appcontext
     */
    fun getFFmpegToolExecutor(context: Context): StandardFFmpegToolExecutor {
        return StandardFFmpegToolExecutor(context)
    }


    /**
     */
    fun getFFmpegInfoToolExecutor(): StandardFFmpegInfoToolExecutor {
        return StandardFFmpegInfoToolExecutor()
    }

    /**
     * @param context appcontext
     */
    fun getFFmpegConvertToolExecutor(context: Context): StandardFFmpegConvertToolExecutor {
        return StandardFFmpegConvertToolExecutor(context)
    }

    /**
     */
    fun getCalculator() = StandardCalculator

    /**
     * @param context appcontext
     */
    fun getChatManagerTool(context: Context): StandardChatManagerTool {
        return StandardChatManagerTool(context)
    }

    /**
     * @param context appcontext
     */
    fun getSSHRemoteConnectionTools(context: Context): SSHRemoteConnectionTools {
        return SSHRemoteConnectionTools(context)
    }

    /**
     * @param context appcontext
     */
    fun getTextToSpeechToolExecutor(context: Context): StandardTextToSpeechToolExecutor {
        return StandardTextToSpeechToolExecutor(context)
    }

    /**
     * @param context appcontext
     */
    fun getSpeechToTextToolExecutor(context: Context): StandardSpeechToTextToolExecutor {
        return StandardSpeechToTextToolExecutor(context)
    }

    fun getDeviceControlTools(context: Context): StandardDeviceControlTools {
        return StandardDeviceControlTools(context)
    }
}
