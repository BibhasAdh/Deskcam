package com.homelab.deskcam.ui.clock

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.ui.graphics.vector.ImageVector
import com.homelab.deskcam.music.MusicState
import com.homelab.deskcam.music.NowPlayingController
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homelab.deskcam.data.AppSettings
import com.homelab.deskcam.data.ClockStyle
import com.homelab.deskcam.data.SettingsRepository
import com.homelab.deskcam.pomodoro.Phase
import com.homelab.deskcam.pomodoro.PomodoroController
import com.homelab.deskcam.pomodoro.PomodoroService
import com.homelab.deskcam.stream.StreamHub
import com.homelab.deskcam.ui.common.rememberNow
import java.time.LocalDateTime

private const val SWIPE_THRESHOLD_PX = 120f

@Composable
fun ClockScreen(
    settings: AppSettings,
    controlsVisible: Boolean,
    onTap: () -> Unit,
    onInteract: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = rememberNow()
    val accent = MaterialTheme.colorScheme.primary
    val stream by StreamHub.status.collectAsStateWithLifecycle()
    val pomodoro by PomodoroController.state.collectAsStateWithLifecycle()
    val music by NowPlayingController.state.collectAsStateWithLifecycle()
    var dragTotal by remember { mutableFloatStateOf(0f) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val shift = if (settings.aodEnabled && settings.burnInShift) burnInOffset(now) else DpOffset.Zero

    // The Music face's big cover (animated when the album has Apple Music motion artwork) while a song is on.
    val playingNow = music as? MusicState.Playing
    val showCover = settings.clockStyle == ClockStyle.MUSIC && playingNow != null
    val motion = if (settings.motionArtwork) playingNow?.motion else null

    BoxWithConstraints(
        modifier
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onDragEnd = {
                        when {
                            dragTotal < -SWIPE_THRESHOLD_PX -> cycleStyle(+1)
                            dragTotal > SWIPE_THRESHOLD_PX -> cycleStyle(-1)
                        }
                        onInteract()
                    },
                ) { change, amount ->
                    change.consume()
                    dragTotal += amount
                }
            }
    ) {
        // Music face: the whole screen glows with slowly moving colours from the album art.
        if (settings.clockStyle == ClockStyle.MUSIC && settings.musicBackground) {
            MusicBackground((music as? MusicState.Playing)?.art, Modifier.fillMaxSize())
        }
        // The cover fills the full height on the left (top in portrait) and melts into the background.
        val motionSide = if (landscape) maxHeight else maxWidth
        if (showCover && playingNow != null) {
            MusicCover(
                motion,
                playingNow.art,
                playingNow.track.isPlaying,
                Modifier
                    .align(if (landscape) Alignment.CenterStart else Alignment.TopCenter)
                    .size(motionSide)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val fade = if (landscape) {
                            Brush.horizontalGradient(0.62f to Color.Black, 1f to Color.Transparent)
                        } else {
                            Brush.verticalGradient(0.62f to Color.Black, 1f to Color.Transparent)
                        }
                        drawRect(fade, blendMode = BlendMode.DstIn)
                    },
            )
        }

        // Clock area. Phones like the Redmi Note 9 Pro are only ~393 dp tall in landscape, so margins
        // stay modest: the top leaves room for the status chips, the sides keep clear of the punch-hole
        // (safeDrawing also covers the cutout). The face is scaled to fill what is left.
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                // Equal top and bottom margins so every face sits exactly in the vertical centre.
                // The top margin also has to clear the status chips, so the bottom matches it.
                .padding(
                    // With the cover showing, the face uses the space beside (or below) it.
                    start = if (showCover && landscape) motionSide * 0.86f else if (landscape) 40.dp else 20.dp,
                    end = if (landscape) 40.dp else 20.dp,
                    top = if (showCover && !landscape) motionSide * 0.9f else if (landscape) 40.dp else 84.dp,
                    bottom = if (landscape) 40.dp else 84.dp,
                )
                .offset(shift.x, shift.y),
        ) {
            val wide = maxWidth > maxHeight * 1.25f
            Crossfade(settings.clockStyle, label = "clockStyle") { style ->
                FitToBox(Modifier.fillMaxSize(), fill = fillFor(style)) {
                    when (style) {
                        ClockStyle.DIGITAL -> DigitalClock(now, settings, accent, wide)
                        ClockStyle.ANALOG -> AnalogClock(now, settings, accent, wide)
                        ClockStyle.FLIP -> FlipClock(now, settings, accent, wide)
                        ClockStyle.MINIMAL -> MinimalClock(now, settings, accent, wide)
                        ClockStyle.ROUNDED -> RoundedClock(now, settings, accent, wide)
                        ClockStyle.SUNLIGHT -> SunlightClock(now, settings, accent, wide)
                        ClockStyle.RINGS -> RingsClock(now, settings, accent, wide)
                        ClockStyle.WORDS -> WordsClock(now, settings, accent, wide)
                        ClockStyle.WORLD -> WorldClock(now, settings, accent, wide)
                        ClockStyle.WIDGETS -> WidgetsClock(now, settings, accent, wide)
                        ClockStyle.MUSIC -> MusicClock(now, settings, accent, wide)
                    }
                }
            }
        }

        // Status indicators: Pomodoro, camera.
        Row(
            Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
                .offset(shift.x, shift.y),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Now playing on Spotify; tap to open the Music face.
            val playing = music as? MusicState.Playing
            if (playing != null && settings.showNowPlayingChip && settings.clockStyle != ClockStyle.MUSIC) {
                val t = playing.track
                StatusChip(
                    icon = if (t.isPlaying) Icons.Filled.MusicNote else Icons.Filled.Pause,
                    text = ellipsize(listOf(t.title, t.artists.substringBefore(",")).filter { it.isNotBlank() }.joinToString(" · "), 32),
                    onClick = {
                        SettingsRepository.update { it.copy(clockStyle = ClockStyle.MUSIC) }
                        onInteract()
                    },
                )
            }
            if (!pomodoro.untouched) {
                val rem = pomodoro.remainingMs(System.currentTimeMillis())
                val color = if (pomodoro.phase == Phase.WORK) accent else Color(0xFF81C784)
                StatusChip(
                    dotColor = color,
                    text = "${pomodoro.phase.label} ${PomodoroService.formatMs(rem)}" + if (pomodoro.running) "" else " ⏸",
                )
            }
            if (stream.running) {
                StatusChip(
                    dotColor = Color(0xFFFF5252),
                    text = if (stream.viewers > 0) "LIVE · ${stream.viewers}" else "CAM READY",
                )
            }
        }

        // Style picker strip, shown on tap. In landscape it sits at the bottom (the rail is on the left);
        // in portrait it sits at the top (the navigation bar is at the bottom).
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (landscape) Alignment.BottomCenter else Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = if (landscape) 88.dp else 8.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xD90E1116))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = settings.aodEnabled,
                    onClick = {
                        SettingsRepository.update { it.copy(aodEnabled = !it.aodEnabled) }
                        onInteract()
                    },
                    label = { Text("Always on") },
                    leadingIcon = { Icon(Icons.Filled.LightMode, null, Modifier.size(18.dp)) },
                )
                Box(
                    Modifier
                        .width(1.dp)
                        .height(24.dp)
                        .background(Color(0xFF2A303A))
                )
                ClockStyle.entries.forEach { style ->
                    FilterChip(
                        selected = style == settings.clockStyle,
                        onClick = {
                            SettingsRepository.update { it.copy(clockStyle = style) }
                            onInteract()
                        },
                        label = { Text(style.label) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusChip(
    text: String,
    dotColor: Color = Color.Transparent,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF14181F))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = Color(0xFFB0B6C0))
        } else {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color(0xFFB0B6C0), style = MaterialTheme.typography.labelLarge)
    }
}

