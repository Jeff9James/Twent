package com.twent.ui.features.advanced

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.R

/** The fixed set of prosumer "tabs" inside the Advanced switcher. */
data class AdvancedTab(
    val titleRes: Int,
    val icon: ImageVector,
    val route: String,
    val subtitleRes: Int
)

val AdvancedTabs = listOf(
    AdvancedTab(R.string.nav_terminal, Icons.Outlined.Code, "terminal", R.string.advanced_subtitle_terminal),
    AdvancedTab(R.string.nav_memory_base, Icons.Outlined.Memory, "memory_base", R.string.advanced_subtitle_memory),
    AdvancedTab(R.string.nav_packages, Icons.Outlined.Extension, "packages", R.string.advanced_subtitle_plugins),
    AdvancedTab(R.string.nav_token_config, Icons.Outlined.Key, "token_config", R.string.advanced_subtitle_token),
    AdvancedTab(R.string.nav_agent_clis, Icons.Outlined.Terminal, "agent_clis", R.string.advanced_subtitle_cli)
)

fun advancedTabForRoute(route: String?): AdvancedTab? =
    AdvancedTabs.firstOrNull { it.route == route }

/**
 * Arc-style card switcher for the prosumer surfaces.
 *
 * State contract:
 *  - selectedRoute == null  -> show the card grid
 *  - selectedRoute != null  -> caller renders that tab's full-screen pane
 *
 * This composable only draws the GRID; the pane is composed by the host
 * (Screen.Advanced) so it can reuse the existing Screen.Content plumbing.
 */
@Composable
fun AdvancedTabGrid(
    selectedRoute: String?,
    onTabSelected: (AdvancedTab) -> Unit,
    onBackToGrid: () -> Unit
) {
    if (selectedRoute == null) {
        // ===== Card grid (switcher overview) =====
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Text(
                text = stringResource(R.string.nav_advanced),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, bottom = 24.dp
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                items(count = AdvancedTabs.size, key = { AdvancedTabs[it].route }) { index ->
                    val tab = AdvancedTabs[index]
                    AdvancedCard(tab = tab, active = false, onClick = { onTabSelected(tab) })
                }
            }
        }
    } else {
        // ===== Open tab: slim header chip row to jump back / switch =====
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackToGrid) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = stringResource(R.string.back_to_advanced_tabs),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                AdvancedTabs.forEach { tab ->
                    val isCurrent = tab.route == selectedRoute
                    Box(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                else Color.Transparent
                            )
                            .clickable(enabled = !isCurrent) {
                                onTabSelected(tab)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = stringResource(tab.titleRes),
                            tint = if (isCurrent) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun AdvancedCard(
    tab: AdvancedTab,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(
                width = if (active) 2.dp else 1.dp,
                color = if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = tab.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = stringResource(tab.titleRes),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
        Text(
            text = stringResource(tab.subtitleRes),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            maxLines = 2
        )
    }
}
