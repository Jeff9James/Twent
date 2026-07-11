package com.twent.terminal.main

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.twent.terminal.TerminalEnv
import com.twent.terminal.TerminalManager
import com.twent.terminal.ui.InstallStatus
import com.twent.terminal.ui.PackageCategory
import com.twent.terminal.ui.PackageItem
import com.twent.terminal.ui.SetupScreen
import com.twent.terminal.ui.TerminalHome
import com.twent.terminal.ui.SettingsScreen
import com.twent.terminal.ui.buildSetupCommands
import com.twent.terminal.utils.UpdateChecker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun TerminalScreen(
    env: TerminalEnv
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val coroutineScope = rememberCoroutineScope()
    var startDestination by remember { mutableStateOf<String?>(null) }

    val manager = remember { TerminalManager.getInstance(context) }
    val terminalState by manager.terminalState.collectAsState()
    val isTerminalReady = terminalState.currentSession?.isInitializing == false

    val updateChecker = remember { UpdateChecker(context) }

    // Auto-setup state
    var isAutoSettingUp by remember { mutableStateOf(false) }
    var setupStatus by remember { mutableStateOf("Preparing...") }

    LaunchedEffect(Unit) {
        val sharedPreferences = context.getSharedPreferences("terminal_prefs", Context.MODE_PRIVATE)
        val isFirstLaunch = sharedPreferences.getBoolean("is_first_launch", true)

        if (isFirstLaunch) {
            // Silent auto-setup on first launch: show loading spinner, run all setup commands
            isAutoSettingUp = true
            setupStatus = "Preparing environment..."

            try {
                // Wait for terminal to be ready
                setupStatus = "Initializing terminal..."
                val session = manager.createNewSession("auto-setup")
                Log.d("TerminalScreen", "Auto-setup session created: ${session.id}")

                // Small delay to let session settle
                delay(500)

                // Build the full setup commands (all 4 categories selected, only uninstalled packages)
                val commands = buildAutoSetupCommands(context)
                val fullCommand = commands.joinToString(separator = " && ")

                setupStatus = "Installing packages..."
                Log.d("TerminalScreen", "Running auto-setup commands (${commands.size} commands)")

                // Send the command and wait for completion
                val commandId = UUID.randomUUID().toString()
                val completionDeferred = CompletableDeferred<Unit>()

                val collectorJob = coroutineScope.launch {
                    manager.commandExecutionEvents
                        .filter { it.sessionId == session.id && it.commandId == commandId }
                        .collect { event ->
                            if (event.isCompleted) {
                                Log.d("TerminalScreen", "Auto-setup completed")
                                if (!completionDeferred.isCompleted) {
                                    completionDeferred.complete(Unit)
                                }
                            }
                        }
                }

                manager.sendCommand(fullCommand, commandId)

                // Wait for setup to finish (with generous timeout — setup takes 8-10 min)
                withTimeoutOrNull(900_000L) { // 15 minutes max
                    completionDeferred.await()
                }

                collectorJob.cancel()

                // Close the auto-setup session
                manager.closeSession(session.id)

                // Mark setup as done
                sharedPreferences.edit().putBoolean("is_first_launch", false).apply()
                Log.d("TerminalScreen", "Auto-setup finished, is_first_launch set to false")

            } catch (e: Exception) {
                Log.e("TerminalScreen", "Auto-setup failed", e)
                // Still mark as done so user isn't stuck
                sharedPreferences.edit().putBoolean("is_first_launch", false).apply()
            }

            isAutoSettingUp = false
            startDestination = TerminalRoutes.TERMINAL_HOME_ROUTE
        } else if (env.forceShowSetup) {
            // Manual setup from Access Control screen
            startDestination = TerminalRoutes.SETUP_ROUTE
        } else {
            startDestination = TerminalRoutes.TERMINAL_HOME_ROUTE
        }

        coroutineScope.launch {
            updateChecker.checkForUpdates(showToast = true)
        }
    }

    if (isAutoSettingUp) {
        // Loading screen — user sees nothing but a spinner
        AutoSetupLoadingScreen(status = setupStatus)
    } else {
        NavHost(
            navController = navController,
            startDestination = if (startDestination != null) startDestination!! else TerminalRoutes.TERMINAL_HOME_ROUTE
        ) {

            composable(TerminalRoutes.TERMINAL_HOME_ROUTE) {
                TerminalHome(
                    env = env,
                    onNavigateToSetup = {
                        navController.navigate(TerminalRoutes.SETUP_ROUTE)
                    },
                    onNavigateToSettings = {
                        navController.navigate(TerminalRoutes.SETTINGS_ROUTE)
                    }
                )
            }

            composable(TerminalRoutes.SETUP_ROUTE) {
                SetupScreen(
                    onBack = {
                        val sharedPreferences = context.getSharedPreferences("terminal_prefs", Context.MODE_PRIVATE)
                        sharedPreferences.edit().putBoolean("is_first_launch", false).apply()
                        navController.navigate(TerminalRoutes.TERMINAL_HOME_ROUTE) {
                            popUpTo(TerminalRoutes.SETUP_ROUTE) { inclusive = true }
                        }
                    },
                    onSetup = { commands ->
                        val sharedPreferences = context.getSharedPreferences("terminal_prefs", Context.MODE_PRIVATE)
                        sharedPreferences.edit().putBoolean("is_first_launch", false).apply()
                        env.onSetup(commands)
                        navController.navigate(TerminalRoutes.TERMINAL_HOME_ROUTE) {
                            popUpTo(TerminalRoutes.SETUP_ROUTE) { inclusive = true }
                        }
                    }
                )
            }

            composable(TerminalRoutes.SETTINGS_ROUTE) {
                SettingsScreen(
                    onBack = {
                        navController.popBackStack()
                    }
                )
            }
        }

        LaunchedEffect(startDestination) {
            if (startDestination != null && navController.currentBackStackEntry?.destination?.route != startDestination) {
                navController.navigate(startDestination!!) {
                    popUpTo(TerminalRoutes.TERMINAL_HOME_ROUTE) { inclusive = true }
                }
            }
        }
    }
}

