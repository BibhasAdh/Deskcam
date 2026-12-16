package com.homelab.deskcam.ui

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.homelab.deskcam.data.AppSettings
import com.homelab.deskcam.ui.camera.CameraScreen
import com.homelab.deskcam.ui.clock.ClockScreen
import com.homelab.deskcam.ui.pomodoro.PomodoroScreen
import com.homelab.deskcam.ui.settings.SettingsScreen
import kotlinx.coroutines.delay

enum class Tab(val label: String, val icon: ImageVector) {
    CLOCK("Clock", Icons.Filled.AccessTime),
    POMODORO("Focus", Icons.Filled.Timer),
    CAMERA("Camera", Icons.Filled.Videocam),
    SETTINGS("Settings", Icons.Filled.Settings),
}

private const val CHROME_HIDE_DELAY_MS = 5_000L
private val RailWidth = 80.dp // Material's minimum rail width

@Composable
fun AppScaffold(
    settings: AppSettings,
    requestedTab: Tab?,
    onRequestedTabConsumed: () -> Unit,
    onImmersiveChange: (Boolean) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.CLOCK) }
    var chromeVisible by remember { mutableStateOf(true) }
    var interactions by remember { mutableIntStateOf(0) }
    val onClock = tab == Tab.CLOCK
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            tab = requestedTab
            onRequestedTabConsumed()
        }
    }
    // On the clock, hide the navigation after a few seconds without input.
    LaunchedEffect(onClock, chromeVisible, interactions) {
        if (!onClock) {
            chromeVisible = true
        } else if (chromeVisible) {
            delay(CHROME_HIDE_DELAY_MS)
            chromeVisible = false
        }
    }
    // Landscape is the desk-clock mode: the system bars stay hidden (swipe from an edge to peek).
    LaunchedEffect(onClock, chromeVisible, landscape) {
        onImmersiveChange(landscape || (onClock && !chromeVisible))
    }

    val selectTab: (Tab) -> Unit = { tab = it; interactions++ }
    val clock: @Composable (Modifier) -> Unit = { m ->
        ClockScreen(
            settings = settings,
            controlsVisible = chromeVisible,
            onTap = { chromeVisible = !chromeVisible; interactions++ },
            onInteract = { interactions++ },
            modifier = m,
        )
    }

    if (landscape) {
        // Surface (not a bare Box) so text without an explicit colour gets the theme's light content
        // colour; otherwise it defaults to black and disappears on the black background.
        Surface(
            Modifier.fillMaxSize(),
            color = Color.Black,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) { Box(Modifier.fillMaxSize()) {
            if (onClock) {
                // Full-bleed clock; the rail floats over it and hides itself.
                clock(Modifier.fillMaxSize())
            } else {
                // The rail is RailWidth plus the cutout inset on its side, so the content clears both.
                val content = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = RailWidth)
                when (tab) {
                    Tab.POMODORO -> PomodoroScreen(settings, content)
                    Tab.CAMERA -> CameraScreen(settings, content)
                    Tab.SETTINGS -> SettingsScreen(settings, content)
                    Tab.CLOCK -> Unit
                }
            }
            AnimatedVisibility(
                visible = chromeVisible,
                enter = slideInHorizontally { -it } + fadeIn(),
                exit = slideOutHorizontally { -it } + fadeOut(),
            ) {
                // No fixed width: the rail grows by the punch-hole inset (e.g. Redmi Note 9 Pro in
                // landscape) instead of pushing its items out of its own bounds.
                NavigationRail(
                    modifier = Modifier.fillMaxHeight(),
                    containerColor = if (onClock) Color(0xD90E1116) else Color(0xFF0B0E12),
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
                ) {
                    androidx.compose.foundation.layout.Column(
                        Modifier.fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(4.dp, androidx.compose.ui.Alignment.CenterVertically),
                    ) {
                        Tab.entries.forEach { t ->
                            NavigationRailItem(
                                selected = tab == t,
                                onClick = { selectTab(t) },
                                icon = { Icon(t.icon, contentDescription = t.label) },
                                label = { Text(t.label) },
                                alwaysShowLabel = false,
                            )
                        }
                    }
                }
            }
        } }
    } else {
        Scaffold(
            containerColor = Color.Black,
            bottomBar = {
                AnimatedVisibility(
                    visible = chromeVisible,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    NavigationBar {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { selectTab(t) },
                                icon = { Icon(t.icon, contentDescription = null) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            when (tab) {
                Tab.CLOCK -> clock(Modifier.fillMaxSize()) // full-bleed; the bar floats over it
                Tab.POMODORO -> PomodoroScreen(settings, Modifier.fillMaxSize().padding(padding))
                Tab.CAMERA -> CameraScreen(settings, Modifier.fillMaxSize().padding(padding))
                Tab.SETTINGS -> SettingsScreen(settings, Modifier.fillMaxSize().padding(padding))
            }
        }
    }
}
