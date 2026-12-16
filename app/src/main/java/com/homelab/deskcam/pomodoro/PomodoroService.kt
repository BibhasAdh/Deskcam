package com.homelab.deskcam.pomodoro

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.homelab.deskcam.DeskCamApp
import com.homelab.deskcam.MainActivity
import com.homelab.deskcam.R
import com.homelab.deskcam.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps the Pomodoro countdown going while the app is in the background. It shows the countdown in
 * an ongoing notification and plays a chime when a phase ends. It stops itself when the timer
 * is no longer running.
 */
class PomodoroService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loop: Job? = null
    private var inForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> PomodoroController.pause()
            ACTION_RESUME -> PomodoroController.start()
            ACTION_SKIP -> PomodoroController.skip()
        }
        goForeground()
        if (loop?.isActive != true) loop = scope.launch { runLoop() }
        return START_STICKY
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ONGOING, buildOngoing(), type)
            inForeground = true
        } catch (e: Exception) {
            Log.w(TAG, "Could not enter foreground", e)
        }
    }

    private suspend fun runLoop() {
        val nm = getSystemService(NotificationManager::class.java)
        while (scope.isActive) {
            val finished = PomodoroController.tick()
            if (finished != null) onPhaseFinished(finished)
            val s = PomodoroController.state.value
            if (!s.running) {
                // Paused, or finished with auto-start off: nothing left to count down.
                stopForegroundCompat()
                stopSelf()
                return
            }
            nm.notify(NOTIF_ONGOING, buildOngoing())
            // Wake up just after the next whole second of the countdown.
            val rem = s.remainingMs(System.currentTimeMillis())
            delay((rem % 1000).let { if (it == 0L) 1000L else it } + 5)
        }
    }

    private fun onPhaseFinished(phase: Phase) {
        val next = PomodoroController.state.value
        val title = when (phase) {
            Phase.WORK -> "Focus session complete"
            else -> "Break is over"
        }
        val text = if (next.running) "${next.phase.label} started" else "Tap to start: ${next.phase.label}"
        val n = NotificationCompat.Builder(this, DeskCamApp.CHANNEL_POMODORO_ALERT)
            .setSmallIcon(R.drawable.ic_stat_deskcam)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ALERT, n)
        if (SettingsRepository.settings.value.pomodoroSound) chime()
    }

    private fun chime() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(this, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                play()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Chime failed", e)
        }
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 200, 300, 200, 500), -1))
    }

    private fun buildOngoing(): android.app.Notification {
        val s = PomodoroController.state.value
        val now = System.currentTimeMillis()
        val rem = s.remainingMs(now)
        val builder = NotificationCompat.Builder(this, DeskCamApp.CHANNEL_POMODORO)
            .setSmallIcon(R.drawable.ic_stat_deskcam)
            .setContentTitle("${s.phase.label} · ${formatMs(rem)}")
            .setContentText(if (s.running) "Pomodoro running" else "Paused")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openAppIntent())
            .setProgress(1000, (s.progress(now) * 1000).toInt(), false)
        if (s.running) {
            builder.addAction(0, "Pause", serviceIntent(ACTION_PAUSE, 1))
        } else {
            builder.addAction(0, "Resume", serviceIntent(ACTION_RESUME, 2))
        }
        builder.addAction(0, "Skip", serviceIntent(ACTION_SKIP, 3))
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_TAB, "pomodoro")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun serviceIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code,
        Intent(this, PomodoroService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun stopForegroundCompat() {
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PomodoroService"
        private const val NOTIF_ONGOING = 2001
        private const val NOTIF_ALERT = 2002
        const val ACTION_PAUSE = "com.homelab.deskcam.pomodoro.PAUSE"
        const val ACTION_RESUME = "com.homelab.deskcam.pomodoro.RESUME"
        const val ACTION_SKIP = "com.homelab.deskcam.pomodoro.SKIP"

        fun ensureRunning(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, PomodoroService::class.java))
            } catch (e: Exception) {
                // E.g. starting a foreground service from the background is not allowed on Android 12+.
                Log.w(TAG, "Could not start Pomodoro service", e)
            }
        }

        fun formatMs(ms: Long): String {
            val totalSec = (ms + 999) / 1000 // round up, so 00:00 shows only at the very end
            return "%02d:%02d".format(totalSec / 60, totalSec % 60)
        }
    }
}
