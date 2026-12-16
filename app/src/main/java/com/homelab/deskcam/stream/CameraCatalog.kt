package com.homelab.deskcam.stream

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import android.util.Size
import com.homelab.deskcam.data.StreamResolution
import kotlin.math.abs

data class CameraOption(
    val id: String,
    val label: String,
    val facing: Int,
    val sensorOrientation: Int,
) {
    val isFront: Boolean get() = facing == CameraCharacteristics.LENS_FACING_FRONT
}

/** Lists the device's cameras with friendly names and picks capture sizes. */
class CameraCatalog(context: Context) {
    private val manager = context.getSystemService(CameraManager::class.java)

    fun list(): List<CameraOption> {
        data class Raw(val id: String, val facing: Int, val focal: Float, val orientation: Int)

        val raws = try {
            manager.cameraIdList.mapNotNull { id ->
                val c = manager.getCameraCharacteristics(id)
                val facing = c.get(CameraCharacteristics.LENS_FACING) ?: return@mapNotNull null
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
                if (CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE !in caps) return@mapNotNull null
                val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: 0f
                Raw(id, facing, focal, c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0)
            }
        } catch (e: Exception) {
            Log.w("CameraCatalog", "Could not list cameras", e)
            emptyList()
        }

        val mainBackFocal = raws.firstOrNull { it.facing == CameraCharacteristics.LENS_FACING_BACK }?.focal ?: 0f
        var frontCount = 0
        var backCount = 0
        var extCount = 0
        return raws.map { r ->
            val label = when (r.facing) {
                CameraCharacteristics.LENS_FACING_FRONT -> {
                    frontCount++
                    if (frontCount == 1) "Front (selfie)" else "Front $frontCount"
                }
                CameraCharacteristics.LENS_FACING_BACK -> {
                    backCount++
                    when {
                        backCount == 1 -> "Back (main)"
                        mainBackFocal > 0 && r.focal < mainBackFocal * 0.8f -> "Back ultra-wide"
                        mainBackFocal > 0 && r.focal > mainBackFocal * 1.3f -> "Back telephoto"
                        else -> "Back $backCount"
                    }
                }
                else -> {
                    extCount++
                    if (extCount == 1) "External" else "External $extCount"
                }
            }
            CameraOption(r.id, "$label · #${r.id}", r.facing, r.orientation)
        }
    }

    /** The saved camera if it still exists, otherwise the front (selfie) camera, otherwise any camera. */
    fun resolve(savedId: String?, options: List<CameraOption> = list()): CameraOption? =
        options.firstOrNull { it.id == savedId }
            ?: options.firstOrNull { it.isFront }
            ?: options.firstOrNull()

    /** Picks the supported YUV size closest to the requested resolution, in sensor (landscape) orientation. */
    fun chooseSize(cameraId: String, res: StreamResolution): Size {
        val map = manager.getCameraCharacteristics(cameraId)
            .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
        if (sizes.isEmpty()) return Size(res.width, res.height)
        sizes.firstOrNull { it.width == res.width && it.height == res.height }?.let { return it }

        val targetRatio = res.width.toFloat() / res.height
        val targetArea = res.width.toLong() * res.height
        return sizes
            .filter { it.width <= 1920 && it.height <= 1440 }
            .ifEmpty { sizes }
            .minBy { s ->
                val ratioPenalty = abs(s.width.toFloat() / s.height - targetRatio) * 2f
                val areaPenalty = abs(s.width.toLong() * s.height - targetArea).toFloat() / targetArea
                ratioPenalty + areaPenalty
            }
    }
}
