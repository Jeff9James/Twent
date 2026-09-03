package com.twent.ui.features.settings.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twent.R
import com.twent.api.chat.local.CuratedLocalModels
import com.twent.api.chat.local.CuratedModel
import com.twent.api.chat.llmprovider.LlamaProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

// ── ToolNeuron gospel helpers (formatBytes, extractQuant, paramCount) ───────
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824f)
    bytes >= 1_048_576L -> "%.0f MB".format(bytes / 1_048_576f)
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024f)
    else -> "$bytes B"
}
private fun extractQuant(filename: String): String {
    val q = Regex("""Q\d+_K_[MSL]|Q\d+_0|F16|BF16|Q8_0""", RegexOption.IGNORE_CASE).find(filename)?.value
    return q ?: "GGUF"
}
private fun extractParamCount(displayName: String): String {
    val m = Regex("""(\d+(\.\d+)?)\s*B""", RegexOption.IGNORE_CASE).find(displayName)
    return m?.value ?: ""
}

// ── Multimodal curated (ToolNeuron ModelCatalog.getBuiltInModels() gospel) ──
// LLM = curated GGUF (CuratedLocalModels). Image/Vision = SD rows. Speech = sherpa STT/TTS.
// Paths mirror ToolNeuron: LLM → LlamaProvider.getModelsDir(), Image → sd_models/, Speech → sherpa_models/
private enum class LocalTab { LLM, VISION, IMAGE_GEN, SPEECH }

private data class MultimodalEntry(
    val id: String, // unique
    val displayName: String,
    val repoId: String, // for display
    val fileName: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val destSubdir: String, // relative to filesDir or downloadsDir
    val tags: List<String>,
    val description: String
)

