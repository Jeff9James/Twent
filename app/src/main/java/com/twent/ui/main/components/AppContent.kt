package com.twent.ui.main.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallTopAppBar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.twent.R
import com.twent.data.preferences.UserPreferencesManager
import com.twent.data.repository.ChatHistoryManager
import com.twent.ui.common.NavItem
import com.twent.ui.common.displays.FpsCounter
import com.twent.ui.main.screens.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.annotation.RequiresApi
import android.os.Build
import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.setValue
import com.twent.ui.components.CustomScaffold
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity

val LocalIsCurrentScreen = compositionLocalOf { true }

private enum class ScreenVisibility {
    VISIBLE,
    HIDDEN
}

@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalAnimationApi::class)
@Composable
fun AppContent(
        currentScreen: Screen,
        selectedItem: NavItem,
        useTabletLayout: Boolean,
        isTabletSidebarExpanded: Boolean,
        isLoading: Boolean,
        navController: NavController,
        scope: CoroutineScope,
        drawerState: androidx.compose.material3.DrawerState,
        showFpsCounter: Boolean,
        onScreenChange: (Screen) -> Unit,
        onNavItemChange: (NavItem) -> Unit,
        onToggleSidebar: () -> Unit,
        navigateToTokenConfig: () -> Unit,
        onLoading: (Boolean) -> Unit = {},
        onError: (String) -> Unit = {},
        onGestureConsumed: (Boolean) -> Unit = {},
        canGoBack: Boolean,
        onGoBack: () -> Unit,
        isNavigatingBack: Boolean = false,
        actions: @Composable RowScope.() -> Unit = {},
) {
    // Get background image state
    val context = LocalContext.current
    val preferencesManager = UserPreferencesManager.getInstance(context)
    val useBackgroundImage =
            preferencesManager.useBackgroundImage.collectAsState(initial = false).value
    val backgroundImageUri =
            preferencesManager.backgroundImageUri.collectAsState(initial = null).value
    val hasBackgroundImage = useBackgroundImage && backgroundImageUri != null

    // Get toolbar transparency setting
    val toolbarTransparent =
            preferencesManager.toolbarTransparent.collectAsState(initial = false).value
    
    // Get AppBar custom color settings
    val useCustomAppBarColor =
            preferencesManager.useCustomAppBarColor.collectAsState(initial = false).value
    val customAppBarColor =
            preferencesManager.customAppBarColor.collectAsState(initial = null).value

    // Get AppBar content color settings
    val forceAppBarContentColor =
            preferencesManager.forceAppBarContentColor.collectAsState(initial = false).value
    val appBarContentColorMode =
            preferencesManager.appBarContentColorMode.collectAsState(
                            initial = UserPreferencesManager.APP_BAR_CONTENT_COLOR_MODE_LIGHT
                    )
                    .value

    // Orange header: icons + text default to dark blue (was onPrimary, purple in dark mode).
    // Explicit user override (light/dark) is still respected.
    // Dark blue 0xFF0D47A1 on orange 0xFFF09020 for contrast.
    val appBarContentColor =
            if (forceAppBarContentColor) {
                when (appBarContentColorMode) {
                    UserPreferencesManager.APP_BAR_CONTENT_COLOR_MODE_LIGHT -> Color.White
                    UserPreferencesManager.APP_BAR_CONTENT_COLOR_MODE_DARK -> Color.Black
                    else -> Color(0xFF0D47A1)
                }
            } else {
                Color(0xFF0D47A1)
            }

    // getchathistorymanager
    val chatHistoryManager = ChatHistoryManager.getInstance(context)
    val currentChatId = chatHistoryManager.currentChatIdFlow.collectAsState(initial = null).value
    val chatHistories =
            chatHistoryManager.chatHistoriesFlow.collectAsState(initial = emptyList()).value

    // Get custom chat title from preferences
    val customChatTitle by preferencesManager.customChatTitle.collectAsState(initial = null)


    // currentchattitle
    val currentChatTitle =
            if (currentChatId != null) {
                chatHistories.find { it.id == currentChatId }?.title ?: ""
            } else {
                ""
            }

    val screenCache = remember { mutableStateMapOf<String, @Composable () -> Unit>() }
    val currentScreenKey = currentScreen.toString()

    val previousScreenState = remember { mutableStateOf<Screen?>(null) }

    LaunchedEffect(currentScreen, isNavigatingBack) {
        val previousScreen = previousScreenState.value
        if (isNavigatingBack && previousScreen != null) {
            val keyToRemove = previousScreen.toString()
            if (keyToRemove != currentScreenKey) {
                screenCache.remove(keyToRemove)
            }
        }
        previousScreenState.value = currentScreen
    }

    CompositionLocalProvider(LocalAppBarContentColor provides appBarContentColor) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                SmallTopAppBar(
                    windowInsets = WindowInsets.statusBars,
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text =
                                when {
                                    currentScreen is Screen.AiChat && !customChatTitle.isNullOrEmpty() ->
                                        customChatTitle!!
                                    currentScreen.getTitle().isNotBlank() ->
                                        currentScreen.getTitle()
                                    selectedItem.titleResId != 0 ->
                                        stringResource(id = selectedItem.titleResId)
                                    else -> ""
                                },
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = appBarContentColor
                            )

                            if (currentScreen is Screen.AiChat && currentChatTitle.isNotBlank()) {
                                Text(
                                    text = "- $currentChatTitle",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = appBarContentColor.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (canGoBack) {
                                    onGoBack()
                                } else {
                                    if (useTabletLayout) {
                                        onToggleSidebar()
                                    } else {
                                        scope.launch { drawerState.open() }
                                    }
                                }
                            }
                        ) {
                            if (canGoBack) {
                                Icon(
                                    Icons.Default.ArrowBack,
                                    contentDescription = stringResource(R.string.app_content_navigate_back),
                                    tint = appBarContentColor
                                )
                            } else if (useTabletLayout && isTabletSidebarExpanded) {
                                Icon(
                                    Icons.Filled.ChevronLeft,
                                    contentDescription = stringResource(R.string.app_content_collapse_sidebar),
                                    tint = appBarContentColor
                                )
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_sidebar_menu),
                                    contentDescription = stringResource(id = R.string.menu),
                                    tint = appBarContentColor
                                )
                            }
                        }
                    },
                    actions = actions,
                    colors =
                    TopAppBarDefaults.smallTopAppBarColors(
                        containerColor =
                        when {
                            toolbarTransparent -> Color.Transparent
                            useCustomAppBarColor && customAppBarColor != null -> Color(customAppBarColor)
                            else -> MaterialTheme.colorScheme.primary
                        },
                        titleContentColor = appBarContentColor,
                        navigationIconContentColor = appBarContentColor,
                        actionIconContentColor = appBarContentColor
                    ),
                )
            },
            containerColor = Color.Transparent
        ) { innerPadding ->
            Surface(
                modifier = Modifier
                    .padding(innerPadding)
                    .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
                    .fillMaxSize(),
                color =
                if (hasBackgroundImage) Color.Transparent
                else MaterialTheme.colorScheme.background
            ) {
                if (isLoading) {
                    // loadingstate
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                modifier = Modifier.size(48.dp),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "...",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.app_content_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (!screenCache.containsKey(currentScreenKey)) {
                            screenCache[currentScreenKey] = {
                                currentScreen.Content(
                                        navController = navController,
                                        navigateTo = onScreenChange,
                                        updateNavItem = onNavItemChange,
                                        onGoBack = onGoBack,
                                        hasBackgroundImage = hasBackgroundImage,
                                        onLoading = onLoading,
                                        onError = onError,
                                        onGestureConsumed = if (currentScreen is Screen.AiChat) onGestureConsumed else { _ -> }
                                )
                            }
                        }

                        var previousScreenKey by remember { mutableStateOf<String?>(null) }
                        var isTransitioning by remember { mutableStateOf(false) }
                        
                        LaunchedEffect(currentScreenKey) {
                            if (previousScreenKey != null && previousScreenKey != currentScreenKey) {
                                isTransitioning = true
                                kotlinx.coroutines.delay(400) // andwhenlong
                                isTransitioning = false
                            }
                            previousScreenKey = currentScreenKey
                        }

                        screenCache.forEach { (screenKey, screenContent) ->
                            val isCurrentScreen = screenKey == currentScreenKey
                            val isPreviousScreen = screenKey == previousScreenKey && isTransitioning
                            
                            if (isCurrentScreen || isPreviousScreen) {
                                key(screenKey) {
                                    var visibility by remember { mutableStateOf(ScreenVisibility.HIDDEN) }

                                    LaunchedEffect(isCurrentScreen) {
                                        visibility = if (isCurrentScreen) ScreenVisibility.VISIBLE else ScreenVisibility.HIDDEN
                                    }

                                    val transition = updateTransition(
                                        targetState = visibility,
                                        label = "ScreenVisibilityTransition"
                                    )

                                    val alpha by transition.animateFloat(
                                        transitionSpec = {
                                            tween(durationMillis = 400)
                                        },
                                        label = "ScreenAlphaAnimation"
                                    ) { visibility ->
                                        if (visibility == ScreenVisibility.VISIBLE) 1f else 0f
                                    }

                                    Box(
                                        modifier =
                                            Modifier.fillMaxSize()
                                                .zIndex(if (isCurrentScreen) 1f else 0f)
                                                .graphicsLayer { this.alpha = alpha }
                                    ) {
                                        Box(modifier = Modifier.fillMaxSize()) {
                                            CompositionLocalProvider(LocalIsCurrentScreen provides isCurrentScreen) {
                                                screenContent()
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (showFpsCounter) {
                            FpsCounter(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 80.dp, end = 16.dp)
                                    .zIndex(2f)
                            )
                        }
                    }
                }
            }
        }
    }
}

