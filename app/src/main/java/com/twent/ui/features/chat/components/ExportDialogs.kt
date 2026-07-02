package com.twent.ui.features.chat.components

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.twent.util.AppLogger
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.twent.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.twent.core.subpack.ApkEditor
import com.twent.core.subpack.ExeEditor
import com.twent.core.subpack.KeyStoreHelper
import com.twent.ui.common.rememberLocal
import com.twent.util.UriSerializer
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ExportPlatformDialog(
        onDismiss: () -> Unit,
        onSelectAndroid: () -> Unit,
        onSelectWindows: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        Card(
                modifier = Modifier.fillMaxWidth(0.9f).wrapContentHeight(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                        context.getString(R.string.select_export_platform),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    PlatformButton(
                            icon = Icons.Default.Android,
                            text = "Android",
                            onClick = {
                                onSelectAndroid()
                                onDismiss()
                            }
                    )

                    PlatformButton(
                            icon = Icons.Default.DesktopWindows,
                            text = "Windows",
                            onClick = {
                                onSelectWindows()
                                onDismiss()
                            }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text(context.getString(R.string.cancel)) }
            }
        }
    }
}

@Composable
private fun PlatformButton(
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        text: String,
        onClick: () -> Unit
) {
    Column(
            modifier = Modifier.width(100.dp).clickable(onClick = onClick).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
                modifier = Modifier.size(60.dp).align(Alignment.CenterHorizontally),
                shape = RoundedCornerShape(8.dp),
                colors =
                        CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                        imageVector = icon,
                        contentDescription = text,
                        modifier = Modifier.size(36.dp),
                        tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
        )
    }
}

