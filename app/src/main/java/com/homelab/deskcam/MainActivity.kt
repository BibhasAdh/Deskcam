package com.homelab.deskcam

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.widget.Toast
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.homelab.deskcam.data.OrientationMode
import com.homelab.deskcam.data.SettingsRepository
import com.homelab.deskcam.music.NowPlayingController
import com.homelab.deskcam.music.SpotifyAuth
import kotlinx.coroutines.launch
import com.homelab.deskcam.ui.AppScaffold
import com.homelab.deskcam.ui.Tab
import com.homelab.deskcam.ui.theme.DeskCamTheme
import com.homelab.deskcam.ui.theme.accentFor
import kotlinx.coroutines.delay
import java.time.LocalTime

class MainActivity : ComponentActivity() {

    private val requestedTab = mutableStateOf<Tab?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val settings by SettingsRepository.settings.collectAsStateWithLifecycle()

            // Always-on display: keep the screen awake and show over the lock screen while the app is open.
            LaunchedEffect(settings.aodEnabled) { applyAlwaysOn(settings.aodEnabled) }

            // Landscape-first desk clock: either landscape direction, or follow the sensor.
            LaunchedEffect(settings.orientation) {
                requestedOrientation = when (settings.orientation) {
                    OrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    OrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                }
            }

            // Night dimming: lower the brightness between 22:00 and 07:00,
            // optionally not while a PC is connected.
            LaunchedEffect(settings.dimAtNight, settings.noDimWhenPcConnected) {
                while (true) {
                    val hour = LocalTime.now().hour
                    val night = settings.dimAtNight && (hour >= 22 || hour < 7) &&
                        !(settings.noDimWhenPcConnected && isPcConnected())
                    val brightness = if (night) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    if (window.attributes.screenBrightness != brightness) {
                        window.attributes = window.attributes.apply { screenBrightness = brightness }
                    }
                    delay(10_000)
                }
            }

            DeskCamTheme(accent = accentFor(settings.accentIndex)) {
                AppScaffold(
                    settings = settings,
                    requestedTab = requestedTab.value,
                    onRequestedTabConsumed = { requestedTab.value = null },
                    onImmersiveChange = ::applyImmersive,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        NowPlayingController.start() // poll Spotify only while DeskCam is visible
    }

    override fun onStop() {
        NowPlayingController.stop()
        super.onStop()
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data
        if (data?.scheme == "deskcam" && data.host == "spotify-callback") {
            intent.data = null // handle the login callback only once
            lifecycleScope.launch {
                val error = SpotifyAuth.handleCallback(data)
                Toast.makeText(this@MainActivity, error ?: "Spotify connected", Toast.LENGTH_LONG).show()
                if (error == null) NowPlayingController.poke()
            }
        }
        requestedTab.value = when (intent?.getStringExtra(EXTRA_TAB)) {
            "camera" -> Tab.CAMERA
            "pomodoro" -> Tab.POMODORO
            else -> requestedTab.value
        }
    }

    private fun applyAlwaysOn(enabled: Boolean) {
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(enabled)
        } else {
            @Suppress("DEPRECATION")
            if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    /**
     * True when the PC now-playing script has checked in recently, or a computer has
     * set up a USB data connection (charging alone from a wall adapter doesn't count).
     */
    private fun isPcConnected(): Boolean {
        val lastSeen = NowPlayingController.pcLastSeen.value
        if (lastSeen > 0 && System.currentTimeMillis() - lastSeen < 30_000) return true
        val usb = runCatching {
            ContextCompat.registerReceiver(
                this, null, IntentFilter("android.hardware.usb.action.USB_STATE"), ContextCompat.RECEIVER_EXPORTED,
            )
        }.getOrNull()
        return usb?.getBooleanExtra("configured", false) == true
    }

    private fun applyImmersive(immersive: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (immersive) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
    }

    companion object {
        const val EXTRA_TAB = "tab"
    }
}
