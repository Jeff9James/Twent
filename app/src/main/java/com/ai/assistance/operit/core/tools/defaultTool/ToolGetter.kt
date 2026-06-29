package com.ai.assistance.operit.core.tools.defaultTool

import android.content.Context
import com.ai.assistance.operit.core.tools.defaultTool.accessbility.*
import com.ai.assistance.operit.core.tools.defaultTool.standard.*
import com.ai.assistance.operit.data.repository.UIHierarchyManager
import com.ai.assistance.operit.util.AppLogger

/** 工具获取器 - 统一使用无障碍权限级别的工具实现 */
object ToolGetter {

    /**
     * 获取文件系统工具
     * @param context 应用上下文
     * @return 无障碍文件系统工具实现
     */
    fun getFileSystemTools(context: Context): StandardFileSystemTools {
        return AccessibilityFileSystemTools(context)
    }

    /**
     * 获取Shell工具执行器
     * @param context 应用上下文
     * @return Shell工具执行器实现
     */
    fun getShellToolExecutor(context: Context): StandardShellToolExecutor {
        return StandardShellToolExecutor(context)
    }

    /**
     * 获取UI工具
     * @param context 应用上下文
     * @return 无障碍UI工具实现
     */
    fun getUITools(context: Context): StandardUITools {
        return AccessibilityUITools(context)
    }

    /**
     * 获取系统操作工具
     * @param context 应用上下文
     * @return 无障碍系统操作工具实现
     */
    fun getSystemOperationTools(context: Context): StandardSystemOperationTools {
        return AccessibilitySystemOperationTools(context)
    }

    /**
     * 获取设备信息工具执行器
     * @param context 应用上下文
     * @return 无障碍设备信息工具执行器实现
     */
    fun getDeviceInfoToolExecutor(context: Context): StandardDeviceInfoToolExecutor {
        return AccessibilityDeviceInfoToolExecutor(context)
    }

    /**
     * 获取HTTP工具
     * @param context 应用上下文
     * @return HTTP工具实现（只有标准版本）
     */
    fun getHttpTools(context: Context): StandardHttpTools {
        return StandardHttpTools(context)
    }

    /**
     * 获取Web访问工具
     * @param context 应用上下文
     * @return Web访问工具实现（只有标准版本）
     */
    fun getWebVisitTool(context: Context): StandardWebVisitTool {
        return StandardWebVisitTool(context)
    }

    /**
     * 获取Intent工具执行器
     * @param context 应用上下文
     * @return Intent工具执行器实现（只有标准版本）
     */
    fun getIntentToolExecutor(context: Context): StandardIntentToolExecutor {
        return StandardIntentToolExecutor(context)
    }

    /**
     * 获取发送广播工具执行器
     * @param context 应用上下文
     * @return 发送广播工具执行器实现（只有标准版本）
     */
    fun getSendBroadcastToolExecutor(context: Context): StandardSendBroadcastToolExecutor {
        return StandardSendBroadcastToolExecutor(context)
    }

    /**
     * 获取终端命令执行器
     * @param context 应用上下文
     * @return 终端命令执行器实现（只有标准版本）
     */
    fun getTerminalCommandExecutor(context: Context): StandardTerminalCommandExecutor {
        return StandardTerminalCommandExecutor(context)
    }

    /**
     * 获取内存查询工具执行器
     * @param context 应用上下文
     * @return 内存查询工具执行器实现（只有标准版本）
     */
    fun getMemoryQueryToolExecutor(context: Context): MemoryQueryToolExecutor {
        return MemoryQueryToolExecutor(context)
    }

    /**
     * 获取FFmpeg工具执行器
     * @param context 应用上下文
     * @return FFmpeg工具执行器实现（只有标准版本）
     */
    fun getFFmpegToolExecutor(context: Context): StandardFFmpegToolExecutor {
        return StandardFFmpegToolExecutor(context)
    }


    /**
     * 获取FFmpeg信息工具执行器
     * @return FFmpeg信息工具执行器实现（只有标准版本）
     */
    fun getFFmpegInfoToolExecutor(): StandardFFmpegInfoToolExecutor {
        return StandardFFmpegInfoToolExecutor()
    }

    /**
     * 获取FFmpeg转换工具执行器
     * @param context 应用上下文
     * @return FFmpeg转换工具执行器实现（只有标准版本）
     */
    fun getFFmpegConvertToolExecutor(context: Context): StandardFFmpegConvertToolExecutor {
        return StandardFFmpegConvertToolExecutor(context)
    }

    /**
     * 获取计算器
     * @return 计算器实现（只有标准版本）
     */
    fun getCalculator() = StandardCalculator

    /**
     * 获取对话管理工具
     * @param context 应用上下文
     * @return 对话管理工具实现（只有标准版本）
     */
    fun getChatManagerTool(context: Context): StandardChatManagerTool {
        return StandardChatManagerTool(context)
    }

    /**
     * 获取SSH远程连接工具
     * @param context 应用上下文
     * @return SSH远程连接工具实现（独立于终端）
     */
    fun getSSHRemoteConnectionTools(context: Context): SSHRemoteConnectionTools {
        return SSHRemoteConnectionTools(context)
    }

    /**
     * 获取文本转语音工具执行器
     * @param context 应用上下文
     * @return 文本转语音工具执行器实现（只有标准版本）
     */
    fun getTextToSpeechToolExecutor(context: Context): StandardTextToSpeechToolExecutor {
        return StandardTextToSpeechToolExecutor(context)
    }

    /**
     * 获取语音转文本工具执行器
     * @param context 应用上下文
     * @return 语音转文本工具执行器实现（只有标准版本）
     */
    fun getSpeechToTextToolExecutor(context: Context): StandardSpeechToTextToolExecutor {
        return StandardSpeechToTextToolExecutor(context)
    }

    fun getDeviceControlTools(context: Context): StandardDeviceControlTools {
        return StandardDeviceControlTools(context)
    }
}
