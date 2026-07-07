package com.twent.ui.main

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.rememberNavController
import com.twent.core.tools.AIToolHandler
import com.twent.data.mcp.MCPRepository
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.DisplayPreferencesManager
import com.twent.data.preferences.UserPreferencesManager
import com.twent.ui.common.NavItem
import com.twent.ui.main.layout.PhoneLayout
import com.twent.ui.main.layout.TabletLayout
import com.twent.ui.main.screens.OperitRouter
import com.twent.ui.main.screens.Screen
import com.twent.util.NetworkUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import com.twent.R
import com.twent.ui.features.update.screens.UpdateScreen
import com.twent.ui.main.components.NavigationDrawerHeader
import com.twent.ui.main.components.ModernNavigationDrawerItem
import com.twent.ui.main.components.NavigationSectionHeader
import com.twent.ui.main.components.NavigationDivider
import com.twent.ui.main.components.NavigationDrawerFooter
import com.twent.auth.AuthScreen
import com.twent.auth.AuthViewModel
import androidx.lifecycle.viewmodel.compose.viewModel

val LocalTopBarActions = compositionLocalOf<(@Composable (RowScope.() -> Unit)) -> Unit> { {} }

data class NavGroup(@StringRes val titleResId: Int, val items: List<NavItem>)

