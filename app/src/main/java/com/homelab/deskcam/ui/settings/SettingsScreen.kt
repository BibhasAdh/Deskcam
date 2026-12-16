package com.homelab.deskcam.ui.settings

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.homelab.deskcam.data.AppSettings
import com.homelab.deskcam.data.ClockStyle
import com.homelab.deskcam.data.OrientationMode
import com.homelab.deskcam.data.SettingsRepository
import com.homelab.deskcam.ui.common.ChipRow
import com.homelab.deskcam.ui.common.SectionHeader
import com.homelab.deskcam.ui.common.SliderRow
import com.homelab.deskcam.ui.common.SwitchRow
import com.homelab.deskcam.ui.theme.AccentColors
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homelab.deskcam.data.MusicSource
import com.homelab.deskcam.music.PcLinkServer
import com.homelab.deskcam.ui.common.rememberNowMillis
import com.homelab.deskcam.util.NetworkUtils
import androidx.compose.ui.text.font.FontFamily
import com.homelab.deskcam.music.MusicState
import com.homelab.deskcam.music.NowPlayingController
import com.homelab.deskcam.music.SpotifyAuth

@Composable
fun SettingsScreen(settings: AppSettings, modifier: Modifier = Modifier) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (landscape) {
        // Two independent columns so nothing is hidden far down a single long list.
        Row(modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
            ) {
                DisplaySection(settings)
                ClockSection(settings)
                MusicSection(settings)
                Spacer(Modifier.height(24.dp))
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
            ) {
                CameraSection(settings)
                PomodoroSection(settings)
                Spacer(Modifier.height(24.dp))
            }
        }
    } else {
        Column(
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            DisplaySection(settings)
            ClockSection(settings)
            MusicSection(settings)
            CameraSection(settings)
            PomodoroSection(settings)
            Spacer(Modifier.height(32.dp))
        }
    }
}

private val update = SettingsRepository::update

