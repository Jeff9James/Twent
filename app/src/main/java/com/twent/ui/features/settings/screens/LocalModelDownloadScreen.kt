package com.twent.ui.features.settings.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.twent.R
import com.twent.api.chat.local.CuratedLocalModels
import com.twent.api.chat.local.CuratedModel
import com.twent.api.chat.llmprovider.LlamaProvider
import com.twent.data.model.ModelConfigData
import com.twent.data.preferences.ModelConfigManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalModelDownloadScreen(
    onBack: () -> Unit,
    onModelSelected: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var existingFiles by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun refreshExisting() {
        val dir = LlamaProvider.getModelsDir()
        val files = dir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        existingFiles = files
    }

    LaunchedEffect(Unit) { refreshExisting() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.llama_model_download)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = null)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = stringResource(R.string.llama_local_model_download_tip),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.llama_local_model_dir,
                                LlamaProvider.getModelsDir().absolutePath
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            items(CuratedLocalModels.ALL) { model ->
                val fileName = model.filename
                val isDownloaded = existingFiles.contains(fileName)
                val isDownloading = downloadingId == model.id
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(model.displayName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(model.repoId, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${String.format("%.1f GB", model.sizeBytes / 1_073_741_824.0)} • Q4_K_M", style = MaterialTheme.typography.labelSmall)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            if (isDownloaded) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                            } else {
                                Button(
                                    onClick = {
                                        if (downloadingId != null) return@Button
                                        downloadingId = model.id
                                        progress = 0f
                                        scope.launch(Dispatchers.IO) {
                                            try {
                                                val dir = LlamaProvider.getModelsDir()
                                                if (!dir.exists()) dir.mkdirs()
                                                val dest = File(dir, fileName)
                                                val url = "https://huggingface.co/${model.repoId}/resolve/main/${fileName}?download=true"
                                                val client = OkHttpClient.Builder()
                                                    .connectTimeout(30, TimeUnit.SECONDS)
                                                    .readTimeout(120, TimeUnit.SECONDS)
                                                    .retryOnConnectionFailure(true)
                                                    .build()
                                                val req = Request.Builder().url(url).header("User-Agent", "Twent/1.0").build()
                                                client.newCall(req).execute().use { resp ->
                                                    if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
                                                    val body = resp.body ?: throw Exception("Empty body")
                                                    val total = body.contentLength()
                                                    body.byteStream().use { input ->
                                                        dest.outputStream().use { out ->
                                                            val buf = ByteArray(8192)
                                                            var read: Int
                                                            var downloaded = 0L
                                                            while (input.read(buf).also { read = it } != -1) {
                                                                out.write(buf, 0, read)
                                                                downloaded += read
                                                                if (total > 0) {
                                                                    val p = downloaded.toFloat() / total
                                                                    withContext(Dispatchers.Main) { progress = p }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(context, "Downloaded $fileName", Toast.LENGTH_SHORT).show()
                                                    refreshExisting()
                                                    onModelSelected(fileName)
                                                }
                                            } catch (e: Exception) {
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_LONG).show()
                                                }
                                            } finally {
                                                withContext(Dispatchers.Main) {
                                                    downloadingId = null
                                                    progress = 0f
                                                }
                                            }
                                        }
                                    },
                                    enabled = downloadingId == null
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Download")
                                }
                            }
                        }
                        if (isDownloading) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(progress = { if (progress > 0) progress else 0f }, modifier = Modifier.fillMaxWidth())
                        }
                        if (isDownloaded) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Downloaded — select via Model name picker", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}
