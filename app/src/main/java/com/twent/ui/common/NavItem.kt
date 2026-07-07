package com.twent.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.twent.R

/**
 * Navigation items for the app's bottom navigation and drawer.
 * Each item has a title resource ID, icon, and route.
 * NO items are gated — all screens are free.
 */
sealed class NavItem(
    val titleResId: Int,
    val icon: ImageVector,
    val route: String
) {
    data object AiChat : NavItem(R.string.nav_ai_chat, Icons.Outlined.Chat, "ai_chat")
    data object Settings : NavItem(R.string.nav_settings, Icons.Outlined.Settings, "settings")
    data object Help : NavItem(R.string.nav_help, Icons.Outlined.Help, "help")
    data object About : NavItem(R.string.nav_about, Icons.Outlined.Info, "about")
    data object Packages : NavItem(R.string.nav_packages, Icons.Outlined.Extension, "packages")
    data object MemoryBase : NavItem(R.string.nav_memory_base, Icons.Outlined.Memory, "memory_base")
    data object Tasks : NavItem(R.string.nav_tasks, Icons.Outlined.CheckCircle, "tasks")
    data object TokenConfig : NavItem(R.string.nav_token_config, Icons.Outlined.Key, "token_config")
    data object UpdateHistory : NavItem(R.string.nav_update_history, Icons.Outlined.History, "update_history")
    data object AgentCLIs : NavItem(R.string.nav_agent_clis, Icons.Outlined.Terminal, "agent_clis")
    data object MiniApps : NavItem(R.string.nav_mini_apps, Icons.Outlined.PhoneAndroid, "mini_apps")
    data object MCP : NavItem(R.string.nav_mcp, Icons.Outlined.AccountTree, "mcp")
    data object Integrations : NavItem(R.string.nav_integrations, Icons.Outlined.Layers, "integrations")
    data object Workspace : NavItem(R.string.nav_workspace, Icons.Outlined.FolderOpen, "workspace")
    data object Terminal : NavItem(R.string.nav_terminal, Icons.Outlined.Code, "terminal")
    data object Permissions : NavItem(R.string.nav_permissions, Icons.Outlined.Security, "permissions")
}

/**
 * Navigation groups for organizing items in the navigation drawer.
 */
data class NavGroup(
    val titleResId: Int,
    val items: List<NavItem>
)

/**
 * Default navigation groups for the app.
 */
val defaultNavGroups = listOf(
    NavGroup(
        titleResId = R.string.nav_group_main,
        items = listOf(
            NavItem.AiChat,
            NavItem.Tasks,
            NavItem.MemoryBase,
            NavItem.AgentCLIs,
            NavItem.Packages,
            NavItem.MiniApps,
            NavItem.Integrations,
            NavItem.MCP,
            NavItem.Workspace,
            NavItem.Terminal
        )
    ),
    NavGroup(
        titleResId = R.string.nav_group_utilities,
        items = listOf(
            NavItem.TokenConfig,
            NavItem.UpdateHistory,
            NavItem.Settings,
            NavItem.Help,
            NavItem.About
        )
    )
)