/** How much of the clock area a face fills. Text-only faces get extra air, widget faces use more of the screen. */
private fun fillFor(style: ClockStyle): Float = when (style) {
    ClockStyle.MINIMAL, ClockStyle.WORDS -> 0.84f
    ClockStyle.SUNLIGHT -> 1.0f // its glow already has soft edges built in
    ClockStyle.ANALOG, ClockStyle.RINGS, ClockStyle.WIDGETS, ClockStyle.WORLD, ClockStyle.MUSIC -> 0.96f
    else -> 0.9f
}

private fun ellipsize(s: String, max: Int) = if (s.length <= max) s else s.take(max - 1).trimEnd() + "…"

private fun cycleStyle(delta: Int) {
    SettingsRepository.update {
        val all = ClockStyle.entries
        it.copy(clockStyle = all[(it.clockStyle.ordinal + delta).mod(all.size)])
    }
}

/** Moves the content a few dp each minute so static pixels do not burn in on OLED screens. */
private fun burnInOffset(now: LocalDateTime): DpOffset {
    val steps = listOf(0 to 0, 6 to 3, -4 to 6, -7 to -2, 3 to -6, 7 to 5, -2 to -7, 5 to -3)
    val (x, y) = steps[(now.hour * 60 + now.minute) % steps.size]
    return DpOffset(x.dp, y.dp)
}
