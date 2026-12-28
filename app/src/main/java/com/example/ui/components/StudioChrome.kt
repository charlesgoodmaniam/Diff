package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppTab
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class NavItemSpec(
    val tab: AppTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val studioNavItems = listOf(
    NavItemSpec(
        tab = AppTab.STUDIO,
        labelRes = R.string.nav_studio,
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_studio_tab"
    ),
    NavItemSpec(
        tab = AppTab.PLAYER,
        labelRes = R.string.nav_player,
        selectedIcon = Icons.Filled.PlayCircle,
        unselectedIcon = Icons.Outlined.PlayCircle,
        testTag = "nav_player_tab"
    ),
    NavItemSpec(
        tab = AppTab.LIBRARY,
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Filled.VideoLibrary,
        unselectedIcon = Icons.Outlined.VideoLibrary,
        testTag = "nav_library_tab"
    )
)

@Composable
fun LumaDiffBottomBar(
    activeTab: AppTab,
    reelCount: Int,
    onSelectTab: (AppTab) -> Unit
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        windowInsets = WindowInsets.navigationBars
    ) {
        studioNavItems.forEach { item ->
            val selected = activeTab == item.tab
            val label = stringResource(item.labelRes)
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(item.tab) },
                modifier = Modifier.testTag(item.testTag),
                icon = {
                    Box {
                        Icon(
                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = label,
                            modifier = Modifier.size(22.dp)
                        )
                        if (item.tab == AppTab.LIBRARY && reelCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                        }
                    }
                },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    }
}

@Composable
fun LumaDiffNavRail(
    activeTab: AppTab,
    reelCount: Int,
    onSelectTab: (AppTab) -> Unit
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxHeight()
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        BrandMarkBadge()
        Spacer(modifier = Modifier.height(28.dp))
        studioNavItems.forEach { item ->
            val selected = activeTab == item.tab
            val label = stringResource(item.labelRes)
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(item.tab) },
                modifier = Modifier.testTag(item.testTag),
                icon = {
                    Box {
                        Icon(
                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = label,
                            modifier = Modifier.size(22.dp)
                        )
                        if (item.tab == AppTab.LIBRARY && reelCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                        }
                    }
                },
                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    }
}

@Composable
fun BrandMarkBadge(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(primary.copy(alpha = 0.22f), secondary.copy(alpha = 0.18f))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(20.dp)) {
            val w = size.width
            val h = size.height
            drawCircle(
                color = primary,
                radius = w * 0.42f,
                center = Offset(w * 0.46f, h * 0.5f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.12f)
            )
            drawCircle(
                color = secondary,
                radius = w * 0.18f,
                center = Offset(w * 0.52f, h * 0.5f)
            )
        }
    }
}

@Composable
fun TelemetryPill(
    text: String,
    accent: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp
    ) {
        content()
    }
}

/**
 * Animated ambient diffusion field rendered while frames are denoising.
 * Strictly a loading/progress visualizer — never used as fake output content.
 */
@Composable
fun DiffusionFieldVisualizer(
    modifier: Modifier = Modifier,
    progressHint: Float = 0.35f
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val baseBg = MaterialTheme.colorScheme.surfaceContainerLowest

    val transition = rememberInfiniteTransition(label = "diffusion_field")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "diffusion_phase"
    )

    Canvas(modifier = modifier.fillMaxSize().background(baseBg)) {
        val w = size.width
        val h = size.height

        // Flowing volumetric radial light plumes
        val cx1 = w * (0.35f + 0.18f * cos(phase))
        val cy1 = h * (0.45f + 0.16f * sin(phase * 0.9f))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primary.copy(alpha = 0.42f), Color.Transparent),
                center = Offset(cx1, cy1),
                radius = w * 0.55f
            ),
            radius = w * 0.55f,
            center = Offset(cx1, cy1)
        )

        val cx2 = w * (0.68f - 0.18f * sin(phase * 1.1f))
        val cy2 = h * (0.55f + 0.14f * cos(phase))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondary.copy(alpha = 0.34f), Color.Transparent),
                center = Offset(cx2, cy2),
                radius = w * 0.50f
            ),
            radius = w * 0.50f,
            center = Offset(cx2, cy2)
        )

        val cx3 = w * (0.5f + 0.22f * cos(phase * 0.6f))
        val cy3 = h * (0.3f + 0.2f * sin(phase * 1.2f))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiary.copy(alpha = 0.25f), Color.Transparent),
                center = Offset(cx3, cy3),
                radius = w * 0.42f
            ),
            radius = w * 0.42f,
            center = Offset(cx3, cy3)
        )

        // Latent denoising particle lattice converging smoothly
        val cols = 16
        val rows = 10
        val spread = (1f - progressHint.coerceIn(0f, 0.9f)) * 18f
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val seedAngle = phase + (r * 0.63f) + (c * 0.47f)
                val px = (c + 0.5f) / cols * w + cos(seedAngle) * spread
                val py = (r + 0.5f) / rows * h + sin(seedAngle * 1.1f) * spread
                val alpha = (0.14f + 0.25f * ((sin(seedAngle) + 1f) / 2f)).coerceIn(0.08f, 0.45f)
                val dotColor = if ((r + c) % 3 == 0) primary else if ((r + c) % 3 == 1) secondary else tertiary
                drawCircle(
                    color = dotColor.copy(alpha = alpha),
                    radius = 2.2f + 1.8f * ((cos(seedAngle) + 1f) / 2f),
                    center = Offset(px, py)
                )
            }
        }
    }
}

@Composable
fun StudioHeaderRow(
    title: String,
    subtitle: String,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMarkBadge()
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        trailing?.invoke()
    }
}