@Composable
fun AndroidExportDialog(
        workDir: File,
        onDismiss: () -> Unit,
        onExport: (
                packageName: String,
                appName: String,
                iconUri: Uri?,
                versionName: String,
                versionCode: String
        ) -> Unit
) {
    var packageName by rememberLocal(key = "export_package_name_${workDir.absolutePath}", "com.example.webproject")
    var appName by rememberLocal(key = "export_app_name_${workDir.absolutePath}", "Web Project")
    var versionName by rememberLocal(key = "export_version_name_${workDir.absolutePath}", "1.0.0")
    var versionCode by rememberLocal(key = "export_version_code_${workDir.absolutePath}", "1")
    var iconUri by rememberLocal<Uri?>(key = "export_icon_uri_${workDir.absolutePath}", null, serializer = UriSerializer)

    var isPackageNameError by remember { mutableStateOf(false) }
    var isVersionNameError by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val imagePicker =
            rememberLauncherForActivityResult(contract = ActivityResultContracts.GetContent()) { uri ->
                iconUri = uri
            }

    Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
    ) {
        Card(
                modifier = Modifier.fillMaxWidth(0.95f).wrapContentHeight(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.Start) {
                Text(
                        context.getString(R.string.configure_android_app),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                        value = packageName,
                        onValueChange = { 
                            val filtered = it.filter { c -> c.isLowerCase() || c.isDigit() || c == '.' }
                            
                            val isValid = when {
                                filtered.isEmpty() -> true  // nullinput
                                filtered.startsWith(".") -> false  // notcanwithon
                                filtered.endsWith(".") -> false    // notcanwithend
                                filtered.contains("..") -> false   // notcan
                                else -> {
                                    filtered.split('.').all { segment ->
                                        segment.isNotEmpty() && segment[0].isLetter()
                                    }
                                }
                            }
                            
                            isPackageNameError = !isValid && filtered.isNotEmpty()
                            packageName = filtered
                        },
                        label = { Text(context.getString(R.string.package_name_label)) },
                        placeholder = { Text("com.example.webproject") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = isPackageNameError,
                        supportingText = { 
                            if (isPackageNameError) {
                                Text(context.getString(R.string.export_invalid_package_name_format))
                            }
                        }
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                        value = appName,
                        onValueChange = { appName = it },
                        label = { Text(context.getString(R.string.app_name_label)) },
                        placeholder = { Text("Web Project") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                        modifier = Modifier.fillMaxWidth().height(100.dp),
                        verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                            context.getString(R.string.app_icon),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(end = 8.dp)
                    )

                    Box(
                            modifier =
                                    Modifier.size(80.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.outline,
                                                    RoundedCornerShape(8.dp)
                                            )
                                            .clickable { imagePicker.launch("image/*") },
                            contentAlignment = Alignment.Center
                    ) {
                        if (iconUri != null) {
                            val bitmap =
                                    remember(iconUri) {
                                        try {
                                            val inputStream =
                                                    context.contentResolver.openInputStream(
                                                            iconUri!!
                                                    )
                                            val bitmap = BitmapFactory.decodeStream(inputStream)
                                            inputStream?.close()
                                            bitmap?.asImageBitmap()
                                        } catch (e: Exception) {
                                            null
                                        }
                                    }

                            if (bitmap != null) {
                                Image(
                                        bitmap = bitmap,
                                        contentDescription = context.getString(R.string.app_icon),
                                        contentScale = ContentScale.Fit,
                                        modifier =
                                                Modifier.size(70.dp).clip(RoundedCornerShape(4.dp))
                                )
                            } else {
                                Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = context.getString(R.string.load_folder_failed),
                                        tint = MaterialTheme.colorScheme.error
                                )
                            }
                        } else {
                            Icon(
                                    imageVector = Icons.Default.Image,
                                    contentDescription = context.getString(R.string.app_icon),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                            context.getString(R.string.click_select_icon),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                        value = versionName,
                        onValueChange = { 
                            val newValue = it.filter { c -> c.isDigit() || c == '.' || c == '-' }
                            val regex = "^\\d+(\\.\\d+){0,2}(-[a-zA-Z0-9]+)?$".toRegex()
                            isVersionNameError = !regex.matches(newValue) && newValue.isNotEmpty()
                            versionName = newValue
                        },
                        label = { Text(context.getString(R.string.version_name)) },
                        placeholder = { Text("1.0.0") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = isVersionNameError,
                        supportingText = {
                            if (isVersionNameError) {
                                Text(context.getString(R.string.export_invalid_version_format))
                            }
                        }
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                        value = versionCode,
                        onValueChange = { versionCode = it.filter { c -> c.isDigit() } },
                        label = { Text(context.getString(R.string.version_code)) },
                        placeholder = { Text("1") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                )

                Spacer(modifier = Modifier.height(20.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(context.getString(R.string.cancel)) }

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                            onClick = { onExport(packageName, appName, iconUri, versionName, versionCode) },
                            enabled = packageName.isNotEmpty() && !isPackageNameError && appName.isNotEmpty() && versionName.isNotEmpty() && !isVersionNameError && versionCode.isNotEmpty()
                    ) { Text(context.getString(R.string.export)) }
                }
            }
        }
    }
}

@Composable
fun WindowsExportDialog(
        workDir: File,
        onDismiss: () -> Unit,
        onExport: (appName: String, iconUri: Uri?) -> Unit
) {
    var appName by remember { mutableStateOf("Web Project") }
    var iconUri by remember { mutableStateOf<Uri?>(null) }

    val context = LocalContext.current
    val imagePicker =
            rememberLauncherForActivityResult(contract = ActivityResultContracts.GetContent()) { uri
                ->
                iconUri = uri
            }

    Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
    ) {
        Card(
                modifier = Modifier.fillMaxWidth(0.95f).wrapContentHeight(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.Start) {
                Text(
                        context.getString(R.string.configure_windows_app),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                        value = appName,
                        onValueChange = { appName = it },
                        label = { Text(context.getString(R.string.app_name)) },
                        placeholder = { Text("Web Project") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                        modifier = Modifier.fillMaxWidth().height(100.dp),
                        verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                            context.getString(R.string.app_icon),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(end = 8.dp)
                    )

                    Box(
                            modifier =
                                    Modifier.size(80.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.outline,
                                                    RoundedCornerShape(8.dp)
                                            )
                                            .clickable { imagePicker.launch("image/*") },
                            contentAlignment = Alignment.Center
                    ) {
                        if (iconUri != null) {
                            val bitmap =
                                    remember(iconUri) {
                                        try {
                                            val inputStream =
                                                    context.contentResolver.openInputStream(
                                                            iconUri!!
                                                    )
                                            val bitmap = BitmapFactory.decodeStream(inputStream)
                                            inputStream?.close()
                                            bitmap?.asImageBitmap()
                                        } catch (e: Exception) {
                                            null
                                        }
                                    }

                            if (bitmap != null) {
                                Image(
                                        bitmap = bitmap,
                                        contentDescription = context.getString(R.string.app_icon),
                                        contentScale = ContentScale.Fit,
                                        modifier =
                                                Modifier.size(70.dp).clip(RoundedCornerShape(4.dp))
                                )
                            } else {
                                Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = context.getString(R.string.load_folder_failed),
                                        tint = MaterialTheme.colorScheme.error
                                )
                            }
                        } else {
                            Icon(
                                    imageVector = Icons.Default.Image,
                                    contentDescription = context.getString(R.string.app_icon),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                            context.getString(R.string.click_select_icon),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(context.getString(R.string.cancel)) }

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                            onClick = { onExport(appName, iconUri) },
                            enabled = appName.isNotEmpty()
                    ) { Text(context.getString(R.string.export)) }
                }
            }
        }
    }
}

@Composable
fun ExportProgressDialog(progress: Float, status: String, onCancel: () -> Unit) {
    val context = LocalContext.current
    Dialog(
            onDismissRequest = { /* notexternaloff */},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Card(
                modifier = Modifier.fillMaxWidth(0.9f).wrapContentHeight(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                    modifier = Modifier.padding(20.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                        context.getString(R.string.export_in_progress_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(16.dp))

                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                        status,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(16.dp))

                TextButton(onClick = onCancel) { Text(context.getString(R.string.cancel)) }
            }
        }
    }
}

@Composable
fun ExportCompleteDialog(
        success: Boolean,
        filePath: String?,
        errorMessage: String?,
        onDismiss: () -> Unit,
        onOpenFile: (String) -> Unit
) {
    val context = LocalContext.current
    Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        Card(
                modifier = Modifier.fillMaxWidth(0.9f).wrapContentHeight(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                        if (success) context.getString(R.string.export_success) else context.getString(R.string.export_failed),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (success) Color.Green else Color.Red
                )

                Spacer(modifier = Modifier.height(16.dp))

                if (success && filePath != null) {
                    Text(context.getString(R.string.file_saved_to), style = MaterialTheme.typography.bodyMedium)

                    Text(
                            filePath,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 4.dp)
                    )
                } else if (errorMessage != null) {
                    Box(
                            modifier =
                                    Modifier.fillMaxWidth()
                                            .heightIn(min = 80.dp, max = 200.dp)
                                            .border(
                                                    1.dp,
                                                    Color.Red.copy(alpha = 0.5f),
                                                    RoundedCornerShape(8.dp)
                                            )
                                            .padding(8.dp)
                    ) {
                        Text(
                                errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Red,
                                textAlign = TextAlign.Start,
                                modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(onClick = onDismiss) { Text(context.getString(R.string.close)) }

                    if (success && filePath != null) {
                        Spacer(modifier = Modifier.width(8.dp))

                        Button(onClick = { onOpenFile(filePath) }) { Text(context.getString(R.string.open_file)) }
                    }
                }
            }
        }
    }
}

/**
 * processAndroidappexport
 * @param context appcontext
 * @param appName appname
 * @param onComplete donecallback
 */
suspend fun exportAndroidApp(
        context: Context,
        packageName: String,
        appName: String,
        versionName: String,
        versionCode: String,
        iconUri: Uri?,
        webContentDir: File,
        onProgress: (Float, String) -> Unit,
        onComplete: (success: Boolean, filePath: String?, errorMessage: String?) -> Unit
) {
    try {
        withContext(Dispatchers.IO) {
            onProgress(0.1f, context.getString(R.string.export_prepare_base_apk))

            val apkEditor = ApkEditor.fromAsset(context, "subpack/android.apk")

            onProgress(0.3f, context.getString(R.string.export_modify_app_info))
            apkEditor.changePackageName(packageName)
            apkEditor.changeAppName(appName)
            apkEditor.changeVersionName(versionName)
            apkEditor.changeVersionCode(versionCode)

            if (iconUri != null) {
                onProgress(0.4f, context.getString(R.string.export_change_app_icon))
                context.contentResolver.openInputStream(iconUri)?.use { inputStream ->
                    apkEditor.changeIcon(inputStream)
                }
            }

            onProgress(0.7f, context.getString(R.string.export_prepare_signing))
            val keyStoreFile = KeyStoreHelper.getOrCreateKeystore(context)
            AppLogger.d(
                    "ExportDialogs",
                    "signatureusingkey: ${keyStoreFile.absolutePath}, largesmall: ${keyStoreFile.length()}"
            )

            onProgress(0.8f, context.getString(R.string.export_signing_apk))
            val outputDir =
                    File(
                            android.os.Environment.getExternalStoragePublicDirectory(
                                    android.os.Environment.DIRECTORY_DOWNLOADS
                            ),
                            "Operit/exports"
                    )
            if (!outputDir.exists()) {
                outputDir.mkdirs()
            }

            val outputName = "WebApp_${Date().time}.apk"
            val outputFile = File(outputDir, outputName)

            AppLogger.d("ExportDialogs", "i.e.willsignatureAPK，usingkey: ${keyStoreFile.absolutePath}, : androidkey")
            apkEditor
                    .withSignature(
                            keyStoreFile,
                            "android", // password
                            "androidkey", // 
                            "android" // keypassword
                    )
                    .setOutput(outputFile)

            try {
                onProgress(0.5f, context.getString(R.string.export_pack_web_content))
                onProgress(0.9f, context.getString(R.string.export_finish_packaging))
                val signedApk = apkEditor.repackAndSignWithWebContent(webContentDir)

                // 9. cleanup
                apkEditor.cleanup()

                onProgress(1.0f, context.getString(R.string.export_completed))
                onComplete(true, signedApk.absolutePath, null)
            } catch (e: Exception) {
                AppLogger.e("ExportDialogs", "signatureAPKfailed", e)
                onComplete(false, null, context.getString(R.string.export_sign_apk_failed, e.message ?: ""))
                apkEditor.cleanup() // correctfailedwhenalsocleanup
            }
        }
    } catch (e: Exception) {
        AppLogger.e("ExportDialogs", "exportfailed", e)
        onComplete(false, null, context.getString(R.string.export_failed_with_reason, e.message ?: ""))
    }
}

/** processWindowsappexport */
suspend fun exportWindowsApp(
        context: Context,
        appName: String,
        iconUri: Uri?,
        webContentDir: File,
        onProgress: (Float, String) -> Unit,
        onComplete: (success: Boolean, filePath: String?, errorMessage: String?) -> Unit
) {
    try {
        withContext(Dispatchers.IO) {
            onProgress(0.1f, context.getString(R.string.export_prepare_windows_template))

            val outputDir =
                    File(
                            android.os.Environment.getExternalStoragePublicDirectory(
                                    android.os.Environment.DIRECTORY_DOWNLOADS
                            ),
                            "Operit/exports"
                    )
            if (!outputDir.exists()) {
                outputDir.mkdirs()
            }

            val tempDir = File(context.cacheDir, "windows_export_temp")
            if (tempDir.exists()) {
                tempDir.deleteRecursively()
            }
            tempDir.mkdirs()

            try {
                onProgress(0.2f, context.getString(R.string.export_copy_template))
                val templateZip = File(tempDir, "windows.zip")
                context.assets.open("subpack/windows.zip").use { input ->
                    FileOutputStream(templateZip).use { output -> input.copyTo(output) }
                }

                // 2. decompresswindows.zip
                onProgress(0.3f, context.getString(R.string.export_extract_template))
                val extractedDir = File(tempDir, "extracted")
                extractedDir.mkdirs()

                // decompressZIPfile
                java.util.zip.ZipFile(templateZip).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val entryFile = File(extractedDir, entry.name)

                        if (entry.isDirectory) {
                            entryFile.mkdirs()
                        } else {
                            entryFile.parentFile?.mkdirs()
                            zip.getInputStream(entry).use { input ->
                                FileOutputStream(entryFile).use { output -> input.copyTo(output) }
                            }
                        }
                    }
                }

                if (iconUri != null) {
                    onProgress(0.4f, context.getString(R.string.export_change_app_icon))
                    val mainExe = File(extractedDir, "assistance_subpack.exe")
                    if (mainExe.exists()) {
                        try {
                            val exeEditor = ExeEditor.fromFile(context, mainExe)
                            context.contentResolver.openInputStream(iconUri)?.use { input ->
                                exeEditor.changeIcon(input).setOutput(mainExe).process()
                            }
                            AppLogger.d("ExportDialogs", "alreadymoreWindowsappgraph")
                        } catch (e: Exception) {
                            AppLogger.e("ExportDialogs", "moreWindowsappgraphfailed", e)
                        }
                    } else {
                        AppLogger.e("ExportDialogs", "nottoassistance_subpack.exefile")
                    }
                }

                onProgress(0.5f, context.getString(R.string.export_copy_web_content))
                val webContentTarget = File(extractedDir, "data/flutter_assets/assets/web_content")
                if (!webContentTarget.exists()) {
                    webContentTarget.mkdirs()
                }

                AppLogger.d(
                        "ExportDialogs",
                        "copyfiletoWindowsapp: ${webContentDir.absolutePath} -> ${webContentTarget.absolutePath}"
                )
                copyDirectory(webContentDir, webContentTarget)

                val timestamp =
                        java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault())
                                .format(java.util.Date())
                val safeName = appName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val outputZip = File(outputDir, "${safeName}_${timestamp}.zip")

                onProgress(0.8f, context.getString(R.string.export_pack_app))

                if (outputZip.exists()) {
                    outputZip.delete()
                }

                // createZIPfile
                val buffer = ByteArray(1024)
                java.util.zip.ZipOutputStream(FileOutputStream(outputZip)).use { zipOut ->
                    addDirToZip(extractedDir, extractedDir, zipOut, buffer)
                }

                onProgress(1.0f, context.getString(R.string.export_completed))
                onComplete(true, outputZip.absolutePath, null)
            } catch (e: Exception) {
                AppLogger.e("ExportDialogs", "Windowsappexportthroughfailed", e)
                onComplete(false, null, context.getString(R.string.export_process_failed, e.message ?: ""))
            } finally {
                // 7. cleanuptemporaryfile
                try {
                    onProgress(0.9f, context.getString(R.string.export_cleanup_temp_files))
                    tempDir.deleteRecursively()
                } catch (e: Exception) {
                    AppLogger.e("ExportDialogs", "cleanuptemporaryfilefailed", e)
                }
            }
        }
    } catch (e: Exception) {
        AppLogger.e("ExportDialogs", "Windowsappexportfailed", e)
        onComplete(false, null, context.getString(R.string.export_failed_with_reason, e.message ?: ""))
    }
}