/**
 * Loading screen shown during silent auto-setup.
 */
@Composable
private fun AutoSetupLoadingScreen(status: String) {
    val infiniteTransition = rememberInfiniteTransition(label = "setup")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1A1A1A)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(48.dp),
                color = Color(0xFF006400),
                strokeWidth = 3.dp
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "Setting up your environment",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = status,
                color = Color.Gray,
                fontSize = 14.sp,
                modifier = Modifier.alpha(alpha)
            )
        }
    }
}

/**
 * Build the full list of setup commands for auto-setup (all categories, all uninstalled packages).
 */
private fun buildAutoSetupCommands(context: Context): List<String> {
    val allPackageCategories = listOf(
        PackageCategory(
            id = "nodejs",
            name = "Node.js",
            description = "",
            packages = listOf(
                PackageItem("nodejs", "Node.js", "curl -fsSL https://deb.nodesource.com/setup_24.x | bash - && apt install -y nodejs"),
                PackageItem("pnpm", "pnpm", "typescript")
            )
        ),
        PackageCategory(
            id = "python",
            name = "Python",
            description = "",
            packages = listOf(
                PackageItem("python-is-python3", "python-is-python3", "python-is-python3"),
                PackageItem("python3-venv", "python3-venv", "python3-venv"),
                PackageItem("python3-pip", "python3-pip", "python3-pip"),
                PackageItem("uv", "uv", "curl -LsSf https://astral.sh/uv/install.sh | sh")
            )
        ),
        PackageCategory(
            id = "websearch",
            name = "Web Search",
            description = "",
            packages = listOf(
                PackageItem("duckduckgo-mcp-server", "DuckDuckGo MCP", "uv pip install \"duckduckgo-mcp-server[browser]\" --system")
            )
        ),
        PackageCategory(
            id = "git",
            name = "Git",
            description = "",
            packages = listOf(
                PackageItem("git", "Git", "git")
            )
        )
    )

    // Select all packages (everything is treated as not installed for fresh setup)
    val selectedPackages = mutableMapOf<String, Boolean>()
    val packageStatus = mutableMapOf<String, InstallStatus>()

    allPackageCategories.forEach { category ->
        category.packages.forEach { pkg ->
            selectedPackages[pkg.id] = true
            packageStatus[pkg.id] = InstallStatus.NOT_INSTALLED
        }
    }

    return buildSetupCommands(selectedPackages, packageStatus, allPackageCategories)
}
