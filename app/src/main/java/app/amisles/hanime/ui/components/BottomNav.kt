package app.amisles.hanime.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.amisles.hanime.core.ui.R
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

sealed class Screen(val route: String, val labelResId: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    object Home : Screen("home", R.string.nav_home, Icons.Default.Home)
    object Search : Screen("search", R.string.nav_search, Icons.Default.Search)
    object Download : Screen("download", R.string.nav_download, Icons.Default.Download)
    object Profile : Screen("profile", R.string.nav_profile, Icons.Default.Person)
}

val screens = listOf(Screen.Home, Screen.Search, Screen.Download, Screen.Profile)

/** 底部导航栏单个条目的最小高度（含点击热区），图标与文字在其中垂直居中。 */
private val BottomNavItemMinHeight = 64.dp
private val BottomNavIconPillWidth = 58.dp
private val BottomNavIconPillHeight = 32.dp

@Composable
fun BottomNav(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    hazeState: HazeState,
    showLabels: Boolean = false
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .hazeEffect(hazeState) {
                backgroundColor = colorScheme.surface
                tints = listOf(HazeTint(colorScheme.surface.copy(alpha = 0.72f)))
                blurRadius = 18.dp
                noiseFactor = 0.08f
                fallbackTint = HazeTint(colorScheme.surface.copy(alpha = 0.92f))
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* 仅消费触摸事件，不执行操作 */ }
                .navigationBarsPadding(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            screens.forEach { screen ->
                val isSelected = currentRoute.startsWith(screen.route)
                Column(
                    modifier = Modifier
                        .widthIn(min = 64.dp)
                        .heightIn(min = BottomNavItemMinHeight)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onNavigate(screen.route) },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = BottomNavIconPillWidth, height = BottomNavIconPillHeight)
                            .clip(CircleShape)
                            .background(if (isSelected) colorScheme.primary else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = screen.icon,
                            contentDescription = stringResource(screen.labelResId),
                            tint = if (isSelected) colorScheme.onPrimary else colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    if (showLabels) {
                        Text(
                            text = stringResource(screen.labelResId),
                            fontSize = 12.sp,
                            color = if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