@Composable
fun OperitApp(
    initialNavItem: NavItem = NavItem.AiChat,
    toolHandler: AIToolHandler? = null,
    pendingNavigationDestination: String? = null,
    pendingOAuthCallback: android.net.Uri? = null
) {
    // ── Auth gate ──────────────────────────────────────────────────
    val authViewModel: AuthViewModel = viewModel()
    val authUiState by authViewModel.uiState.collectAsState()

    // Handle OAuth callback when it arrives
    LaunchedEffect(pendingOAuthCallback) {
        pendingOAuthCallback?.let { uri ->
            authViewModel.handleOAuthCallback(uri)
        }
    }

    if (!authUiState.isLoggedIn) {
        AuthScreen(
            uiState = authUiState,
            onSignIn = authViewModel::signIn,
            onSignUp = authViewModel::signUp,
            onResetPassword = authViewModel::resetPassword,
            onClearError = authViewModel::clearError,
            onClearEmailSent = authViewModel::clearEmailSent,
            onGoogleSignIn = authViewModel::signInWithGoogle
        )
        return
    }
    // ── User is authenticated — proceed to main app ────────────────

    val navController = rememberNavController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Navigation state - using a custom back stack
    var selectedItem by remember { mutableStateOf(initialNavItem) }
    var currentScreen by remember {
        mutableStateOf(OperitRouter.getScreenForNavItem(initialNavItem))
    }
    val backStack = remember { mutableStateListOf<Screen>() }

    // Handle pending navigation from external intents (e.g. floating chat)
    LaunchedEffect(pendingNavigationDestination) {
        if (!pendingNavigationDestination.isNullOrBlank()) {
            val targetNavItem = when (pendingNavigationDestination) {
                "mini_apps" -> NavItem.MiniApps
                else -> null
            }
            targetNavItem?.let { navItem ->
                selectedItem = navItem
                currentScreen = OperitRouter.getScreenForNavItem(navItem)
                backStack.clear()
            }
        }
    }

    var isNavigatingBack by remember { mutableStateOf(false) }

    var topBarActions by remember { mutableStateOf<@Composable RowScope.() -> Unit>({}) }

    LaunchedEffect(currentScreen) {
        if (currentScreen !is Screen.AiChat && currentScreen !is Screen.TokenConfig) {
            topBarActions = {}
        }
    }

    // Navigation functions
    fun navigateTo(newScreen: Screen, fromDrawer: Boolean = false) {
        if (newScreen == currentScreen) return

        isNavigatingBack = false

        if (fromDrawer) {
            backStack.clear()
        } else {
            if (!newScreen.isSecondaryScreen) {
                if (backStack.isNotEmpty()) {
                    val aiChatScreen = backStack.find { it is Screen.AiChat }
                    backStack.clear()
                    if (aiChatScreen != null && currentScreen !is Screen.AiChat) {
                        backStack.add(aiChatScreen)
                    }
                }
                if (currentScreen is Screen.AiChat) {
                    backStack.add(currentScreen)
                }
            } else {
                backStack.add(currentScreen)
            }
        }
        currentScreen = newScreen
        // Update the selected NavItem if the new screen has one.
        newScreen.navItem?.let { navItem -> selectedItem = navItem }
    }

    fun goBack() {
        if (backStack.isNotEmpty()) {
            isNavigatingBack = true

            val previousScreen = backStack.removeLast()
            currentScreen = previousScreen
            // Update the selected NavItem if the previous screen has one.
            previousScreen.navItem?.let { navItem -> selectedItem = navItem }
        }
    }

    // Function to navigate to TokenConfig, treated as sub-navigation.
    fun navigateToTokenConfig() {
        navigateTo(Screen.TokenConfig)
    }

    // Register system back handler to use our custom back stack.
    BackHandler(enabled = backStack.isNotEmpty() && currentScreen !is Screen.AiChat, onBack = { goBack() })

    val canGoBack = currentScreen.isSecondaryScreen

    var isLoading by remember { mutableStateOf(false) }

    // Tablet mode sidebar state
    var isTabletSidebarExpanded by remember { mutableStateOf(true) }
    var tabletSidebarWidth by remember { mutableStateOf(280.dp) } // edgedefaultwide
    val collapsedTabletSidebarWidth = 64.dp // collapsewhenwide

    // Device screen size calculation
    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp

    // Determine if using tablet layout based on screen width
    // Using Material Design 3 guidelines:
    // - Less than 600dp: phone
    // - 600dp and above: tablet
    val useTabletLayout = screenWidthDp >= 600

    // Power user mode state (needs to be before navGroups)
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val isPowerUserMode by userPreferencesManager.powerUserMode.collectAsState(initial = true)

    // Navigation items grouped by category - Workspace and Configuration only
    val navGroups = listOf(
        NavGroup(
            R.string.nav_group_ai_features, // "Workspace"
        listOfNotNull(
            NavItem.AiChat,
            NavItem.Terminal,
            NavItem.Workspace,
            NavItem.Tasks,
            NavItem.MiniApps,
            NavItem.AgentCLIs,
            NavItem.Packages
        )
        ),
        NavGroup(
            R.string.nav_group_system, // "Configuration"
            listOfNotNull(
                NavItem.MemoryBase,
                NavItem.TokenConfig,
                NavItem.Permissions,
                NavItem.Settings,
                NavItem.Help
            )
        )
    )

    // Flattened list for components that need it
    val navItems = navGroups.flatMap { it.items }

    // Network state monitoring
    var isNetworkAvailable by remember { mutableStateOf(NetworkUtils.isNetworkAvailable(context)) }
    var networkType by remember { mutableStateOf(NetworkUtils.getNetworkType(context)) }

    // Periodically check network status
    LaunchedEffect(Unit) {
        while (true) {
            isNetworkAvailable = NetworkUtils.isNetworkAvailable(context)
            networkType = NetworkUtils.getNetworkType(context)
            delay(10000) // Check every 10 seconds
        }
    }

    // Get FPS counter display setting
    val displayPreferencesManager = remember { DisplayPreferencesManager.getInstance(context) }
    val showFpsCounter = displayPreferencesManager.showFpsCounter.collectAsState(initial = false).value

    // Create an instance of MCPRepository
    val mcpRepository = remember { MCPRepository(context) }

    // Initialize MCP plugin status
    LaunchedEffect(Unit) {
        launch {
            // First scan local installed plugins
            mcpRepository.syncInstalledStatus()
        }
    }

    // Calculate drawer width for phone mode
    val drawerWidth = (screenWidthDp * 0.75).dp // Drawer width is 3/4 of screen width

    // Main app container
    Box(modifier = Modifier.fillMaxSize().background(Color.Transparent)) {
        CompositionLocalProvider(LocalTopBarActions provides { actions: @Composable RowScope.() -> Unit ->
            topBarActions = actions
        }) {
            if (useTabletLayout) {
                // Tablet layout
                TabletLayout(
                    currentScreen = currentScreen,
                    selectedItem = selectedItem,
                    isTabletSidebarExpanded = isTabletSidebarExpanded,
                    isLoading = isLoading,
                    navGroups = navGroups,
                    navItems = navItems,
                    isNetworkAvailable = isNetworkAvailable,
                    networkType = networkType,
                    navController = navController,
                    scope = scope,
                    drawerState = drawerState,
                    showFpsCounter = showFpsCounter,
                    tabletSidebarWidth = tabletSidebarWidth,
                    collapsedTabletSidebarWidth = collapsedTabletSidebarWidth,
                    onScreenChange = { screen -> navigateTo(screen) },
                    onNavItemChange = { item ->
                        navigateTo(
                            OperitRouter.getScreenForNavItem(item),
                            fromDrawer = true
                        )
                    },
                    onToggleSidebar = {
                        isTabletSidebarExpanded = !isTabletSidebarExpanded
                    },
                    navigateToTokenConfig = ::navigateToTokenConfig,
                    canGoBack = canGoBack,
                    onGoBack = ::goBack,
                    isNavigatingBack = isNavigatingBack,
                    topBarActions = { topBarActions() },
                    isPro = authUiState.isPro
                )
            } else {
                // Phone layout
                PhoneLayout(
                    currentScreen = currentScreen,
                    selectedItem = selectedItem,
                    isLoading = isLoading,
                    navGroups = navGroups,
                    isNetworkAvailable = isNetworkAvailable,
                    networkType = networkType,
                    drawerWidth = drawerWidth,
                    navController = navController,
                    scope = scope,
                    drawerState = drawerState,
                    showFpsCounter = showFpsCounter,
                    onScreenChange = { screen -> navigateTo(screen) },
                    onNavItemChange = { item ->
                        navigateTo(
                            OperitRouter.getScreenForNavItem(item),
                            fromDrawer = true
                        )
                    },
                    navigateToTokenConfig = ::navigateToTokenConfig,
                    canGoBack = canGoBack,
                    onGoBack = ::goBack,
                    isNavigatingBack = isNavigatingBack,
                    topBarActions = { topBarActions() },
                    isPro = authUiState.isPro
                )
            }
        }

    }
}
