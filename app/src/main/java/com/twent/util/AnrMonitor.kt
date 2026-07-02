package com.twent.util

import android.content.Context
import android.os.Debug
import android.os.Handler
import android.os.Looper
import com.twent.util.AppLogger
import com.twent.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.StringWriter
import java.io.PrintWriter
import java.lang.reflect.Field
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 
 * @param context appcontext
 * @param tag logtag
 */
class AnrMonitor(
    private val context: Context, 
    private val coroutineScope: CoroutineScope,
    private val tag: String = "AnrMonitor"
) {
    companion object {
        private const val ANR_THRESHOLD_MS = 1000L     // 1，ANRvalue
        private const val WARNING_THRESHOLD_MS = 500L // 0.5，warningvalue
        private const val SAMPLING_INTERVAL_MS = 100L  // 100between
        private const val MAX_STACK_TRACES = 10        // mostlargeheapstacktrace
        
        private const val MAIN_THREAD_NAME = "main"
    }
    
    private val running = AtomicBoolean(false)
    private val lastResponseTime = AtomicLong(System.currentTimeMillis())
    private var monitoringJob: Job? = null
    private val mainThreadHandler = Handler(Looper.getMainLooper())
    
    private var scheduledExecutor: ScheduledExecutorService? = null
    
    private val anrCount = AtomicInteger(0)
    private val warningCount = AtomicInteger(0)
    private val maxBlockDuration = AtomicLong(0)
    
    // heapstacktracehistory
    private val stackTraces = mutableListOf<Pair<Long, String>>()
    
    private val callerInfo = ConcurrentHashMap<String, String>()
    
    private var mainThread: Thread? = null
    
    private var lastAnrAnalysis: String? = null
    
    /**
     */
    fun start() {
        if (running.getAndSet(true)) {
            AppLogger.w(tag, "ANRalreadyviainmedium")
            return
        }
        
        AppLogger.d(tag, "startANR")
        lastResponseTime.set(System.currentTimeMillis())
        
        try {
            mainThread = getMainThread()
            AppLogger.d(tag, "alreadygetthreadreference: $mainThread")
        } catch (e: Exception) {
            AppLogger.e(tag, "getthreadreferencefailed", e)
        }
        
        try {
            monitoringJob = coroutineScope.launch(Dispatchers.Default) {
                while (running.get()) {
                    checkMainThreadHealth()
                    delay(SAMPLING_INTERVAL_MS)
                }
            }
        } catch (e: Exception) {
            AppLogger.e(tag, "coroutinestartfailed，usingthread", e)
            startUsingExecutor()
        }
    }
    
    /**
     */
    private fun startUsingExecutor() {
        if (scheduledExecutor == null || scheduledExecutor?.isShutdown == true) {
            scheduledExecutor = Executors.newSingleThreadScheduledExecutor { r ->
                val t = Thread(r, "AnrMonitor-Watchdog")
                t.priority = Thread.MAX_PRIORITY
                t.isDaemon = true
                t
            }
        }
        
        scheduledExecutor?.scheduleAtFixedRate({
            if (running.get()) {
                checkMainThreadHealth()
            } else {
                scheduledExecutor?.shutdown()
            }
        }, 0, SAMPLING_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }
    
    /**
     */
    fun stop() {
        if (!running.getAndSet(false)) {
            return
        }
        
        AppLogger.d(tag, "stopANR，result：ANRnext=${anrCount.get()}, warningnext=${warningCount.get()}, mostlongblockingwhenbetween=${maxBlockDuration.get()}ms")
        monitoringJob?.cancel()
        scheduledExecutor?.shutdown()
        
        if (anrCount.get() > 0 || warningCount.get() > 0) {
            saveAnrReport()
        }
    }
    
    /**
     */
    fun reportThreadHealthy() {
        lastResponseTime.set(System.currentTimeMillis())
    }
    
    /**
     */
    fun reportSlowResponse(responseTime: Long) {
        if (responseTime > WARNING_THRESHOLD_MS) {
            warningCount.incrementAndGet()
            if (responseTime > maxBlockDuration.get()) {
                maxBlockDuration.set(responseTime)
            }
            
            if (responseTime > ANR_THRESHOLD_MS) {
                val anrCount = anrCount.incrementAndGet()
                AppLogger.e(tag, "tocancanANR! responsewhenbetween: ${responseTime}ms, yes${anrCount}nextANR")
                captureFullThreadDump()
            } else {
                AppLogger.w(tag, "threadresponseslow: ${responseTime}ms")
            }
        }
    }
    
    /**
     */
    fun addCallerInfo(key: String, info: String) {
        callerInfo[key] = "[$key] $info (${SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())})"
    }
    
    /**
     */
    private fun checkMainThreadHealth() {
        mainThreadHandler.post {
            reportThreadHealthy()
        }

        val now = System.currentTimeMillis()
        val lastResponse = lastResponseTime.get()
        val timeSinceLastResponse = now - lastResponse
        
        if (timeSinceLastResponse > WARNING_THRESHOLD_MS) {
            val message = context.getString(R.string.anr_main_thread_not_responding, timeSinceLastResponse)
            
            if (timeSinceLastResponse > ANR_THRESHOLD_MS) {
                AppLogger.e(tag, "$message - cancanANR!")
                anrCount.incrementAndGet()
                
                captureFullThreadDump()
                
                if (timeSinceLastResponse > maxBlockDuration.get()) {
                    maxBlockDuration.set(timeSinceLastResponse)
                }
            } else {
                AppLogger.w(tag, "$message - warning")
                warningCount.incrementAndGet()
            }
        }
    }
    
    /**
     */
    private fun captureMainThreadStack() {
        mainThreadHandler.post {
            try {
                val stackTrace = Thread.currentThread().stackTrace
                    .drop(3) // skipfront（VMrelated）
                    .joinToString("\n") { "    at $it" }
                    
                val timeStamp = System.currentTimeMillis()
                val trace = Pair(timeStamp, stackTrace)
                
                synchronized(stackTraces) {
                    stackTraces.add(trace)
                    if (stackTraces.size > MAX_STACK_TRACES) {
                        stackTraces.removeAt(0)
                    }
                }
                
                val analysis = analyzeStackTrace(stackTrace)
                
                AppLogger.e(tag, "threadheapstacktrace:\n$stackTrace\n$analysis")
            } catch (e: Exception) {
                AppLogger.e(tag, "heapstackfailed", e)
            }
        }
    }
    
    /**
     */
    private fun getMainThread(): Thread? {
        try {
            Looper.getMainLooper().thread?.let { return it }
            
            val threadGroup = Thread.currentThread().threadGroup ?: return null
            val threadCount = threadGroup.activeCount()
            val threads = arrayOfNulls<Thread>(threadCount)
            threadGroup.enumerate(threads)
            
            return threads.filterNotNull().find { it.name == MAIN_THREAD_NAME }
        } catch (e: Exception) {
            AppLogger.e(tag, "getthreadfailed", e)
            return null
        }
    }
    
    /**
     */
    private fun captureFullThreadDump() {
        try {
            val sbDump = StringBuilder()
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
            
            sbDump.append(context.getString(R.string.anr_thread_dump_header, dateFormat.format(Date())))
            
            val mainThreadStack: String = mainThread?.let {
                try {
                    val stackTraceElements = it.stackTrace
                    val stackStr = stackTraceElements.joinToString("\n") { element -> "    at $element" }
                    context.getString(R.string.anr_main_thread_with_state, it.name, it.state, stackStr)
                } catch (e: Exception) {
                    context.getString(R.string.anr_cannot_get_main_thread_stack, e.message ?: "")
                }
            } ?: context.getString(R.string.anr_cannot_get_main_thread_ref)
            
            sbDump.append(context.getString(R.string.anr_main_thread_section, mainThreadStack))
            
            val analysis = analyzeStackTrace(mainThreadStack)
            
            if (analysis == lastAnrAnalysis) {
                AppLogger.w(tag, "torepeatANR，skipoutput")
                return
            }
            
            lastAnrAnalysis = analysis

            sbDump.append(context.getString(R.string.anr_analysis_section, analysis))

            if (callerInfo.isNotEmpty()) {
                sbDump.append(context.getString(R.string.anr_recent_call_info))
                callerInfo.forEach { (_, info) -> sbDump.append("$info\n") }
                sbDump.append("\n")
            }
            
            val timestamp = System.currentTimeMillis()
            val trace = Pair(timestamp, sbDump.toString())
            
            // updateheapstacktracehistory
            synchronized(stackTraces) {
                stackTraces.add(trace)
                if (stackTraces.size > MAX_STACK_TRACES) {
                    stackTraces.removeAt(0)
                }
            }
            
            AppLogger.e(tag, "toANR! completethread:\n${sbDump}")
            
        } catch (e: Exception) {
            AppLogger.e(tag, "threadfailed", e)
            captureMainThreadStack()
        }
    }
    
    /**
     */
    private fun analyzeStackTrace(stackTrace: String): String {
        val analysis = StringBuilder()
        val targetPackage = "com.twent"
        val lines = mutableListOf<String>()
        
        for (line in stackTrace.lines()) {
            val atIndex = line.indexOf("at ")
            if (atIndex >= 0) {
                val stackPart = line.substring(atIndex + 3).trim()
                if (stackPart.startsWith(targetPackage)) {
                    lines.add(line.trim())
                }
            }
        }
        
        if (lines.isNotEmpty()) {
            analysis.append(context.getString(R.string.anr_package_calls, targetPackage, lines.size))
            lines.forEach { line ->
                analysis.append("$line\n")
            }
        } else {
            analysis.append(context.getString(R.string.anr_cannot_extract_package_info, targetPackage))
        }
        
        return analysis.toString()
    }
    
    /**
     */
    private fun saveAnrReport() {
        try {
            val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
            val timestamp = dateFormat.format(Date())
            val fileName = "anr_report_${timestamp}.txt"
            
            val file = File(context.getExternalFilesDir("anr_reports"), fileName)
            file.parentFile?.mkdirs()
            
            FileOutputStream(file).use { fos ->
                OutputStreamWriter(fos).use { writer ->
                    writer.write(context.getString(R.string.anr_report_header))
                    writer.write(context.getString(R.string.anr_report_time, SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())))
                    writer.write(context.getString(R.string.anr_report_anr_count, anrCount.get()))
                    writer.write(context.getString(R.string.anr_report_warning_count, warningCount.get()))
                    writer.write(context.getString(R.string.anr_report_max_block, maxBlockDuration.get()))

                    writer.write(context.getString(R.string.anr_system_info_header))
                    writer.write(context.getString(R.string.anr_android_version, android.os.Build.VERSION.SDK_INT))
                    writer.write(context.getString(R.string.anr_device, android.os.Build.MANUFACTURER, android.os.Build.MODEL))
                    writer.write(context.getString(R.string.anr_memory_info))
                    val rt = Runtime.getRuntime()
                    writer.write(context.getString(R.string.anr_max_memory, rt.maxMemory() / 1024 / 1024))
                    writer.write(context.getString(R.string.anr_allocated_memory, rt.totalMemory() / 1024 / 1024))
                    writer.write(context.getString(R.string.anr_free_memory, rt.freeMemory() / 1024 / 1024))

                    writer.write(context.getString(R.string.anr_stack_trace_history_header))
                    synchronized(stackTraces) {
                        stackTraces.forEach { (time, stack) ->
                            val timeStr = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date(time))
                            writer.write(context.getString(R.string.anr_time, timeStr))
                            writer.write("$stack\n\n")
                        }
                    }

                    writer.write(context.getString(R.string.anr_caller_info_header))
                    callerInfo.forEach { (_, info) -> 
                        writer.write("$info\n") 
                    }
                }
            }
            
            AppLogger.i(tag, "ANRalreadysaveto: ${file.absolutePath}")
        } catch (e: Exception) {
            AppLogger.e(tag, "saveANRfailed", e)
        }
    }
} 