@Composable
private fun ColumnScope.DisplaySection(settings: AppSettings) {
    SectionHeader("Display")
    SwitchRow(
        "Always-on display",
        settings.aodEnabled,
        "Keep the screen on and show over the lock screen while DeskCam is open",
    ) { v -> update { it.copy(aodEnabled = v) } }
    ChipRow("Orientation", OrientationMode.entries, settings.orientation, { it.label }) { v ->
        update { it.copy(orientation = v) }
    }
    SwitchRow("Burn-in protection", settings.burnInShift, "Shift the clock slightly every minute (OLED)") { v ->
        update { it.copy(burnInShift = v) }
    }
    SwitchRow("Dim at night", settings.dimAtNight, "Minimum brightness from 22:00 to 07:00") { v ->
        update { it.copy(dimAtNight = v) }
    }
    if (settings.dimAtNight) {
        SwitchRow(
            "Do not dim for night mode when connected to PC",
            settings.noDimWhenPcConnected,
            "Stay bright while the PC script is linked or a PC is connected over USB",
        ) { v -> update { it.copy(noDimWhenPcConnected = v) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.ClockSection(settings: AppSettings) {
    SectionHeader("Clock")
    ChipRow("Style", ClockStyle.entries, settings.clockStyle, { it.label }) { v -> update { it.copy(clockStyle = v) } }
    SwitchRow("24-hour time", settings.use24h) { v -> update { it.copy(use24h = v) } }
    SwitchRow("Show seconds", settings.showSeconds) { v -> update { it.copy(showSeconds = v) } }
    SwitchRow("Show date", settings.showDate) { v -> update { it.copy(showDate = v) } }
    Text("Accent colour", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(4.dp))
    FlowRow(
        Modifier.padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AccentColors.forEachIndexed { i, c ->
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(c)
                    .border(3.dp, if (i == settings.accentIndex) Color.White else Color.Transparent, CircleShape)
                    .clickable { update { it.copy(accentIndex = i) } }
            )
        }
    }
}

@Composable
private fun ColumnScope.CameraSection(settings: AppSettings) {
    SectionHeader("Camera sharing")
    SliderRow("JPEG quality", settings.jpegQuality, 30..95, step = 5) { v -> update { it.copy(jpegQuality = v) } }
    ChipRow("Extra rotation", listOf(0, 90, 180, 270), settings.extraRotation, { "$it°" }) { v ->
        update { it.copy(extraRotation = v) }
    }
    Text(
        "Use extra rotation if the picture is sideways, e.g. with auto-rotate off on a stand.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
    PortField(settings.port)
}

@Composable
private fun ColumnScope.PomodoroSection(settings: AppSettings) {
    SectionHeader("Pomodoro")
    SliderRow("Focus", settings.workMin, 5..90, step = 5, format = { "$it min" }) { v -> update { it.copy(workMin = v) } }
    SliderRow("Short break", settings.shortBreakMin, 1..30, format = { "$it min" }) { v -> update { it.copy(shortBreakMin = v) } }
    SliderRow("Long break", settings.longBreakMin, 5..60, step = 5, format = { "$it min" }) { v -> update { it.copy(longBreakMin = v) } }
    SliderRow("Sessions before long break", settings.sessionsBeforeLong, 2..8) { v -> update { it.copy(sessionsBeforeLong = v) } }
    SwitchRow("Auto-start next phase", settings.autoStartNext) { v -> update { it.copy(autoStartNext = v) } }
    SwitchRow("Sound & vibration", settings.pomodoroSound, "Chime when a session or break ends") { v ->
        update { it.copy(pomodoroSound = v) }
    }
}

@Composable
private fun ColumnScope.MusicSection(settings: AppSettings) {
    SectionHeader("Music")
    ChipRow("Now playing from", MusicSource.entries, settings.musicSource, { it.label }) { v ->
        update { it.copy(musicSource = v) }
    }
    when (settings.musicSource) {
        MusicSource.PC -> PcMusicSettings(settings)
        MusicSource.SPOTIFY -> SpotifyMusicSettings(settings)
    }
    val music by NowPlayingController.state.collectAsStateWithLifecycle()
    (music as? MusicState.Problem)?.let { problem ->
        Text(
            problem.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }
    SwitchRow("Now-playing chip on clock", settings.showNowPlayingChip, "Tap it to open the Music face") { v ->
        update { it.copy(showNowPlayingChip = v) }
    }
    SwitchRow("Word-by-word lyrics", settings.wordLyrics, "Fills each word as it's sung") { v ->
        update { it.copy(wordLyrics = v) }
    }
    SwitchRow("Animated album covers", settings.motionArtwork, "Apple Music's moving artwork, for albums that have it") { v ->
        update { it.copy(motionArtwork = v) }
    }
    SwitchRow("Moving background", settings.musicBackground, "Slowly moving colours from the album art") { v ->
        update { it.copy(musicBackground = v) }
    }
}

@Composable
private fun ColumnScope.PcMusicSettings(settings: AppSettings) {
    val clipboard = LocalClipboardManager.current
    val command = "powershell -ExecutionPolicy Bypass -File deskcam-nowplaying.ps1 -Key ${settings.pcKey}"
    val lastSeen by NowPlayingController.pcLastSeen.collectAsStateWithLifecycle()
    val now = rememberNowMillis(1000)
    Text(
        "Shows what's playing on your Windows PC (Spotify, browsers, most media apps) with synced lyrics from LRCLIB. " +
            "Run the script pc\\deskcam-nowplaying.ps1 from the DeskCam folder on your PC. " +
            "It finds the phone on your Wi‑Fi by itself, even if the phone's IP address changes:",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            command,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { clipboard.setText(AnnotatedString(command)) }) {
            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy command")
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ago = (now - lastSeen) / 1000
        val linked = lastSeen > 0 && ago < 15
        Text(
            when {
                linked -> "PC connected"
                lastSeen > 0 -> "PC last seen ${ago}s ago"
                else -> "Waiting for the PC…"
            },
            style = MaterialTheme.typography.bodyLarge,
            color = if (linked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text("Key ${settings.pcKey}", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.size(8.dp))
        OutlinedButton(onClick = { update { it.copy(pcKey = SettingsRepository.newPairingKey()) } }) { Text("New key") }
    }
}

@Composable
private fun ColumnScope.SpotifyMusicSettings(settings: AppSettings) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val connected by SpotifyAuth.connected.collectAsStateWithLifecycle()
    Text(
        "Shows the song your Spotify account is playing on any device, with synced lyrics from LRCLIB. " +
            "Create an app at developer.spotify.com (Dashboard → Create app → Web API), add the redirect URI below, " +
            "then paste its Client ID here.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Redirect URI: ${SpotifyAuth.REDIRECT_URI}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { clipboard.setText(AnnotatedString(SpotifyAuth.REDIRECT_URI)) }) {
            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy redirect URI")
        }
    }
    var clientId by remember(settings.spotifyClientId) { mutableStateOf(settings.spotifyClientId) }
    OutlinedTextField(
        value = clientId,
        onValueChange = { v ->
            clientId = v.trim().filter(Char::isLetterOrDigit).take(64)
            SettingsRepository.update { it.copy(spotifyClientId = clientId) }
        },
        label = { Text("Spotify Client ID") },
        singleLine = true,
        enabled = !connected,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (connected) "Connected" else "Not connected",
            style = MaterialTheme.typography.bodyLarge,
            color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (connected) {
            OutlinedButton(onClick = { SpotifyAuth.signOut() }) { Text("Disconnect") }
        } else {
            Button(
                enabled = clientId.length >= 16,
                onClick = {
                    val url = SpotifyAuth.beginLogin() ?: return@Button
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        .onFailure { Toast.makeText(context, "No browser found to sign in", Toast.LENGTH_LONG).show() }
                },
            ) { Text("Connect Spotify") }
        }
    }
}

@Composable
private fun PortField(port: Int) {
    var text by remember(port) { mutableStateOf(port.toString()) }
    val valid = text.toIntOrNull()?.let { it in 1024..65535 } == true
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter(Char::isDigit).take(5)
            text.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { p -> SettingsRepository.update { it.copy(port = p) } }
        },
        label = { Text("HTTP port") },
        supportingText = { Text(if (valid) "Applies the next time sharing starts" else "Enter a port from 1024 to 65535") },
        isError = !valid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    )
}