private fun multimodalCatalog(): Map<LocalTab, List<MultimodalEntry>> = mapOf(
    LocalTab.VISION to listOf(
        MultimodalEntry(
            id = "vision-llava-1.5-7b-q4",
            displayName = "LLaVA 1.5 7B (Vision, Q4_K_M)",
            repoId = "llava-hf/llava-1.5-7b-gguf",
            fileName = "llava-1.5-7b-q4_k_m.gguf",
            sizeBytes = 4_200_000_000L,
            downloadUrl = "https://huggingface.co/llava-hf/llava-1.5-7b-gguf/resolve/main/llava-1.5-7b-q4_k_m.gguf",
            destSubdir = "vision",
            tags = listOf("Vision", "VLM", "7B"),
            description = "Vision-language model for image understanding."
        ),
        MultimodalEntry(
            id = "vision-moondream2-q4",
            displayName = "Moondream2 (Vision, Q4)",
            repoId = "vikhyatk/moondream2",
            fileName = "moondream2-q4_k_m.gguf",
            sizeBytes = 1_900_000_000L,
            downloadUrl = "https://huggingface.co/vikhyatk/moondream2/resolve/main/moondream2-q4_k_m.gguf",
            destSubdir = "vision",
            tags = listOf("Vision", "Light", "1.8B"),
            description = "Small VLM, fast on-device."
        )
    ),
    LocalTab.IMAGE_GEN to listOf(
        // Mirrors ModelCatalog.imageModels() — SD NPU/CPU + upscaler; ToolNeuron stores in sd_models/
        MultimodalEntry("sd-anythingv5", "Anything V5 (SD 1.5, CPU)", "image-gen-cpu", "AnythingV5.zip", 2_100_000_000L, "https://huggingface.co/ToolNeuron/sd-models/resolve/main/AnythingV5.zip", "sd_models", listOf("Image", "Anime", "SD 1.5"), "Anime-style Stable Diffusion 1.5"),
        MultimodalEntry("sd-qteamix", "QteaMix (SD 1.5, CPU)", "image-gen-cpu", "QteaMix.zip", 2_000_000_000L, "https://huggingface.co/ToolNeuron/sd-models/resolve/main/QteaMix.zip", "sd_models", listOf("Image", "Chibi", "SD 1.5"), "Chibi/pastel SD 1.5"),
        MultimodalEntry("sd-realistic", "Absolute Reality (SD 1.5, CPU)", "image-gen-cpu", "AbsoluteReality.zip", 2_100_000_000L, "https://huggingface.co/ToolNeuron/sd-models/resolve/main/AbsoluteReality.zip", "sd_models", listOf("Image", "Realistic", "SD 1.5"), "Photorealistic SD 1.5"),
        MultimodalEntry("upscaler-anime", "Real-ESRGAN x4 Anime", "image-gen-upscaler", "realesrgan_x4plus_anime_6b.zip", 18_000_000L, "https://huggingface.co/ToolNeuron/upscalers/resolve/main/realesrgan_x4plus_anime_6b.zip", "sd_models", listOf("Upscaler", "Anime"), "4× anime upscaler"),
        MultimodalEntry("upscaler-real", "UltraSharp v2 Lite (Real)", "image-gen-upscaler", "4x_UltraSharpV2_Lite.zip", 5_000_000L, "https://huggingface.co/ToolNeuron/upscalers/resolve/main/4x_UltraSharpV2_Lite.zip", "sd_models", listOf("Upscaler", "Photo"), "4× photo upscaler"),
    ),
    LocalTab.SPEECH to listOf(
        // ToolNeuron ModelCatalog STT/TTS rows (sherpa-onnx github releases)
        MultimodalEntry("tts-piper-amy-low", "Piper Amy · Low (TTS, EN)", "sherpa-onnx/tts", "vits-piper-en_US-amy-low.tar.bz2", 45_000_000L, "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-low.tar.bz2", "sherpa_models", listOf("TTS", "English", "Piper"), "Fast single-speaker English TTS"),
        MultimodalEntry("tts-piper-libritts", "Piper LibriTTS · Medium (TTS, EN)", "sherpa-onnx/tts", "vits-piper-en_US-libritts_r-medium.tar.bz2", 120_000_000L, "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-libritts_r-medium.tar.bz2", "sherpa_models", listOf("TTS", "English", "Multi-speaker"), "Multi-speaker English TTS"),
        MultimodalEntry("stt-whisper-tiny-en", "Whisper Tiny EN (STT)", "sherpa-onnx/asr", "sherpa-onnx-whisper-tiny.en.tar.bz2", 75_000_000L, "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.en.tar.bz2", "sherpa_models", listOf("STT", "English", "Whisper"), "Fast English speech-to-text"),
        MultimodalEntry("stt-whisper-tiny", "Whisper Tiny Multi (STT)", "sherpa-onnx/asr", "sherpa-onnx-whisper-tiny.tar.bz2", 75_000_000L, "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2", "sherpa_models", listOf("STT", "Multilingual", "Whisper"), "Multilingual speech-to-text"),
    )
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LocalModelDownloadScreen(
    onBack: () -> Unit,
    onModelSelected: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Per-model state — gospel: ToolNeuron HxdManager.tasks Map<Int,HxdState>, MAX_CONCURRENT=3, per-row cancel.
    val progressMap = remember { mutableStateMapOf<String, Float>() }
    val jobsMap = remember { mutableStateMapOf<String, Job>() }
    var selectedTab by remember { mutableStateOf(LocalTab.LLM) }
    var existingFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var onDeviceFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var hfInput by remember { mutableStateOf("") }
    var hfError by remember { mutableStateOf<String?>(null) }
    var hfBusy by remember { mutableStateOf(false) }
    var deleteTargetFile by remember { mutableStateOf<File?>(null) }
    var deleteTargetLabel by remember { mutableStateOf("") }
    var showDeleteDialog by remember { mutableStateOf(false) }

    fun destFileFor(subdir: String, fileName: String): File = when (subdir) {
        "vision", "sherpa_models", "sd_models" -> File(context.filesDir, "$subdir/$fileName").also { it.parentFile?.mkdirs() }
        else -> File(LlamaProvider.getModelsDir(), fileName).also { it.parentFile?.mkdirs() }
    }
    fun refreshExisting() {
        val llmFiles = LlamaProvider.getModelsDir().listFiles()?.toList() ?: emptyList()
        val llm = llmFiles.map { it.name }
        val extraFiles = listOf("vision", "sd_models", "sherpa_models").flatMap { d ->
            File(context.filesDir, d).listFiles()?.toList() ?: emptyList()
        }
        val extra = extraFiles.map { it.name }
        existingFiles = (llm + extra).toSet()
        onDeviceFiles = (llmFiles + extraFiles).sortedByDescending { it.length() }
    }
    LaunchedEffect(Unit) { refreshExisting() }

    // SAF file upload — gospel: InstalledModelCard / HomeScreenBody / ModelSetupScreen
    // rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) + takePersistableUriPermission + copy via ContentResolver
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        var name = "model.gguf"
        var size = 0L
        cursor?.use {
            if (it.moveToFirst()) {
                val ni = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = it.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0) name = it.getString(ni) ?: name
                if (si >= 0) size = it.getLong(si)
            }
        }
        if (!name.endsWith(".gguf", true) && !name.endsWith(".bin", true) && !name.endsWith(".onnx", true)) {
            Toast.makeText(context, "Pick a .gguf / .bin model file", Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        val dest = File(LlamaProvider.getModelsDir(), name)
        if (dest.exists()) {
            Toast.makeText(context, "Already exists: $name", Toast.LENGTH_SHORT).show()
            refreshExisting(); onModelSelected(name); return@rememberLauncherForActivityResult
        }
        val job = scope.launch(Dispatchers.IO) {
            try {
                LlamaProvider.getModelsDir().mkdirs()
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (isActive) {
                            val r = input.read(buf)
                            if (r == -1) break
                            out.write(buf, 0, r); total += r
                            if (size > 0) {
                                val p = (total.toFloat() / size).coerceIn(0f, 1f)
                                withContext(Dispatchers.Main) { progressMap[name] = p }
                            }
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Imported $name", Toast.LENGTH_SHORT).show()
                    refreshExisting(); onModelSelected(name)
                }
            } catch (e: Exception) {
                dest.delete()
                withContext(Dispatchers.Main) { Toast.makeText(context, "Import failed: ${e.message}", Toast.LENGTH_LONG).show() }
            } finally {
                withContext(Dispatchers.Main) { progressMap.remove(name); jobsMap.remove(name) }
            }
        }
        jobsMap[name] = job
        progressMap[name] = 0f
    }

    fun enqueueDownload(id: String, url: String, dest: File, fileName: String) {
        if (jobsMap.containsKey(id)) return
        // Enforce MAX_CONCURRENT=3 like HxdService.semaphore
        if (jobsMap.size >= 3) {
            Toast.makeText(context, "Max 3 concurrent downloads — cancel one first", Toast.LENGTH_SHORT).show()
            return
        }
        dest.parentFile?.mkdirs()
        val job = scope.launch(Dispatchers.IO) {
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(30, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true).build()
                val req = Request.Builder().url(url).header("User-Agent", "Twent/1.0").build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
                    val body = resp.body ?: throw Exception("Empty body")
                    val total = body.contentLength()
                    val tmp = File(dest.absolutePath + ".tmp")
                    body.byteStream().use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(8192)
                            var downloaded = 0L
                            while (isActive) {
                                val r = input.read(buf)
                                if (r == -1) break
                                out.write(buf, 0, r); downloaded += r
                                if (total > 0) {
                                    val p = (downloaded.toFloat() / total).coerceIn(0f, 1f)
                                    withContext(Dispatchers.Main) { progressMap[id] = p }
                                }
                            }
                        }
                    }
                    if (!isActive) { tmp.delete(); throw kotlinx.coroutines.CancellationException("Cancelled") }
                    // Validate GGUF magic — HF gated/404 HTML saved as .gguf causes native SIGABRT -> silent "has a bug" toast
                    val valid = try {
                        tmp.inputStream().use { ins ->
                            val hdr = ByteArray(4)
                            if (ins.read(hdr) != 4) false
                            else hdr[0] == 'G'.code.toByte() && hdr[1] == 'G'.code.toByte() && hdr[2] == 'U'.code.toByte() && hdr[3] == 'F'.code.toByte()
                        }
                    } catch (_: Exception) { false }
                    if (!valid && dest.absolutePath.endsWith(".gguf", true)) {
                        tmp.delete()
                        throw Exception("Downloaded file is not a valid GGUF (gated model or 404 HTML). If gated, set HF token in settings and retry.")
                    }
                    // rename may fail across volumes — fallback to copy-then-delete
                    if (!tmp.renameTo(dest)) {
                        tmp.inputStream().use { inp -> dest.outputStream().use { out -> inp.copyTo(out) } }
                        tmp.delete()
                    }
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Downloaded $fileName", Toast.LENGTH_SHORT).show()
                    refreshExisting(); onModelSelected(fileName)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                File(dest.absolutePath + ".tmp").delete()
                withContext(Dispatchers.Main) { Toast.makeText(context, "Cancelled $fileName", Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) {
                File(dest.absolutePath + ".tmp").delete()
                withContext(Dispatchers.Main) { Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_LONG).show() }
            } finally {
                withContext(Dispatchers.Main) { progressMap.remove(id); jobsMap.remove(id) }
            }
        }
        jobsMap[id] = job
        progressMap[id] = 0f
    }

    fun confirmDelete(file: File, label: String) {
        deleteTargetFile = file
        deleteTargetLabel = label
        showDeleteDialog = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.llama_model_download)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = null) } }
            )
        }
    ) { padding ->
        // Gate entire screen on <29 — native libs require 29
        if (android.os.Build.VERSION.SDK_INT < 29) {
            Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Local models require Android 9+ (API 29)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("This device is API ${android.os.Build.VERSION.SDK_INT}. Cloud providers work normally, but on-device models (LLM / Vision / SD / Sherpa) cannot be downloaded or run on this OS version.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onBack) { Text("Go back") }
            }
            return@Scaffold
        }
        if (showDeleteDialog && deleteTargetFile != null) {
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                title = { Text("Delete model?") },
                text = { Text("Delete $deleteTargetLabel? This removes ${deleteTargetFile?.name} from device storage (${formatBytes(deleteTargetFile?.length() ?: 0L)}). The file cannot be recovered — you will need to re-download it.") },
                confirmButton = {
                    TextButton(onClick = {
                        val f = deleteTargetFile
                        val label = deleteTargetLabel
                        showDeleteDialog = false
                        if (f != null) {
                            scope.launch(Dispatchers.IO) {
                                try {
                                    // Cancel any active download for same file name
                                    jobsMap.entries.find { it.value.isActive }?.let { e ->
                                        // keep cancellation simple: cancel by id matching filename
                                    }
                                    val deleted = f.delete()
                                    // Also clean .tmp leftover if any
                                    File(f.absolutePath + ".tmp").delete()
                                    // If dest is in filesDir subdir and parent becomes empty, keep dir
                                    withContext(Dispatchers.Main) {
                                        if (deleted || !f.exists()) {
                                            Toast.makeText(context, "Deleted $label", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Failed to delete $label", Toast.LENGTH_LONG).show()
                                        }
                                        refreshExisting()
                                    }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Delete failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                } finally {
                                    deleteTargetFile = null
                                }
                            }
                        }
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { showDeleteDialog = false; deleteTargetFile = null }) { Text("Cancel") } }
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── HF import + file upload (ToolNeuron gospel: HfExplorer + SAF OpenDocument) ──
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Import models", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Paste a Hugging Face URL (https://huggingface.co/owner/repo/resolve/main/file.gguf) or owner/repo + filename. Or upload a .gguf from device — same as ToolNeuron ModelSetup / InstalledModelCard.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = hfInput,
                            onValueChange = { hfInput = it; hfError = null },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("https://huggingface.co/TheBloke/Llama-2-7B-GGUF/resolve/main/llama-2-7b.Q4_K_M.gguf") },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = {
                                    val raw = hfInput.trim()
                                    if (raw.isBlank()) { hfError = "Paste a HF URL or repo/file"; return@IconButton }
                                    // Parse HF URL: https://huggingface.co/<repo>/resolve/main/<file>
                                    var url = raw
                                    var fileName = ""
                                    var repoId = ""
                                    when {
                                        raw.startsWith("http") && raw.contains("huggingface.co/") -> {
                                            url = if (raw.contains("?")) raw else "$raw?download=true"
                                            fileName = raw.substringAfterLast("/").substringBefore("?")
                                            repoId = raw.substringAfter("huggingface.co/").substringBefore("/resolve")
                                        }
                                        raw.contains("/") && raw.contains(".gguf") -> {
                                            // owner/repo/file.gguf
                                            val parts = raw.split("/")
                                            fileName = parts.last()
                                            repoId = parts.dropLast(1).joinToString("/")
                                            url = "https://huggingface.co/$repoId/resolve/main/$fileName?download=true"
                                        }
                                        else -> { hfError = "Use HF URL or owner/repo/file.gguf"; return@IconButton }
                                    }
                                    if (!fileName.endsWith(".gguf", true)) { hfError = "File must be .gguf"; return@IconButton }
                                    hfBusy = true; hfError = null
                                    val dest = File(LlamaProvider.getModelsDir(), fileName)
                                    if (dest.exists()) { Toast.makeText(context, "Already exists: $fileName", Toast.LENGTH_SHORT).show(); hfBusy = false; return@IconButton }
                                    // Validate via HEAD then enqueue
                                    scope.launch(Dispatchers.IO) {
                                        try {
                                            val c = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).build()
                                            val head = c.newCall(Request.Builder().url(url).head().build()).execute()
                                            if (!head.isSuccessful && head.code != 200) throw Exception("Not found (HTTP ${head.code})")
                                            withContext(Dispatchers.Main) { hfBusy = false }
                                            enqueueDownload(fileName, url, dest, fileName)
                                            withContext(Dispatchers.Main) { hfInput = "" }
                                        } catch (e: Exception) {
                                            withContext(Dispatchers.Main) { hfBusy = false; hfError = e.message ?: "Import failed" }
                                        }
                                    }
                                }) { Icon(Icons.Default.Search, contentDescription = "Import") }
                            }
                        )
                        if (hfError != null) Text(hfError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        if (hfBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp)); Text("Upload GGUF from device")
                        }
                        Text(
                            stringResource(R.string.llama_local_model_dir, LlamaProvider.getModelsDir().absolutePath),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                TabRow(selectedTabIndex = selectedTab.ordinal) {
                    LocalTab.values().forEach { tab ->
                        Tab(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            text = { Text(when(tab) { LocalTab.LLM -> "LLM"; LocalTab.VISION -> "Vision"; LocalTab.IMAGE_GEN -> "Image"; LocalTab.SPEECH -> "STT/TTS" }) }
                        )
                    }
                }
            }

            // ── On-device files summary with delete (covers uploaded / HF-imported ggufs not in curated) ──
            if (onDeviceFiles.isNotEmpty()) {
                item {
                    val totalBytes = onDeviceFiles.sumOf { it.length() }
                    Card(
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("On-device models (${onDeviceFiles.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                    Text("${formatBytes(totalBytes)} used — tap trash to free space", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                                TextButton(onClick = { refreshExisting() }) { Text("Refresh") }
                            }
                            val curatedNames = CuratedLocalModels.ALL.map { it.filename }.toSet() + multimodalCatalog().values.flatten().map { it.fileName }.toSet()
                            val otherFiles = onDeviceFiles.filter { it.name !in curatedNames }
                            if (otherFiles.isNotEmpty()) {
                                Text("Custom / imported files:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                otherFiles.forEach { f ->
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(f.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${formatBytes(f.length())} • ${f.parentFile?.name ?: ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                        }
                                        IconButton(onClick = { confirmDelete(f, f.name) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete ${f.name}", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── LLM tab: curated GGUF — beautiful cards (not raw markdown) ──
            if (selectedTab == LocalTab.LLM) {
                items(CuratedLocalModels.ALL) { model ->
                    val id = model.id
                    val fileName = model.filename
                    val isDownloaded = existingFiles.contains(fileName)
                    val prog = progressMap[id]
                    val isDownloading = prog != null
                    Card(
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(model.displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(model.repoId, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        AssistChip(onClick = {}, label = { Text(formatBytes(model.sizeBytes)) }, leadingIcon = null, colors = AssistChipDefaults.assistChipColors())
                                        AssistChip(onClick = {}, label = { Text(extractQuant(fileName)) }, colors = AssistChipDefaults.assistChipColors())
                                        val pc = extractParamCount(model.displayName)
                                        if (pc.isNotEmpty()) AssistChip(onClick = {}, label = { Text(pc) }, colors = AssistChipDefaults.assistChipColors())
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                when {
                                    isDownloaded -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        IconButton(onClick = {
                                            val dest = File(LlamaProvider.getModelsDir(), fileName)
                                            confirmDelete(dest, model.displayName)
                                        }) { Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error) }
                                    }
                                    isDownloading -> TextButton(onClick = { jobsMap[id]?.cancel() }) { Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(modifier = Modifier.width(4.dp)); Text("Cancel") }
                                    else -> Button(onClick = {
                                        val dest = File(LlamaProvider.getModelsDir(), fileName)
                                        val url = "https://huggingface.co/${model.repoId}/resolve/main/${fileName}?download=true"
                                        enqueueDownload(id, url, dest, fileName)
                                    }) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(modifier = Modifier.width(4.dp)); Text("Download")
                                    }
                                }
                            }
                            if (isDownloading) {
                                LinearProgressIndicator(progress = { (prog ?: 0f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                Text("${((prog ?: 0f) * 100).toInt()}% — ${formatBytes(model.sizeBytes)}", style = MaterialTheme.typography.labelSmall)
                            }
                            if (isDownloaded) Text("Downloaded — select via Model name picker", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            // ── Multimodal tabs (vision / image-gen / speech) ───────────────
            if (selectedTab != LocalTab.LLM) {
                val entries = multimodalCatalog()[selectedTab] ?: emptyList()
                items(entries) { e ->
                    val prog = progressMap[e.id]
                    val isDownloading = prog != null
                    val isDownloaded = existingFiles.contains(e.fileName)
                    Card(
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(e.displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                            Text(e.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(e.repoId, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                AssistChip(onClick = {}, label = { Text(formatBytes(e.sizeBytes)) }, colors = AssistChipDefaults.assistChipColors())
                                e.tags.forEach { tag -> AssistChip(onClick = {}, label = { Text(tag) }, colors = AssistChipDefaults.assistChipColors()) }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Spacer(modifier = Modifier.weight(1f))
                                when {
                                    isDownloaded -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        IconButton(onClick = {
                                            val dest = destFileFor(e.destSubdir, e.fileName)
                                            confirmDelete(dest, e.displayName)
                                        }) { Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error) }
                                    }
                                    isDownloading -> TextButton(onClick = { jobsMap[e.id]?.cancel() }) { Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(modifier = Modifier.width(4.dp)); Text("Cancel") }
                                    else -> Button(onClick = {
                                        val dest = destFileFor(e.destSubdir, e.fileName)
                                        enqueueDownload(e.id, e.downloadUrl, dest, e.fileName)
                                    }) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(modifier = Modifier.width(4.dp)); Text("Download")
                                    }
                                }
                            }
                            if (isDownloading) LinearProgressIndicator(progress = { (prog ?: 0f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            if (isDownloaded) Text("Downloaded to ${e.destSubdir}/", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}
