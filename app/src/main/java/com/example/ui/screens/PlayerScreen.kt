package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.CameraMotion
import com.example.data.KeyframeUi
import com.example.data.TransitionStyle
import com.example.data.VideoProjectUi
import com.example.ui.components.GlassPanel
import com.example.ui.components.StudioHeaderRow
import com.example.ui.components.TelemetryPill
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun PlayerScreen(
    project: VideoProjectUi?,
    selectedShotIndex: Int,
    onSelectShot: (Int) -> Unit,
    onRegenerateShot: (VideoProjectUi, KeyframeUi) -> Unit,
    onRecompile: (VideoProjectUi, TransitionStyle, Float) -> Unit,
    onShareMp4: (VideoProjectUi) -> Unit,
    onOpenMp4: (VideoProjectUi) -> Unit,
    onOpenStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (project == null || project.keyframes.isEmpty()) {
        EmptyPlayerState(onOpenStudio = onOpenStudio, modifier = modifier)
        return
    }

    val totalDuration = project.totalDurationSeconds.coerceAtLeast(1f)
    var isPlaying by remember(project.id) { mutableStateOf(true) }
    var isLooping by remember(project.id) { mutableStateOf(true) }
    var playheadSec by remember(project.id) { mutableFloatStateOf(0f) }
    var editTransition by remember(project.id, project.transitionStyle) { mutableStateOf(project.transitionStyle) }
    var editSecondsPerShot by remember(project.id, project.secondsPerShot) { mutableFloatStateOf(project.secondsPerShot) }

    LaunchedEffect(project.id, isPlaying, isLooping, project.secondsPerShot, project.keyframes.size) {
        if (!isPlaying) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        while (isPlaying) {
            val now = withFrameNanos { it }
            val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
            lastNanos = now
            var next = playheadSec + dt
            if (next >= totalDuration) {
                if (isLooping) {
                    next %= totalDuration
                } else {
                    next = totalDuration
                    isPlaying = false
                }
            }
            playheadSec = next
        }
    }

    val shotIndexFloat = (playheadSec / project.secondsPerShot).coerceIn(0f, project.keyframes.size - 0.001f)
    val currentShotIdx = floor(shotIndexFloat).toInt().coerceIn(0, project.keyframes.lastIndex)
    val localT = (shotIndexFloat - currentShotIdx).coerceIn(0f, 1f)
    val currentShot = project.keyframes[currentShotIdx]
    val nextShot = project.keyframes.getOrNull(currentShotIdx + 1)
    val inspectedShot = project.keyframes.getOrNull(selectedShotIndex.coerceIn(0, project.keyframes.lastIndex)) ?: currentShot

    val fileSizeMb = remember(project.videoPath) {
        val bytes = File(project.videoPath).takeIf { it.exists() }?.length() ?: 0L
        if (bytes > 0L) String.format("%.2f MB", bytes / (1024f * 1024f)) else "MP4"
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                StudioHeaderRow(
                    title = project.title,
                    subtitle = "${project.aspectRatio.id} • ${project.fps} FPS • $fileSizeMb",
                    trailing = {
                        TelemetryPill(
                            text = project.style.label.uppercase(),
                            accent = Color(project.style.accentHex)
                        )
                    }
                )
            }

            // Motion-Interpolated Cinema Viewport
            item {
                val viewportRatio = project.aspectRatio.ratioValue.coerceIn(0.65f, 1.85f)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(viewportRatio)
                            .clip(RoundedCornerShape(22.dp))
                            .clickable { isPlaying = !isPlaying }
                            .testTag("player_viewport")
                    ) {
                        val easedT = -(cos(PI * localT).toFloat() - 1f) / 2f
                        MotionKeyframeLayer(
                            imagePath = currentShot.imagePath,
                            motion = currentShot.cameraMotion,
                            progress = easedT,
                            alpha = 1f
                        )

                        // Preview transition matching compiled MP4
                        val transitionWindow = 0.25f
                        if (nextShot != null && project.transitionStyle != TransitionStyle.HARD_CUT && localT > 1f - transitionWindow) {
                            val trT = ((localT - (1f - transitionWindow)) / transitionWindow).coerceIn(0f, 1f)
                            when (project.transitionStyle) {
                                TransitionStyle.CROSS_DISSOLVE -> {
                                    MotionKeyframeLayer(
                                        imagePath = nextShot.imagePath,
                                        motion = nextShot.cameraMotion,
                                        progress = 0f,
                                        alpha = trT
                                    )
                                }
                                TransitionStyle.DIP_BLACK -> {
                                    val dipAlpha = if (trT < 0.5f) trT * 2f else (1f - trT) * 2f
                                    if (trT >= 0.5f) {
                                        MotionKeyframeLayer(
                                            imagePath = nextShot.imagePath,
                                            motion = nextShot.cameraMotion,
                                            progress = 0f,
                                            alpha = 1f
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = dipAlpha))
                                    )
                                }
                                TransitionStyle.LIGHT_FLASH -> {
                                    val flare = sin(trT * PI).toFloat().coerceIn(0f, 1f)
                                    if (trT >= 0.5f) {
                                        MotionKeyframeLayer(
                                            imagePath = nextShot.imagePath,
                                            motion = nextShot.cameraMotion,
                                            progress = 0f,
                                            alpha = 1f
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = flare * 0.85f))
                                    )
                                }
                                TransitionStyle.HARD_CUT -> Unit
                            }
                        }

                        // Subtle vignette overlay + live shot badge
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.45f),
                                            Color.Transparent,
                                            Color.Transparent,
                                            MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.65f)
                                        )
                                    )
                                )
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                                .align(Alignment.TopStart),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TelemetryPill(
                                text = "SHOT ${currentShotIdx + 1}/${project.keyframes.size} • ${currentShot.cameraMotion.label.uppercase()}",
                                accent = MaterialTheme.colorScheme.primary
                            )
                            TelemetryPill(
                                text = formatTimecode(playheadSec),
                                accent = MaterialTheme.colorScheme.secondary
                            )
                        }

                        if (!isPlaying) {
                            Surface(
                                modifier = Modifier
                                    .size(56.dp)
                                    .align(Alignment.Center),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.82f),
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = "Play video",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Timeline Scrubber & Transport Controls
            item {
                GlassPanel {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Slider(
                            value = playheadSec.coerceIn(0f, totalDuration),
                            onValueChange = {
                                isPlaying = false
                                playheadSec = it
                            },
                            valueRange = 0f..totalDuration,
                            modifier = Modifier.testTag("timeline_scrubber"),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.outline
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${formatTimecode(playheadSec)} / ${formatTimecode(totalDuration)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { isLooping = !isLooping },
                                    modifier = Modifier.testTag("loop_toggle_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Repeat,
                                        contentDescription = "Toggle loop",
                                        tint = if (isLooping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (playheadSec >= totalDuration - 0.05f) playheadSec = 0f
                                        isPlaying = !isPlaying
                                    },
                                    modifier = Modifier.testTag("play_pause_button")
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Export / Share MP4 Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { onShareMp4(project) },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("share_mp4_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.share_mp4))
                    }
                    OutlinedButton(
                        onClick = { onOpenMp4(project) },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("open_mp4_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.open_mp4))
                    }
                }
            }

            // Storyboard Filmstrip
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Storyboard Keyframes",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${project.keyframes.size} SHOTS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        project.keyframes.forEachIndexed { idx, kf ->
                            val selected = idx == inspectedShot.frameIndex
                            Surface(
                                onClick = {
                                    onSelectShot(idx)
                                    isPlaying = false
                                    playheadSec = idx * project.secondsPerShot
                                },
                                modifier = Modifier
                                    .width(124.dp)
                                    .testTag("filmstrip_shot_$idx"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Column {
                                    AsyncImage(
                                        model = File(kf.imagePath),
                                        contentDescription = "Keyframe ${idx + 1}: ${kf.title}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(74.dp)
                                            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                                    )
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = "0${idx + 1} • ${kf.title}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Shot Inspector & Regenerate
            item {
                GlassPanel {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Shot ${inspectedShot.frameIndex + 1}: ${inspectedShot.title}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${inspectedShot.cameraMotion.label} • ${inspectedShot.lightingCue}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            TelemetryPill(
                                text = "SEED ${project.seed}",
                                accent = MaterialTheme.colorScheme.tertiary
                            )
                        }

                        Text(
                            text = inspectedShot.prompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            onClick = { onRegenerateShot(project, inspectedShot) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("regenerate_shot_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${stringResource(R.string.regenerate_shot)} ${inspectedShot.frameIndex + 1}",
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Recompile with different transition / pacing
            item {
                GlassPanel {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Edit & Recompile MP4",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TransitionStyle.entries.forEach { tr ->
                                FilterChip(
                                    selected = editTransition == tr,
                                    onClick = { editTransition = tr },
                                    label = { Text(tr.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.secondary
                                    )
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Shot Duration",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = String.format("%.1fs / shot", editSecondsPerShot),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = editSecondsPerShot,
                            onValueChange = { editSecondsPerShot = (it * 2f).roundToInt() / 2f },
                            valueRange = 1.5f..3.5f,
                            steps = 3
                        )
                        Button(
                            onClick = { onRecompile(project, editTransition, editSecondsPerShot) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("recompile_mp4_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(Icons.Filled.Movie, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.recompile_mp4), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MotionKeyframeLayer(
    imagePath: String,
    motion: CameraMotion,
    progress: Float,
    alpha: Float
) {
    val scale: Float
    val txFactor: Float
    val tyFactor: Float
    when (motion) {
        CameraMotion.ZOOM_IN -> {
            scale = 1.04f + 0.14f * progress
            txFactor = 0f
            tyFactor = -0.01f * progress
        }
        CameraMotion.ZOOM_OUT -> {
            scale = 1.18f - 0.14f * progress
            txFactor = 0f
            tyFactor = 0.01f * (1f - progress)
        }
        CameraMotion.PAN_RIGHT -> {
            scale = 1.14f
            txFactor = -0.04f + 0.08f * progress
            tyFactor = 0f
        }
        CameraMotion.PAN_LEFT -> {
            scale = 1.14f
            txFactor = 0.04f - 0.08f * progress
            tyFactor = 0f
        }
        CameraMotion.DRIFT_UP -> {
            scale = 1.14f
            txFactor = 0f
            tyFactor = 0.035f - 0.07f * progress
        }
        CameraMotion.ORBIT -> {
            scale = 1.12f + 0.04f * sin(progress * PI).toFloat()
            txFactor = -0.02f + 0.04f * progress
            tyFactor = 0.015f * cos(progress * PI).toFloat()
        }
    }

    AsyncImage(
        model = File(imagePath),
        contentDescription = "Animated diffusion video frame",
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = txFactor * size.width
                translationY = tyFactor * size.height
                this.alpha = alpha
            }
    )
}

@Composable
private fun EmptyPlayerState(
    onOpenStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_reels)
    } else null

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AsyncImage(
                model = R.drawable.img_empty_reels,
                contentDescription = "No video loaded yet",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(22.dp))
            )
            Text(
                text = "No active reel selected",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Generate a diffusion video sequence in Studio or choose a saved reel from your library.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onOpenStudio,
                modifier = Modifier
                    .height(50.dp)
                    .testTag("empty_player_studio_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.start_creating))
            }
        }
    }
}

private fun formatTimecode(seconds: Float): String {
    val clamped = seconds.coerceAtLeast(0f)
    val whole = clamped.toInt()
    val tenths = ((clamped - whole) * 10f).toInt().coerceIn(0, 9)
    val mins = whole / 60
    val secs = whole % 60
    return String.format("%02d:%02d.%d", mins, secs, tenths)
}
