package com.homelab.deskcam.stream

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Surface
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.homelab.deskcam.DeskCamApp
import com.homelab.deskcam.MainActivity
import com.homelab.deskcam.R
import com.homelab.deskcam.data.SettingsRepository
import com.homelab.deskcam.util.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Foreground service (type "camera") that captures frames with Camera2, encodes them as JPEG and
 * serves them as an MJPEG stream over HTTP on the local network.
 */
class CameraStreamService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var cameraThread: HandlerThread
    private lateinit var cameraHandler: Handler
    private lateinit var cameraManager: CameraManager

    private var server: MjpegServer? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var current: CameraOption? = null
    private val encoder = FrameEncoder()

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    @Volatile private var demand = false
    private var lastFrameAt = 0L
    private var fpsWindowStart = 0L
    private var fpsFrames = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cameraManager = getSystemService(CameraManager::class.java)
        cameraThread = HandlerThread("DeskCamCamera").also { it.start() }
        cameraHandler = Handler(cameraThread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            stopSelf()
            return START_NOT_STICKY
        }
        if (server != null) return START_NOT_STICKY // already streaming

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            fail("Camera permission not granted")
            return START_NOT_STICKY
        }

        val settings = SettingsRepository.settings.value
        val ip = NetworkUtils.localIpv4()
        val url = if (ip != null) "http://$ip:${settings.port}" else null

        try {
            val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(url), type)
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            fail("Could not start streaming in the foreground: ${e.message}")
            return START_NOT_STICKY
        }

        val srv = MjpegServer(StreamHub.frames, settings.port)
        try {
            srv.start()
        } catch (e: IOException) {
            fail("Port ${settings.port} is unavailable (${e.message}). Choose another port in Settings.")
            return START_NOT_STICKY
        }
        server = srv
        acquireLocks()

        StreamHub.status.value = StreamStatus(
            running = true,
            url = url,
            error = if (ip == null) "No Wi-Fi address found. Connect the phone to the same Wi-Fi as your PC." else null,
        )

        // Encode frames only while there is a viewer: a PC client or the in-app preview.
        scope.launch {
            combine(srv.viewers, StreamHub.previewWatchers) { v, p -> v to p }.collect { (v, p) ->
                demand = v + p > 0
                StreamHub.status.update { it.copy(viewers = v) }
            }
        }
        // Reopen the camera when a different camera or resolution is picked.
        scope.launch {
            SettingsRepository.settings
                .map { it.cameraId to it.resolution }
                .distinctUntilChanged()
                .drop(1)
                .collect { cameraHandler.post { closeCamera(); openCamera() } }
        }

        cameraHandler.post { openCamera() }
        return START_NOT_STICKY
    }

    // ---- Camera (all of these run on cameraThread) ----

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        val s = SettingsRepository.settings.value
        val catalog = CameraCatalog(this)
        val opt = catalog.resolve(s.cameraId)
        if (opt == null) {
            postError("No usable camera found on this device")
            return
        }
        val size = try {
            catalog.chooseSize(opt.id, s.resolution)
        } catch (e: Exception) {
            postError("Camera ${opt.label} is unavailable: ${e.message}")
            return
        }
        current = opt
        val r = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3)
        r.setOnImageAvailableListener({ onImage(it) }, cameraHandler)
        reader = r
        StreamHub.status.update {
            it.copy(cameraId = opt.id, cameraLabel = opt.label, frameSize = "${size.width}×${size.height}", error = null)
        }
        try {
            cameraManager.openCamera(opt.id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    device = camera
                    createSession(camera, opt)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (device === camera) device = null
                    postError("Camera disconnected. Another app may be using it.")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (device === camera) device = null
                    postError("Camera error ($error). Another app may be using it.")
                }
            }, cameraHandler)
        } catch (e: Exception) {
            postError("Could not open camera: ${e.message}")
        }
    }

    private fun createSession(camera: CameraDevice, opt: CameraOption) {
        val surface = reader?.surface ?: return
        try {
            @Suppress("DEPRECATION")
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (device !== camera) {
                        s.close(); return
                    }
                    session = s
                    try {
                        val chars = cameraManager.getCameraCharacteristics(opt.id)
                        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                            addTarget(surface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            if (CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO in afModes) {
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                            }
                        }
                        s.setRepeatingRequest(req.build(), null, cameraHandler)
                    } catch (e: Exception) {
                        postError("Could not start the camera: ${e.message}")
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    postError("Camera configuration failed")
                }
            }, cameraHandler)
        } catch (e: Exception) {
            postError("Could not start the camera: ${e.message}")
        }
    }

    private fun closeCamera() {
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        session = null
        device = null
        reader = null
        current = null
    }

    private fun onImage(r: ImageReader) {
        val image = try {
            r.acquireLatestImage()
        } catch (e: IllegalStateException) {
            null
        } ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (!demand) {
                if (StreamHub.status.value.fps != 0f) StreamHub.status.update { it.copy(fps = 0f) }
                return
            }
            if (now - lastFrameAt < MIN_FRAME_INTERVAL_MS) return
            lastFrameAt = now
            val opt = current ?: return
            val s = SettingsRepository.settings.value
            val rotation = (frameRotation(opt) + s.extraRotation) % 360
            StreamHub.frames.value = encoder.encode(image, rotation, s.mirror, s.jpegQuality)

            fpsFrames++
            if (now - fpsWindowStart >= 1000) {
                val fps = fpsFrames * 1000f / (now - fpsWindowStart).coerceAtLeast(1)
                StreamHub.status.update { it.copy(fps = fps) }
                fpsWindowStart = now
                fpsFrames = 0
            }
        } catch (e: Exception) {
            Log.w(TAG, "Frame encode failed", e)
        } finally {
            image.close()
        }
    }

    /** Clockwise rotation that makes the raw sensor image upright for the current screen rotation. */
    private fun frameRotation(opt: CameraOption): Int {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val displayDeg = when (display?.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (opt.isFront) (opt.sensorOrientation + displayDeg) % 360
        else (opt.sensorOrientation - displayDeg + 360) % 360
    }

    // ---- Lifecycle helpers ----

    private fun postError(message: String) {
        Log.w(TAG, message)
        StreamHub.status.update { it.copy(error = message, fps = 0f) }
    }

    private fun fail(message: String) {
        Log.w(TAG, message)
        shutdown()
        StreamHub.status.value = StreamStatus(running = false, error = message)
        stopSelf()
    }

    private fun shutdown() {
        server?.stop()
        server = null
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        demand = false
        if (::cameraHandler.isInitialized) cameraHandler.post { closeCamera() }
        releaseLocks()
        StreamHub.frames.value = null
        StreamHub.status.value = StreamStatus()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DeskCam:stream").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L)
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = wm.createWifiLock(mode, "DeskCam:stream").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wakeLock = null
        wifiLock = null
    }

    private fun buildNotification(url: String?): Notification {
        val open = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_TAB, "camera")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 11,
            Intent(this, CameraStreamService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, DeskCamApp.CHANNEL_STREAM)
            .setSmallIcon(R.drawable.ic_stat_deskcam)
            .setContentTitle("Sharing camera with your PC")
            .setContentText(url?.let { "$it/stream" } ?: "Not connected to Wi-Fi")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        shutdown()
        scope.cancel()
        cameraThread.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "CameraStreamService"
        private const val NOTIF_ID = 1001
        private const val MIN_FRAME_INTERVAL_MS = 30L // about 30 fps at most
        const val ACTION_STOP = "com.homelab.deskcam.stream.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, CameraStreamService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CameraStreamService::class.java))
        }
    }
}
