package com.twent.data.mnn

import android.content.Context
import android.os.Environment
import com.twent.R
import com.twent.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Serializable
data class MnnModel(
    val modelName: String,
    val size_gb: Double,
    val tags: List<String> = emptyList(),
    val sources: Map<String, String> = emptyMap(),
    val description: String = ""
)

@Serializable
data class ModelMarketData(
    val models: List<MnnModel> = emptyList()
)

@Serializable
data class MsRepoInfo(
    val Code: Int = 0,
    val Data: MsResponseData? = null,
    val Message: String? = null,
    val Success: Boolean = false
)

@Serializable
data class MsResponseData(
    val Files: List<MsFileInfo>? = null
)

@Serializable
data class MsFileInfo(
    val Name: String? = null,
    val Path: String? = null,
    val Size: Long = 0,
    val Type: String? = null
)

@Serializable
private data class PersistentDownloadState(
    val modelName: String,
    val url: String,
    val modelFolderName: String,
    val totalBytes: Long,
    val fileTasks: List<PersistentFileTask> = emptyList() // For multi-file downloads
)

@Serializable
private data class PersistentFileTask(
    val path: String,
    val size: Long
)

sealed class DownloadState {
    object Idle : DownloadState()
    object Connecting : DownloadState() // newstate，currentlyordownload
    data class Downloading(
        val progress: Float, 
        val speed: String, 
        val downloadedBytes: Long, 
        val totalBytes: Long,
        val currentFile: String = "",
        val currentFileIndex: Int = 0,
        val totalFiles: Int = 1
    ) : DownloadState()
    data class Paused(val progress: Float, val downloadedBytes: Long) : DownloadState()
    object Completed : DownloadState()
    data class Failed(val error: String) : DownloadState()
}

class MnnModelDownloadManager private constructor(private val context: Context) {
    
