package com.homelab.deskcam.stream

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import java.io.ByteArrayOutputStream

/** Converts camera YUV_420_888 images to JPEG bytes, rotating and mirroring them on the way. */
class FrameEncoder {
    private var nv21: ByteArray = ByteArray(0)
    private var yRow = ByteArray(0)
    private var uPlane = ByteArray(0)
    private var vPlane = ByteArray(0)
    private val jpegOut = ByteArrayOutputStream(256 * 1024)

    fun encode(image: Image, rotation: Int, mirror: Boolean, quality: Int): ByteArray {
        val w = image.width
        val h = image.height
        val data = toNv21(image)
        val frame = Nv21.transform(data, w, h, rotation, mirror)
        jpegOut.reset()
        YuvImage(frame.data, ImageFormat.NV21, frame.width, frame.height, null)
            .compressToJpeg(Rect(0, 0, frame.width, frame.height), quality.coerceIn(10, 100), jpegOut)
        return jpegOut.toByteArray()
    }

    /** Copies the three planes into NV21 order. Handles any row stride and pixel stride. */
    private fun toNv21(image: Image): ByteArray {
        val w = image.width
        val h = image.height
        val size = w * h * 3 / 2
        if (nv21.size != size) nv21 = ByteArray(size)
        val out = nv21

        val yPlane = image.planes[0]
        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        var pos = 0
        if (yPixStride == 1 && yRowStride == w) {
            yBuf.position(0)
            yBuf.get(out, 0, w * h)
            pos = w * h
        } else {
            if (yRow.size < yRowStride) yRow = ByteArray(yRowStride)
            for (row in 0 until h) {
                yBuf.position(row * yRowStride)
                val len = minOf(yRowStride, yBuf.remaining())
                yBuf.get(yRow, 0, len)
                for (col in 0 until w) out[pos++] = yRow[col * yPixStride]
            }
        }

        val u = image.planes[1]
        val v = image.planes[2]
        val uBuf = u.buffer
        val vBuf = v.buffer
        uBuf.position(0); vBuf.position(0)
        if (uPlane.size < uBuf.remaining()) uPlane = ByteArray(uBuf.remaining())
        if (vPlane.size < vBuf.remaining()) vPlane = ByteArray(vBuf.remaining())
        val uLen = uBuf.remaining()
        val vLen = vBuf.remaining()
        uBuf.get(uPlane, 0, uLen)
        vBuf.get(vPlane, 0, vLen)
        val uRowStride = u.rowStride
        val uPixStride = u.pixelStride
        val vRowStride = v.rowStride
        val vPixStride = v.pixelStride
        for (row in 0 until h / 2) {
            val uRow = row * uRowStride
            val vRow = row * vRowStride
            for (col in 0 until w / 2) {
                out[pos++] = vPlane[vRow + col * vPixStride]
                out[pos++] = uPlane[uRow + col * uPixStride]
            }
        }
        return out
    }
}
