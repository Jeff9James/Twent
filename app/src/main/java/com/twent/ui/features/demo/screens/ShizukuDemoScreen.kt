package com.twent.ui.features.demo.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.twent.R
import com.twent.auth.AuthCard
import com.twent.auth.AuthViewModel
import com.twent.ui.main.screens.Screen
import com.twent.ui.main.screens.ScreenNavigationHandler
import com.twent.ui.features.demo.components.PermissionLevelCard
import com.twent.ui.features.demo.viewmodel.ShizukuDemoViewModel
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.core.tools.system.ShizukuAuthorizer
import com.twent.core.tools.system.shell.ShellExecutorFactory
import com.twent.data.preferences.androidPermissionPreferences
import com.twent.ui.twent.components.*
import com.twent.ui.twent.components.TwentSpacing
import com.twent.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Permissions Page
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShizukuDemoScreen(
    viewModel: ShizukuDemoViewModel =
        viewModel(
            factory =
                ShizukuDemoViewModel.Factory(
                    LocalContext.current.applicationContext as
                        android.app.Application
                )
        ),
    navigateTo: ScreenNavigationHandler? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val uiState by viewModel.uiState.collectAsState()

    val isLoading by remember { derivedStateOf { uiState.isLoading.value } }
    val isRefreshing by remember { derivedStateOf { uiState.isRefreshing.value } }
    val hasStoragePermission by remember { derivedStateOf { uiState.hasStoragePermission.value } }
    val hasOverlayPermission by remember { derivedStateOf { uiState.hasOverlayPermission.value } }
    val hasBatteryOptimizationExemption by remember { derivedStateOf { uiState.hasBatteryOptimizationExemption.value } }
    val hasAccessibilityServiceEnabled by remember { derivedStateOf { uiState.hasAccessibilityServiceEnabled.value } }
    val hasDigitalAssistantPermission by remember { derivedStateOf { uiState.hasDigitalAssistantPermission.value } }
    val hasNotificationAccess by remember { derivedStateOf { uiState.hasNotificationAccess.value } }

    var hasMicrophonePermission by remember { mutableStateOf(false) }
    val microphonePermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            hasMicrophonePermission = isGranted
            if (!isGranted) {
                android.widget.Toast.makeText(
                    context,
                    context.getString(R.string.microphone_permission_denied_toast),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    LaunchedEffect(Unit) {
        hasMicrophonePermission = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    var hasContactsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val contactsPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            hasContactsPermission = isGranted
            if (!isGranted) {
                android.widget.Toast.makeText(
                    context,
                    "Contacts permission denied",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }

    LaunchedEffect(Unit) {
        viewModel.setLoading(true)
        viewModel.initializeAsync(context)
    }

    // Shizuku elevated-automation state (local: status chip only, no setup guide).
    var shizukuActive by remember { mutableStateOf(false) }
    var shizukuElevated by remember { mutableStateOf(false) }
    fun refreshShizuku() {
        shizukuActive = ShizukuAuthorizer.isShizukuServiceRunning() &&
                ShizukuAuthorizer.hasShizukuPermission()
        shizukuElevated = runCatching {
            androidPermissionPreferences.getPreferredPermissionLevelSync() ==
                    AndroidPermissionLevel.SHIZUKU
        }.getOrDefault(false)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch(Dispatchers.IO) { viewModel.refreshStatus(context) }
        scope.launch(Dispatchers.IO) { refreshShizuku() }
    }

    TwentScreenPadding {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Permissions",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        letterSpacing = (-0.5).sp
                    )
                    Text(
                        text = "Manage app permissions and access",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                }

                IconButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            viewModel.refreshStatus(context)
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(TwentSpacing.xxl))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TwentSpacing.md)
                    ) {
                        CircularProgressIndicator(
                            color = OrangePrimary,
                            strokeWidth = 3.dp
                        )
                        Text(
                            text = "Checking permissions...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                    }
                }
            }

            if (!isLoading) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(TwentSpacing.md)
                ) {
                    PermissionCard(
                        name = "Accessibility",
                        description = "UI automation",
                        icon = Icons.Outlined.AccessibilityNew,
                        isGranted = hasAccessibilityServiceEnabled,
                        onClick = {
                            try {
                                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                Toast.makeText(context, context.getString(R.string.cannot_open_accessibility_settings), Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    PermissionCard(
                        name = "Shizuku",
                        description = if (shizukuActive && shizukuElevated) "Faster automation · On"
                            else "Faster automation · Off",
                        icon = Icons.Outlined.Bolt,
                        isGranted = shizukuActive && shizukuElevated,
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                if (!ShizukuAuthorizer.isShizukuServiceRunning() ||
                                        !ShizukuAuthorizer.hasShizukuPermission()) {
                                    // System permission dialog only; no in-app setup guide.
                                    ShizukuAuthorizer.requestShizukuPermission {
                                        scope.launch(Dispatchers.IO) { refreshShizuku() }
                                    }
                                } else {
                                    val prefs = androidPermissionPreferences
                                    val current = prefs.getPreferredPermissionLevelSync()
                                    if (current == AndroidPermissionLevel.SHIZUKU) {
                                        prefs.savePreferredPermissionLevel(AndroidPermissionLevel.ACCESSIBILITY)
                                    } else {
                                        prefs.savePreferredPermissionLevel(AndroidPermissionLevel.SHIZUKU)
                                    }
                                    ShellExecutorFactory.clearCache()
                                }
                                refreshShizuku()
                            }
                        }
                    )

                    PermissionCard(
                        name = "Overlay",
                        description = "Floating windows",
                        icon = Icons.Outlined.Layers,
                        isGranted = hasOverlayPermission,
                        onClick = {
                            try {
                                val intent =
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:" + context.packageName)
                                    )
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                Toast.makeText(context, context.getString(R.string.cannot_open_overlay_settings), Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    PermissionCard(
                        name = "Microphone",
                        description = "Voice input",
                        icon = Icons.Outlined.Mic,
                        isGranted = hasMicrophonePermission,
                        onClick = {
                            if (!hasMicrophonePermission) {
                                microphonePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    )

                    PermissionCard(
                        name = "Battery",
                        description = "Background",
                        icon = Icons.Outlined.BatteryChargingFull,
                        isGranted = hasBatteryOptimizationExemption,
                        onClick = {
                            try {
                                val intent =
                                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:" + context.packageName)
                                    }
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                Toast.makeText(context, context.getString(R.string.cannot_open_battery_settings), Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    PermissionCard(
                        name = "Digital Assistant",
                        description = "Set Twent as default assistant",
                        icon = Icons.Outlined.Assistant,
                        isGranted = hasDigitalAssistantPermission,
                        onClick = {
                            try {
                                val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                Toast.makeText(context, "Cannot open assistant settings", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    PermissionCard(
                        name = "Notification Access",
                        description = "Read notifications for watches and reminders",
                        icon = Icons.Outlined.Notifications,
                        isGranted = hasNotificationAccess,
                        onClick = {
                            try {
                                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                try {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                } catch (_: Exception) {
                                    Toast.makeText(context, "Cannot open notification settings", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(TwentSpacing.xl))

            val authViewModel: AuthViewModel = viewModel()
            val authUiState by authViewModel.uiState.collectAsState()
            if (!authUiState.isLoggedIn) {
                PermissionSection(
                    title = "Account",
                    subtitle = "Sign in to sync chats and cloud models"
                ) {
                    AuthCard(
                        uiState = authUiState,
                        onSignIn = authViewModel::signIn,
                        onSignUp = authViewModel::signUp,
                        onResetPassword = authViewModel::resetPassword,
                        onClearError = authViewModel::clearError,
                        onClearEmailSent = authViewModel::clearEmailSent,
                        onGoogleSignIn = authViewModel::signInWithGoogle
                    )
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = CyanPrimary
                        )
                        Column {
                            Text(
                                text = "Signed in",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = authUiState.userEmail ?: "—",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionSection(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TwentSpacing.md),
            modifier = Modifier.padding(bottom = TwentSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(24.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(OrangePrimary)
            )

            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                )
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(TwentSpacing.md),
            content = content
        )
    }
}

@Composable
private fun PermissionCard(
    name: String,
    description: String,
    icon: ImageVector,
    isGranted: Boolean,
    onClick: () -> Unit
) {
    var isPressed by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = if (isGranted) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.1f)
        },
        shadowElevation = if (isGranted) 0.dp else 2.dp,
        onClick = {
            isPressed = true
            onClick()
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TwentSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isGranted) {
                            SuccessGreen.copy(alpha = 0.12f)
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isGranted) Icons.Filled.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (isGranted) SuccessGreen else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }

            Surface(
                modifier = Modifier.clip(RoundedCornerShape(8.dp)),
                shape = RoundedCornerShape(8.dp),
                color = if (isGranted) {
                    SuccessGreen.copy(alpha = 0.15f)
                } else {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.15f)
                }
            ) {
                Text(
                    text = if (isGranted) "GRANTED" else "REQUIRED",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isGranted) SuccessGreen else MaterialTheme.colorScheme.error,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}