    companion object {
        @Volatile
        private var INSTANCE: MnnModelDownloadManager? = null

        fun getInstance(context: Context): MnnModelDownloadManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MnnModelDownloadManager(context.applicationContext).also { INSTANCE = it }
            }
        }
        private const val TAG = "MnnModelDownloadMgr"
        private const val MODEL_MARKET_URL = "https://meta.alicdn.com/data/mnn/apis/model_market.json"
        private const val CACHE_FILE_NAME = "mnn_model_market_cache.json"
        private const val PERSISTENT_STATE_FILE_NAME = "mnn_download_states.json"
        private const val TEMP_SUFFIX = ".tmp"
        
        val MODEL_DIR = File(
            com.twent.util.TwentPaths.downloadsDir(),
            "models/mnn"
        )
    }

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    
    private val downloadStates = ConcurrentHashMap<String, MutableStateFlow<DownloadState>>()
    private val pauseFlags = ConcurrentHashMap<String, Boolean>()
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private var persistentStates = ConcurrentHashMap<String, PersistentDownloadState>()


    init {
        if (!MODEL_DIR.exists()) {
            MODEL_DIR.mkdirs()
        }
        loadPersistentStates()
    }

    private fun loadPersistentStates() {
        applicationScope.launch {
            val stateFile = File(context.filesDir, PERSISTENT_STATE_FILE_NAME)
            if (!stateFile.exists()) return@launch

            try {
                val jsonString = stateFile.readText()
                if (jsonString.isBlank()) return@launch

                val states = json.decodeFromString<List<PersistentDownloadState>>(jsonString)
                persistentStates = ConcurrentHashMap(states.associateBy { it.modelName })
                AppLogger.d(TAG, "success ${states.size} downloadstate")

                states.forEach { state ->
                    val modelFolder = File(MODEL_DIR, state.modelFolderName)
                    var downloadedBytes = 0L

                    if (state.fileTasks.isNotEmpty()) {
                        state.fileTasks.forEach { task ->
                            val tempFile = File(modelFolder, "${task.path}$TEMP_SUFFIX")
                            if (tempFile.exists()) {
                                downloadedBytes += tempFile.length()
                            } else {
                                val finalFile = File(modelFolder, task.path)
                                if (finalFile.exists() && finalFile.length() == task.size) {
                                    downloadedBytes += finalFile.length()
                                }
                            }
                        }
                    } else {
                        val fileName = getFileName(state.modelName)
                        val tempFile = File(modelFolder, "$fileName$TEMP_SUFFIX")
                        if (tempFile.exists()) {
                            downloadedBytes = tempFile.length()
                        }
                    }

                    if (downloadedBytes > 0 && downloadedBytes < state.totalBytes) {
                        val progress = if (state.totalBytes > 0) downloadedBytes.toFloat() / state.totalBytes else 0f
                        updateDownloadState(state.modelName, DownloadState.Paused(progress, downloadedBytes))
                        AppLogger.d(TAG, "resume '${state.modelName}' forpausestate，into: ${"%.2f".format(progress * 100)}%")
                    } else if (downloadedBytes >= state.totalBytes && state.totalBytes > 0) {
                        removePersistentState(state.modelName)
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "statefailed", e)
            }
        }
    }

    private fun savePersistentStates() {
        applicationScope.launch {
            try {
                val stateFile = File(context.filesDir, PERSISTENT_STATE_FILE_NAME)
                val states = persistentStates.values.toList()
                if (states.isEmpty()) {
                    if (stateFile.exists()) stateFile.delete()
                } else {
                    val jsonString = json.encodeToString(
                        ListSerializer(PersistentDownloadState.serializer()),
                        states
                    )
                    stateFile.writeText(jsonString)
                }
                AppLogger.d(TAG, "successsave ${states.size} downloadstate")
            } catch (e: Exception) {
                AppLogger.e(TAG, "savestatefailed", e)
            }
        }
    }

    private fun addPersistentState(state: PersistentDownloadState) {
        persistentStates[state.modelName] = state
        savePersistentStates()
    }

    private fun removePersistentState(modelName: String) {
        if (persistentStates.containsKey(modelName)) {
            persistentStates.remove(modelName)
            savePersistentStates()
        }
    }
    
    fun getDownloadState(modelName: String): StateFlow<DownloadState> {
        return downloadStates.getOrPut(modelName) {
            val initialState = if (isModelDownloaded(modelName)) {
                DownloadState.Completed
            } else {
                DownloadState.Idle
            }
            MutableStateFlow(initialState)
        }.asStateFlow()
    }
    
    suspend fun fetchModelList(): Result<List<MnnModel>> = withContext(Dispatchers.IO) {
        var lastException: Exception? = null
        // 3 attempts with backoff — meta.alicdn.com is GFW-flaky and returns Connection reset.
        for (attempt in 1..3) {
            try {
                val request = Request.Builder()
                    .url(MODEL_MARKET_URL)
                    .header("User-Agent", "Twent/1.0 (Android)")
                    .header("Accept", "application/json")
                    .header("Connection", "close")
                    .build()
                val response = okHttpClient.newCall(request).execute()
                
                if (!response.isSuccessful) {
                    AppLogger.w(TAG, "fetchModelList HTTP ${response.code} attempt $attempt/3")
                    lastException = Exception("HTTP ${response.code}")
                    // try cache before retrying
                    val cached = loadFromCache()
                    if (cached.isSuccess && cached.getOrNull()?.isNotEmpty() == true) return@withContext cached
                    if (attempt < 3) { Thread.sleep(800L * attempt); continue }
                    return@withContext cached
                }
                
                val jsonString = response.body?.string() ?: ""
                if (jsonString.isBlank()) {
                    lastException = Exception("Empty response")
                    if (attempt < 3) { Thread.sleep(800L * attempt); continue }
                    return@withContext loadFromCache()
                }
                val marketData = json.decodeFromString<ModelMarketData>(jsonString)
                saveToCache(jsonString)
                return@withContext Result.success(marketData.models)
            } catch (e: Exception) {
                AppLogger.e(TAG, "fetchModelList attempt $attempt/3 failed: ${e.javaClass.simpleName}: ${e.message}", e)
                lastException = e
                if (attempt < 3) {
                    try { Thread.sleep(800L * attempt) } catch (_: InterruptedException) {}
                    continue
                }
            }
        }
        // Final fallback: cache -> local downloaded models as synthetic entries -> failure
        val cachedResult = loadFromCache()
        if (cachedResult.isSuccess && cachedResult.getOrNull()?.isNotEmpty() == true) return@withContext cachedResult
        // No cache: synthesize entries from already-downloaded local folders so UI is not empty
        try {
            val local = getDownloadedModels().map { dir ->
                MnnModel(modelName = dir.name, size_gb = 0.0, tags = listOf("local"), sources = emptyMap(), description = "Downloaded")
            }
            if (local.isNotEmpty()) {
                AppLogger.w(TAG, "fetchModelList falling back to ${local.size} local models after network failure")
                return@withContext Result.success(local)
            }
        } catch (_: Exception) {}
        return@withContext Result.failure(lastException ?: Exception(context.getString(R.string.mnn_no_cache_data)))
    }
    
    private fun saveToCache(jsonString: String) {
        try {
            File(context.filesDir, CACHE_FILE_NAME).writeText(jsonString)
        } catch (e: Exception) {
            AppLogger.e(TAG, "savecachefailed", e)
        }
    }
    
    private fun loadFromCache(): Result<List<MnnModel>> {
        return try {
            val cacheFile = File(context.filesDir, CACHE_FILE_NAME)
            if (!cacheFile.exists()) {
                return Result.failure(Exception(context.getString(R.string.mnn_no_cache_data)))
            }
            val jsonString = cacheFile.readText()
            val marketData = json.decodeFromString<ModelMarketData>(jsonString)
            Result.success(marketData.models)
        } catch (e: Exception) {
            AppLogger.e(TAG, "fromcachefailed", e)
            Result.failure(e)
        }
    }
    
    /**
     */
    private suspend fun fetchRepoFiles(modelScopeId: String): Result<List<MsFileInfo>> = withContext(Dispatchers.IO) {
        try {
            val parts = modelScopeId.split("/")
            if (parts.size != 2) {
                return@withContext Result.failure(Exception("Invalid ModelScope ID format: $modelScopeId"))
            }
            
            val url = "https://modelscope.cn/api/v1/models/${parts[0]}/${parts[1]}/repo/files?Recursive=1"
            AppLogger.d(TAG, "getfilelist: $url")
            
            val request = Request.Builder()
                .url(url)
                .addHeader("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.120 Mobile Safari/537.36")
                .addHeader("Accept", "application/json")
                .build()
            val response = okHttpClient.newCall(request).execute()
            
            AppLogger.d(TAG, "response: ${response.code}")
            
            if (!response.isSuccessful) {
                val error = "HTTP ${response.code}: ${response.message}"
                AppLogger.e(TAG, "getfilelistfailed: $error")
                val body = response.body?.string() ?: ""
                if (body.isNotEmpty()) {
                    AppLogger.e(TAG, "response: $body")
                }
                return@withContext Result.failure(Exception(error))
            }
            
            val jsonString = response.body?.string() ?: ""
            if (jsonString.isEmpty()) {
                AppLogger.e(TAG, "responsefornull")
                return@withContext Result.failure(Exception(context.getString(R.string.mnn_response_empty)))
            }
            
            AppLogger.d(TAG, "filelistresponselong: ${jsonString.length}")
            AppLogger.d(TAG, "filelistresponsefront500: ${jsonString.take(500)}")
            
            val repoInfo = json.decodeFromString<MsRepoInfo>(jsonString)
            
            if (!repoInfo.Success) {
                return@withContext Result.failure(Exception(repoInfo.Message ?: "Unknown error"))
            }
            
            val files = repoInfo.Data?.Files?.filter { it.Type != "tree" } ?: emptyList()
            Result.success(files)
        } catch (e: Exception) {
            AppLogger.e(TAG, "getfilelistexception: ${e.javaClass.simpleName}: ${e.message}", e)
            e.printStackTrace()
            Result.failure(e)
        }
    }
    
    suspend fun downloadModel(modelName: String, url: String) {
        val currentState = getDownloadState(modelName).value
        if (currentState is DownloadState.Downloading || currentState is DownloadState.Connecting) {
            AppLogger.w(TAG, "Download for $modelName is already in progress or connecting, ignoring click.")
            return
        }
        updateDownloadState(modelName, DownloadState.Connecting)

        downloadJobs[modelName]?.cancel()
        AppLogger.d(TAG, "Starting download for $modelName. Any existing job was cancelled.")

        val job = applicationScope.launch {
            try {
                pauseFlags[modelName] = false
                
                val modelFolderName = getLastFileName(url)
                val modelFolder = File(MODEL_DIR, modelFolderName)
                
                if (!modelFolder.exists()) {
                    modelFolder.mkdirs()
                }
                
                AppLogger.d(TAG, "========== startdownloadmodel ==========")
                AppLogger.d(TAG, "modelname: $modelName")
                AppLogger.d(TAG, "address: $url")
                AppLogger.d(TAG, "modelfile: ${modelFolder.absolutePath}")
                
                val downloadUrl = if (url.startsWith("http")) {
                    url
                } else {
                    // ModelScoperepositoryformat: owner/repo
                    val filesResult = fetchRepoFiles(url)
                    if (filesResult.isFailure) {
                        val error = context.getString(R.string.mnn_fetch_repo_files_failed, filesResult.exceptionOrNull()?.message ?: "")
                        updateDownloadState(modelName, DownloadState.Failed(error))
                        return@launch
                    }
                    
                    val files = filesResult.getOrNull() ?: emptyList()
                    val totalSize = files.sumOf { it.Size }
                    
                    val persistentTasks = files.map { PersistentFileTask(it.Path!!, it.Size) }
                    addPersistentState(PersistentDownloadState(modelName, url, modelFolderName, totalSize, persistentTasks))

                    AppLogger.d(TAG, "repositoryfilelist (${files.size} file):")
                    files.forEach { file ->
                        AppLogger.d(TAG, "  - ${file.Path} (${file.Size} section, ${file.Type})")
                    }
                    
                    downloadAllFiles(modelName, url, files, modelFolder)
                    return@launch
                }
                
                val fileName = getFileName(modelName)
                val targetFile = File(modelFolder, fileName)
                val tempFile = File(modelFolder, "$fileName$TEMP_SUFFIX")
                
                AppLogger.d(TAG, "file path: ${targetFile.absolutePath}")
                AppLogger.d(TAG, "temporaryfile path: ${tempFile.absolutePath}")
                
                AppLogger.d(TAG, "send HEAD requestgetfilelargesmall...")
                try {
                    val headRequest = Request.Builder().url(downloadUrl).head().build()
                    val headResponse = okHttpClient.newCall(headRequest).execute()
                    val serverFileSize = headResponse.header("Content-Length")?.toLongOrNull() ?: -1L
                    val responseCode = headResponse.code
                    headResponse.close()
                    
                    if (serverFileSize > 0) {
                        addPersistentState(PersistentDownloadState(modelName, url, modelFolderName, serverFileSize))
                    }

                    AppLogger.d(TAG, "HEAD response: $responseCode")
                    AppLogger.d(TAG, "servicefilelargesmall: $serverFileSize section (${formatFileSize(serverFileSize)})")
                    
                    // checkfileyesnoalreadycompletedownload
                    if (targetFile.exists()) {
                        val localFileSize = targetFile.length()
                        AppLogger.d(TAG, "nowlocalfile，largesmall: $localFileSize section (${formatFileSize(localFileSize)})")
                        
                        if (serverFileSize > 0 && localFileSize == serverFileSize) {
                            AppLogger.d(TAG, "✅ filelargesmall，alreadycompletedownload，skipdownload")
                            updateDownloadState(modelName, DownloadState.Completed)
                            return@launch
                        } else {
                            AppLogger.w(TAG, "❌ filelargesmallnot！: $serverFileSize, actually: $localFileSize")
                            AppLogger.w(TAG, "deletefile...")
                            val deleted = targetFile.delete()
                            AppLogger.d(TAG, "delete${if (deleted) "success" else "failed"}")
                        }
                    } else {
                        AppLogger.d(TAG, "localfilenotin，needwantdownload")
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "HEAD request failed: ${e.message}", e)
                    if (targetFile.exists()) {
                        AppLogger.w(TAG, "noneverifyfilecomplete，deletebacknewdownload")
                        targetFile.delete()
                    }
                }
                
                val downloadedBytes = if (tempFile.exists()) tempFile.length() else 0L
                
                if (downloadedBytes > 0) {
                    AppLogger.d(TAG, "nowtemporaryfile，using，alreadydownload: $downloadedBytes section (${formatFileSize(downloadedBytes)})")
                } else {
                    AppLogger.d(TAG, "fromstartdownload")
                }
                
                val requestBuilder = Request.Builder().url(downloadUrl)
                if (downloadedBytes > 0) {
                    requestBuilder.header("Range", "bytes=$downloadedBytes-")
                    AppLogger.d(TAG, "add Range request: bytes=$downloadedBytes-")
                }
                
                AppLogger.d(TAG, "senddownloadrequest...")
                val response = okHttpClient.newCall(requestBuilder.build()).execute()
                AppLogger.d(TAG, "response: ${response.code}")
                
                if (!response.isSuccessful && response.code != 206) {
                    val error = context.getString(R.string.mnn_download_failed_http, response.code, response.message)
                    AppLogger.e(TAG, error)
                    updateDownloadState(modelName, DownloadState.Failed(error))
                    return@launch
                }
                
                val contentLength = response.body?.contentLength() ?: 0L
                val totalBytes = if (response.code == 206) downloadedBytes + contentLength else contentLength
                
                AppLogger.d(TAG, "Content-Length: $contentLength section")
                AppLogger.d(TAG, "largesmall: $totalBytes section (${formatFileSize(totalBytes)})")
                AppLogger.d(TAG, "startdata...")

                val inputStream = response.body?.byteStream() ?: run {
                    updateDownloadState(modelName, DownloadState.Failed(context.getString(R.string.mnn_response_empty)))
                    return@launch
                }
                
                val outputStream = FileOutputStream(tempFile, downloadedBytes > 0)
                val buffer = ByteArray(8192)
                var bytesRead: Int
                var currentDownloaded = downloadedBytes
                var lastUpdateTime = System.currentTimeMillis()
                var lastDownloaded = downloadedBytes
                var loopCount = 0
                
                AppLogger.d(TAG, "intodownload...")
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    loopCount++
                    
                    if (pauseFlags[modelName] == true) {
                        AppLogger.w(TAG, "topause，pausedownload")
                        outputStream.close()
                        inputStream.close()
                        val progress = if (totalBytes > 0) currentDownloaded.toFloat() / totalBytes else 0f
                        updateDownloadState(modelName, DownloadState.Paused(progress, currentDownloaded))
                        return@launch
                    }
                    
                    outputStream.write(buffer, 0, bytesRead)
                    currentDownloaded += bytesRead
                    
                    val currentTime = System.currentTimeMillis()
                    if (currentTime - lastUpdateTime >= 500) {
                        val speedBytesPerSec = (currentDownloaded - lastDownloaded) / ((currentTime - lastUpdateTime) / 1000.0)
                        val progress = if (totalBytes > 0) currentDownloaded.toFloat() / totalBytes else 0f
                        
                        AppLogger.d(TAG, "downloadinto: ${String.format("%.2f", progress * 100)}% " +
                                "(${formatFileSize(currentDownloaded)}/${formatFileSize(totalBytes)}) " +
                                ": ${formatSpeed(speedBytesPerSec)} " +
                                "next: $loopCount")
                        
                        updateDownloadState(
                            modelName,
                            DownloadState.Downloading(progress, formatSpeed(speedBytesPerSec), currentDownloaded, totalBytes)
                        )
                        lastUpdateTime = currentTime
                        lastDownloaded = currentDownloaded
                    }
                }
                
                outputStream.close()
                inputStream.close()
                
                AppLogger.d(TAG, "downloaddone！next: $loopCount, finallargesmall: ${formatFileSize(currentDownloaded)}")
                AppLogger.d(TAG, "temporaryfile: ${tempFile.name} -> ${targetFile.name}")
                
                if (tempFile.renameTo(targetFile)) {
                    AppLogger.d(TAG, "✅ success，downloaddone")
                    updateDownloadState(modelName, DownloadState.Completed)
                    removePersistentState(modelName)
                } else {
                    AppLogger.e(TAG, "❌ failed！")
                    updateDownloadState(modelName, DownloadState.Failed(context.getString(R.string.mnn_rename_failed)))
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "========== downloadexception ==========")
                AppLogger.e(TAG, "model: $modelName", e)
                AppLogger.e(TAG, "error: ${e.javaClass.simpleName}: ${e.message}")
                e.printStackTrace()
                updateDownloadState(modelName, DownloadState.Failed(e.message ?: context.getString(R.string.mnn_unknown_error)))
            }
        }
        downloadJobs[modelName] = job
        job.invokeOnCompletion {
            downloadJobs.remove(modelName)
        }
    }

    fun pauseDownload(modelName: String) {
        pauseFlags[modelName] = true
    }

    fun cancelDownload(modelName: String) {
        downloadJobs[modelName]?.cancel()
        downloadJobs.remove(modelName)
        updateDownloadState(modelName, DownloadState.Idle)
    }

    fun deleteModel(modelName: String): Boolean {
        return try {
            val folderName = getLastFileName(modelName)
            val modelFolder = File(MODEL_DIR, folderName)
            
            val deleted = if (modelFolder.exists() && modelFolder.isDirectory) {
                modelFolder.deleteRecursively()
            } else {
                val fileName = getFileName(modelName)
                val targetFile = File(MODEL_DIR, fileName)
                val tempFile = File(MODEL_DIR, "$fileName$TEMP_SUFFIX")
                targetFile.delete() or tempFile.delete()
            }
            
            removePersistentState(modelName)
            updateDownloadState(modelName, DownloadState.Idle)
            deleted
        } catch (e: Exception) {
            AppLogger.e(TAG, "deletemodelfailed", e)
            false
        }
    }
    
    fun getDownloadedModels(): List<File> {
        return MODEL_DIR.listFiles { file ->
            file.isDirectory && !file.name.endsWith(TEMP_SUFFIX)
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }
    
    fun isModelDownloaded(modelName: String): Boolean {
        val folderName = getLastFileName(modelName)
        val modelFolder = File(MODEL_DIR, folderName)
        return modelFolder.exists() && modelFolder.isDirectory
    }
    
    private fun updateDownloadState(modelName: String, state: DownloadState) {
        val stateFlow = downloadStates.getOrPut(modelName) { MutableStateFlow(state) }
        stateFlow.value = state
    }
    
    private fun getFileName(modelName: String): String {
        return if (modelName.endsWith(".mnn")) modelName else "$modelName.mnn"
    }
    
    private fun formatSpeed(bytesPerSecond: Double): String {
        return when {
            bytesPerSecond < 1024 -> String.format("%.0f B/s", bytesPerSecond)
            bytesPerSecond < 1024 * 1024 -> String.format("%.2f KB/s", bytesPerSecond / 1024)
            else -> String.format("%.2f MB/s", bytesPerSecond / (1024 * 1024))
        }
    }
    
    fun formatFileSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format("%.2f KB", bytes / 1024.0)
            bytes < 1024 * 1024 * 1024 -> String.format("%.2f MB", bytes / (1024.0 * 1024))
            else -> String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024))
        }
    }
    
    private fun getLastFileName(path: String): String {
        // e.g.: "moxin-org/moxin-chat-7b" -> "moxin-chat-7b"
        return path.substringAfterLast('/')
    }
    
    /**
     */
    private suspend fun downloadAllFiles(
        modelName: String,
        repositoryPath: String,
        files: List<MsFileInfo>,
        modelFolder: File
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            var totalBytes = 0L
            val downloadTasks = mutableListOf<Pair<MsFileInfo, File>>()
            
            for (file in files) {
                if (file.Type == "tree") continue // skipdirectory
                
                val targetFile = File(modelFolder, file.Path ?: continue)
                targetFile.parentFile?.mkdirs()
                
                downloadTasks.add(file to targetFile)
                totalBytes += file.Size
            }
            
            AppLogger.d(TAG, "download ${downloadTasks.size} file，largesmall: ${formatFileSize(totalBytes)}")
            
            var downloadedBytes = 0L
            var currentFileIndex = 0
            
            for ((fileInfo, targetFile) in downloadTasks) {
                currentFileIndex++
                val fileName = fileInfo.Path ?: continue
                
                AppLogger.d(TAG, "downloadfile [$currentFileIndex/${downloadTasks.size}]: $fileName")
                
                if (targetFile.exists() && targetFile.length() == fileInfo.Size) {
                    AppLogger.d(TAG, "filealreadyin，skip: $fileName")
                    downloadedBytes += fileInfo.Size
                    
                    val progress = downloadedBytes.toFloat() / totalBytes
                    updateDownloadState(
                        modelName,
                        DownloadState.Downloading(
                            progress = progress,
                            speed = "0 B/s",
                            downloadedBytes = downloadedBytes,
                            totalBytes = totalBytes,
                            currentFile = fileName,
                            currentFileIndex = currentFileIndex,
                            totalFiles = downloadTasks.size
                        )
                    )
                    continue
                }
                
                // builddownloadURL
                val downloadUrl = String.format(
                    "https://modelscope.cn/api/v1/models/%s/repo?FilePath=%s",
                    repositoryPath,
                    fileName
                )
                
                val tempFile = File(targetFile.parentFile, "${targetFile.name}$TEMP_SUFFIX")
                
                val existingBytes = if (tempFile.exists()) tempFile.length() else 0L
                downloadedBytes += existingBytes
                
                val request = Request.Builder()
                    .url(downloadUrl)
                    .apply {
                        if (existingBytes > 0) {
                            addHeader("Range", "bytes=$existingBytes-")
                        }
                    }
                    .build()
                
                val response = okHttpClient.newCall(request).execute()
                
                if (!response.isSuccessful && response.code != 206) {
                    response.close()
                    val error = context.getString(R.string.mnn_download_file_failed, fileName, response.code.toString())
                    updateDownloadState(modelName, DownloadState.Failed(error))
                    return@withContext Result.failure(Exception(error))
                }
                
                // downloadfilecontent
                response.body?.byteStream()?.use { input ->
                    FileOutputStream(tempFile, existingBytes > 0).use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var lastUpdateTime = System.currentTimeMillis()
                        var lastDownloadedBytes = downloadedBytes
                        
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            // checkyesnopause
                            if (pauseFlags[modelName] == true) {
                                response.close()
                                val progress = downloadedBytes.toFloat() / totalBytes
                                updateDownloadState(
                                    modelName,
                                    DownloadState.Paused(progress, downloadedBytes)
                                )
                                return@withContext Result.failure(Exception(context.getString(R.string.mnn_download_paused)))
                            }
                            
                            output.write(buffer, 0, bytesRead)
                            downloadedBytes += bytesRead
                            
                            val currentTime = System.currentTimeMillis()
                            if (currentTime - lastUpdateTime >= 500) {
                                val deltaTime = (currentTime - lastUpdateTime) / 1000.0
                                val deltaBytes = downloadedBytes - lastDownloadedBytes
                                val speed = formatSpeed(deltaBytes / deltaTime)
                                val progress = downloadedBytes.toFloat() / totalBytes
                                
                                updateDownloadState(
                                    modelName,
                                    DownloadState.Downloading(
                                        progress = progress,
                                        speed = speed,
                                        downloadedBytes = downloadedBytes,
                                        totalBytes = totalBytes,
                                        currentFile = fileName,
                                        currentFileIndex = currentFileIndex,
                                        totalFiles = downloadTasks.size
                                    )
                                )
                                
                                lastUpdateTime = currentTime
                                lastDownloadedBytes = downloadedBytes
                            }
                        }
                    }
                }
                
                response.close()
                
                if (tempFile.exists()) {
                    tempFile.renameTo(targetFile)
                }
                
                AppLogger.d(TAG, "filedownloaddone: $fileName")
            }
            
            AppLogger.d(TAG, "filedownloaddone！modelfile: ${modelFolder.absolutePath}")
            updateDownloadState(modelName, DownloadState.Completed)
            removePersistentState(modelName)
            
            Result.success(modelFolder)
        } catch (e: Exception) {
            AppLogger.e(TAG, "downloadfailed", e)
            updateDownloadState(modelName, DownloadState.Failed(e.message ?: context.getString(R.string.mnn_unknown_error)))
            Result.failure(e)
        }
    }
}

