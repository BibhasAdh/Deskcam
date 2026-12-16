package com.homelab.deskcam.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalConfiguration
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homelab.deskcam.data.AppSettings
import com.homelab.deskcam.data.SettingsRepository
import com.homelab.deskcam.data.StreamResolution
import com.homelab.deskcam.stream.CameraCatalog
import com.homelab.deskcam.stream.CameraStreamService
import com.homelab.deskcam.stream.StreamHub
import com.homelab.deskcam.ui.common.ChipRow
import com.homelab.deskcam.ui.common.SectionHeader
import com.homelab.deskcam.ui.common.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

@Composable
fun CameraScreen(settings: AppSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val status by StreamHub.status.collectAsStateWithLifecycle()
    val catalog = remember { CameraCatalog(context) }
    val cameras = remember { catalog.list() }
    val selected = remember(settings.cameraId, cameras) { catalog.resolve(settings.cameraId, cameras) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) CameraStreamService.start(context)
        else Toast.makeText(context, "Camera permission is needed to share the camera", Toast.LENGTH_LONG).show()
    }
    fun startStream() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            CameraStreamService.start(context)
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // While this screen is visible and streaming, request frames for the in-app preview.
    DisposableEffect(status.running) {
        val watching = status.running
        if (watching) StreamHub.previewWatchers.value += 1
        onDispose { if (watching) StreamHub.previewWatchers.value = (StreamHub.previewWatchers.value - 1).coerceAtLeast(0) }
    }
    val preview by produceState<ImageBitmap?>(null, status.running) {
        if (!status.running) {
            value = null
            return@produceState
        }
        StreamHub.frames.collectLatest { bytes ->
            if (bytes != null) {
                value = withContext(Dispatchers.Default) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
                delay(66) // the preview is capped at about 15 fps to save battery
            }
        }
    }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Left pane in landscape: preview, start/stop, connection details.
    val primary: @Composable ColumnScope.() -> Unit = {
        // Preview
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = if (landscape) 220.dp else 360.dp)
                .aspectRatio(preview?.let { it.width.toFloat() / it.height } ?: (16f / 9f), matchHeightConstraintsFirst = true)
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0E1116)),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = preview
            if (bmp != null) {
                Image(bmp, "Camera preview", Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
            } else {
                Text(
                    if (status.running) "Starting camera…" else "Preview appears while sharing",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        if (status.running) {
            Button(
                onClick = { CameraStreamService.stop(context) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252)),
            ) {
                Icon(Icons.Filled.Stop, null)
                Spacer(Modifier.width(8.dp))
                Text("Stop sharing")
            }
        } else {
            Button(onClick = { startStream() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Icon(Icons.Filled.Videocam, null)
                Spacer(Modifier.width(8.dp))
                Text("Share camera with PC")
            }
        }

        status.error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Color(0xFFFF8A80), style = MaterialTheme.typography.bodyMedium)
        }

        if (status.running) {
            Spacer(Modifier.height(12.dp))
            ConnectionCard(status.url, settings.port, status.viewers, status.fps, status.frameSize, status.cameraLabel)
        }
    }

    // Right pane in landscape: camera choice, video options, setup guide.
    val options: @Composable ColumnScope.() -> Unit = {
        SectionHeader("Camera")
        if (cameras.isEmpty()) {
            Text("No cameras found", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        cameras.forEach { cam ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { SettingsRepository.update { it.copy(cameraId = cam.id) } }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected?.id == cam.id, onClick = { SettingsRepository.update { it.copy(cameraId = cam.id) } })
                Text(cam.label)
            }
        }

        SectionHeader("Video")
        ChipRow("Resolution", StreamResolution.entries, settings.resolution, { it.label }) { r ->
            SettingsRepository.update { it.copy(resolution = r) }
        }
        SwitchRow("Mirror image", settings.mirror, "Flip horizontally (like a selfie preview)") { m ->
            SettingsRepository.update { it.copy(mirror = m) }
        }
        Text(
            "Quality, rotation and port are in Settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(4.dp),
        )

        SectionHeader("Use it as a webcam on your PC")
        HowToCard()
        Spacer(Modifier.height(24.dp))
    }

    if (landscape) {
        Row(modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 16.dp),
                content = primary,
            )
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                content = options,
            )
        }
    } else {
        Column(
            modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            primary()
            options()
        }
    }
}

@Composable
private fun ConnectionCard(url: String?, port: Int, viewers: Int, fps: Float, frameSize: String?, cameraLabel: String?) {
    val clipboard = LocalClipboardManager.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (url != null) {
                Text("On your PC (same Wi-Fi):", style = MaterialTheme.typography.bodyMedium)
                UrlRow("Browser", url, clipboard::setText)
                UrlRow("OBS Browser source", "$url/obs", clipboard::setText)
                UrlRow("Raw MJPEG (VLC etc.)", "$url/stream", clipboard::setText)
            } else {
                Text("No Wi-Fi address (port $port). Connect to Wi-Fi or turn on the hotspot.")
            }
            val details = listOfNotNull(
                cameraLabel,
                frameSize,
                "%.0f fps".format(fps),
                "$viewers viewer${if (viewers == 1) "" else "s"}",
            ).joinToString("  ·  ")
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun UrlRow(label: String, value: String, copy: (AnnotatedString) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f)) {
            Column {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyLarge)
            }
        }
        IconButton(onClick = { copy(AnnotatedString(value)) }) {
            Icon(Icons.Filled.ContentCopy, "Copy $label URL", Modifier.size(20.dp))
        }
    }
}

@Composable
private fun HowToCard() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "1. Put the phone and PC on the same Wi-Fi and tap “Share camera with PC”.",
                "2. Quick check: open the URL above in a browser on your PC.",
                "3. In OBS Studio: Sources → + → Browser. Set URL to the /obs address above, and Width/Height to the stream resolution (e.g. 1280 × 720).",
                "4. Click “Start Virtual Camera” in OBS, then choose “OBS Virtual Camera” as the webcam in Zoom, Teams, Meet or Discord.",
                "Don't use OBS's Media Source: it buffers MJPEG and gets more and more delayed.",
            ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
