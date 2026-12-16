package com.homelab.deskcam

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.homelab.deskcam.data.SettingsRepository
import com.homelab.deskcam.music.SpotifyAuth
import com.homelab.deskcam.pomodoro.PomodoroController

class DeskCamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsRepository.init(this)
        PomodoroController.init(this)
        SpotifyAuth.init(this)
        com.homelab.deskcam.music.MotionArtwork.init(this)
        com.homelab.deskcam.music.NowPlayingController.init(this)
        createChannels()
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_STREAM, "Camera streaming", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Shown while the camera is shared with your PC" },
                NotificationChannel(CHANNEL_POMODORO, "Pomodoro timer", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Ongoing Pomodoro countdown" },
                NotificationChannel(CHANNEL_POMODORO_ALERT, "Pomodoro alerts", NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        description = "Shown when a focus session or break ends"
                        setSound(null, null) // the app plays its own chime (can be turned off in Settings)
                    },
            )
        )
    }

    companion object {
        const val CHANNEL_STREAM = "stream"
        const val CHANNEL_POMODORO = "pomodoro"
        const val CHANNEL_POMODORO_ALERT = "pomodoro_alert"
    }
}
