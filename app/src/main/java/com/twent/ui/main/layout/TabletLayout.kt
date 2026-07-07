package com.twent.ui.main.layout

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.twent.ui.common.NavItem
import com.twent.ui.main.NavGroup
import com.twent.ui.main.components.AppContent
import com.twent.ui.main.components.CollapsedDrawerContent
import com.twent.ui.main.components.DrawerContent
import com.twent.ui.main.screens.Screen
import kotlinx.coroutines.CoroutineScope
import androidx.compose.foundation.layout.RowScope

/** Layout for tablet devices with a permanent side navigation drawer */
@Composable
fun TabletLayout(
        currentScreen: Screen,
        selectedItem: NavItem,
        isTabletSidebarExpanded: Boolean,
        isLoading: Boolean,
        navGroups: List<NavGroup>,
        navItems: List<NavItem>,
        isNetworkAvailable: Boolean,
        networkType: String,
        navController: androidx.navigation.NavController,
        scope: CoroutineScope,
        drawerState: androidx.compose.material3.DrawerState,
        showFpsCounter: Boolean,
        tabletSidebarWidth: androidx.compose.ui.unit.Dp,
        collapsedTabletSidebarWidth: androidx.compose.ui.unit.Dp,
        onScreenChange: (Screen) -> Unit,
        onNavItemChange: (NavItem) -> Unit,
        onToggleSidebar: () -> Unit,
        navigateToTokenConfig: () -> Unit,
        canGoBack: Boolean,
        onGoBack: () -> Unit,
        isNavigatingBack: Boolean = false,
        topBarActions: @Composable RowScope.() -> Unit = {},
        isPro: Boolean = false
) {
        val animatedSidebarWidth by
                animateDpAsState(
                        targetValue =
                                if (isTabletSidebarExpanded) tabletSidebarWidth
                                else collapsedTabletSidebarWidth,
                        animationSpec = tween(durationMillis = 280),
                        label = "sidebarWidth"
                )

        Box(modifier = Modifier.fillMaxSize()) {
                val contentWidth by
                        animateDpAsState(
                                targetValue =
                                        if (isTabletSidebarExpanded)
                                                androidx.compose.ui.platform.LocalConfiguration
                                                        .current
                                                        .screenWidthDp
                                                        .dp - tabletSidebarWidth + 1.dp // 1dpresolverightwhiteissue
                                        else
                                                androidx.compose.ui.platform.LocalConfiguration
                                                        .current
                                                        .screenWidthDp
                                                        .dp - collapsedTabletSidebarWidth + 1.dp, // 1dpresolverightwhiteissue
                                animationSpec = tween(durationMillis = 280),
                                label = "contentWidth"
                        )

                Surface(
                        modifier =
                                Modifier.width(animatedSidebarWidth)
                                        .fillMaxHeight()
                                        .zIndex(2f), // correctedgeincontentup
                        shadowElevation = 4.dp,
                        color = MaterialTheme.colorScheme.surface
                ) {
                        if (isTabletSidebarExpanded) {
                                DrawerContent(
                                        navGroups = navGroups,
                                        currentScreen = currentScreen,
                                        selectedItem = selectedItem,
                                        isNetworkAvailable = isNetworkAvailable,
                                        networkType = networkType,
                                        scope = scope,
                                        drawerState = drawerState,
                                        onScreenSelected = { screen, item ->
                                                onScreenChange(screen)
                                                onNavItemChange(item)
                                        },
                                        isPro = isPro
                                )
                        } else {
                                CollapsedDrawerContent(
                                        navItems = navItems,
                                        selectedItem = selectedItem,
                                        isNetworkAvailable = isNetworkAvailable,
                                        onScreenSelected = { screen, item ->
                                                onScreenChange(screen)
                                                onNavItemChange(item)
                                        },
                                        isPro = isPro
                                )
                        }
                }

                Box(
                        modifier =
                                Modifier.width(contentWidth)
                                        .fillMaxHeight()
                                        .offset(x = animatedSidebarWidth)
                                        .zIndex(1f)
                ) {
                        AppContent(
                                currentScreen = currentScreen,
                                selectedItem = selectedItem,
                                useTabletLayout = true,
                                isTabletSidebarExpanded = isTabletSidebarExpanded,
                                isLoading = isLoading,
                                navController = navController,
                                scope = scope,
                                drawerState = drawerState,
                                showFpsCounter = showFpsCounter,
                                onScreenChange = onScreenChange,
                                onNavItemChange = onNavItemChange,
                                onToggleSidebar = onToggleSidebar,
                                navigateToTokenConfig = navigateToTokenConfig,
                                onGestureConsumed = { consumed ->
                                },
                                canGoBack = canGoBack,
                                onGoBack = onGoBack,
                                isNavigatingBack = isNavigatingBack,
                                actions = topBarActions,
                                isPro = isPro
                        )
                }
        }
}
