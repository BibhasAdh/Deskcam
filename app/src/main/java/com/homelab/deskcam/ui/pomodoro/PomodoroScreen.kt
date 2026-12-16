package com.homelab.deskcam.ui.pomodoro

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homelab.deskcam.data.AppSettings
import com.homelab.deskcam.pomodoro.Phase
import com.homelab.deskcam.pomodoro.PomodoroController
import com.homelab.deskcam.pomodoro.PomodoroService
import com.homelab.deskcam.pomodoro.PomodoroState
import com.homelab.deskcam.ui.common.bigDigitStyle
import com.homelab.deskcam.ui.common.rememberNowMillis

private val BreakColor = Color(0xFF81C784)

@Composable
fun PomodoroScreen(settings: AppSettings, modifier: Modifier = Modifier) {
    val state by PomodoroController.state.collectAsStateWithLifecycle()
    val now = rememberNowMillis(200)
    val color = if (state.phase == Phase.WORK) MaterialTheme.colorScheme.primary else BreakColor
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Box(modifier.background(Color.Black).padding(16.dp), contentAlignment = Alignment.Center) {
        if (landscape) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ring(state, now, color, Modifier.fillMaxHeight(0.95f))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SessionInfo(state, settings, color)
                    Spacer(Modifier.height(24.dp))
                    Controls(state, color)
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                SessionInfo(state, settings, color)
                Ring(state, now, color, Modifier.weight(1f, fill = false).padding(16.dp))
                Controls(state, color)
            }
        }
    }
}

@Composable
private fun Ring(state: PomodoroState, now: Long, color: Color, modifier: Modifier) {
    BoxWithConstraints(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        val progress = state.progress(now)
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.045f
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(Color(0xFF1C2129), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(color, -90f, 360f * (1f - progress), false, Offset(inset, inset), arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round))
        }
        val fontSize = with(LocalDensity.current) { (maxWidth * 0.22f).toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(PomodoroService.formatMs(state.remainingMs(now)), style = bigDigitStyle(fontSize, FontWeight.Light), color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(state.phase.label.uppercase(), color = color, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun SessionInfo(state: PomodoroState, settings: AppSettings, color: Color) {
    val n = settings.sessionsBeforeLong.coerceAtLeast(1)
    val doneInCycle = state.completedWork % n
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(n) { i ->
                val filled = i < doneInCycle || (state.completedWork > 0 && doneInCycle == 0 && state.phase == Phase.LONG_BREAK)
                Box(
                    Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (filled) color else Color(0xFF2A303A))
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "${state.completedWork} focus session${if (state.completedWork == 1) "" else "s"} completed",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Controls(state: PomodoroState, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        FilledTonalIconButton(onClick = { PomodoroController.reset() }, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.Refresh, "Reset")
        }
        FilledIconButton(
            onClick = { PomodoroController.toggle() },
            modifier = Modifier.size(80.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = color),
        ) {
            Icon(
                if (state.running) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                if (state.running) "Pause" else "Start",
                Modifier.size(40.dp),
            )
        }
        FilledTonalIconButton(onClick = { PomodoroController.skip() }, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.SkipNext, "Skip")
        }
    }
}