private fun addDirToZip(
        rootDir: File,
        currentDir: File,
        zipOut: java.util.zip.ZipOutputStream,
        buffer: ByteArray
) {
    currentDir.listFiles()?.forEach { file ->
        val relativePath =
                file.absolutePath.substring(rootDir.absolutePath.length + 1).replace("\\", "/")

        if (file.isDirectory) {
            if (file.listFiles()?.isNotEmpty() == true) {
                addDirToZip(rootDir, file, zipOut, buffer)
            } else {
                val entry = java.util.zip.ZipEntry("$relativePath/")
                zipOut.putNextEntry(entry)
                zipOut.closeEntry()
            }
        } else {
            try {
                val entry = java.util.zip.ZipEntry(relativePath)
                zipOut.putNextEntry(entry)

                FileInputStream(file).use { input ->
                    var len: Int
                    while (input.read(buffer).also { len = it } > 0) {
                        zipOut.write(buffer, 0, len)
                    }
                }

                zipOut.closeEntry()
                AppLogger.d("ExportDialogs", "alreadyaddfiletoZIP: $relativePath")
            } catch (e: Exception) {
                AppLogger.e("ExportDialogs", "addfiletoZIPfailed: $relativePath", e)
            }
        }
    }
}

private fun createOrGetKeystore(context: Context): File {
    return KeyStoreHelper.getOrCreateKeystore(context)
}

private fun validateKeystore(file: File, type: String, password: String): Boolean {
    return KeyStoreHelper.validateKeystore(file, type, password)
}

private fun copyDirectory(sourceDir: File, destDir: File) {
    if (!destDir.exists()) {
        destDir.mkdirs()
    }

    sourceDir.listFiles()?.forEach { file ->
        val destFile = File(destDir, file.name)
        if (file.isDirectory) {
            copyDirectory(file, destFile)
        } else {
            try {
                if (destFile.exists()) {
                    destFile.delete()
                }

                destFile.parentFile?.mkdirs()

                // copyfilecontent
                file.inputStream().use { input ->
                    FileOutputStream(destFile).use { output -> input.copyTo(output) }
                }

                AppLogger.d("ExportDialogs", "successcopyfile: ${file.absolutePath} -> ${destFile.absolutePath}")
            } catch (e: Exception) {
                AppLogger.e(
                        "ExportDialogs",
                        "copyfilefailed: ${file.absolutePath} -> ${destFile.absolutePath}",
                        e
                )
            }
        }
    }
}
