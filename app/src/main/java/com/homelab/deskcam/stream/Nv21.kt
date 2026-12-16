package com.homelab.deskcam.stream

/**
 * Rotates and mirrors NV21 frames as raw bytes. It has no Android dependencies, so it can be unit tested.
 * NV21 layout: a full-resolution Y plane, then a half-resolution plane of interleaved V,U byte pairs.
 */
object Nv21 {

    class Frame(val data: ByteArray, val width: Int, val height: Int)

    /**
     * @param rotation clockwise rotation in degrees (0, 90, 180 or 270)
     * @param mirror flip horizontally after rotating
     */
    fun transform(src: ByteArray, width: Int, height: Int, rotation: Int, mirror: Boolean): Frame {
        val rot = ((rotation % 360) + 360) % 360
        require(rot % 90 == 0) { "rotation must be a multiple of 90" }
        if (rot == 0 && !mirror) return Frame(src, width, height)

        val swap = rot == 90 || rot == 270
        val outW = if (swap) height else width
        val outH = if (swap) width else height
        val out = ByteArray(src.size)

        // Luma plane.
        val y = Mapping(rot, mirror, width, height, outW)
        for (row in 0 until height) {
            val srcRow = row * width
            for (col in 0 until width) {
                val nx = y.ax * col + y.bx * row + y.cx
                val ny = y.ay * col + y.by * row + y.cy
                out[ny * outW + nx] = src[srcRow + col]
            }
        }

        // Chroma plane: (V,U) pairs on a half-resolution grid.
        val cw = width / 2
        val ch = height / 2
        val outCw = outW / 2
        val c = Mapping(rot, mirror, cw, ch, outCw)
        val srcBase = width * height
        val dstBase = outW * outH
        for (row in 0 until ch) {
            val srcRow = srcBase + row * width
            for (col in 0 until cw) {
                val nx = c.ax * col + c.bx * row + c.cx
                val ny = c.ay * col + c.by * row + c.cy
                val si = srcRow + col * 2
                val di = dstBase + ny * outW + nx * 2
                out[di] = src[si]
                out[di + 1] = src[si + 1]
            }
        }
        return Frame(out, outW, outH)
    }

    /** An affine map from source (x, y) to destination: nx = ax*x + bx*y + cx, ny = ay*x + by*y + cy. */
    private class Mapping(rot: Int, mirror: Boolean, w: Int, h: Int, outW: Int) {
        val ax: Int
        val bx: Int
        val cx: Int
        val ay: Int
        val by: Int
        val cy: Int

        init {
            var ax = 1; var bx = 0; var cx = 0
            var ay = 0; var by = 1; var cy = 0
            when (rot) {
                90 -> { ax = 0; bx = -1; cx = h - 1; ay = 1; by = 0; cy = 0 }
                180 -> { ax = -1; bx = 0; cx = w - 1; ay = 0; by = -1; cy = h - 1 }
                270 -> { ax = 0; bx = 1; cx = 0; ay = -1; by = 0; cy = w - 1 }
            }
            if (mirror) { ax = -ax; bx = -bx; cx = outW - 1 - cx }
            this.ax = ax; this.bx = bx; this.cx = cx
            this.ay = ay; this.by = by; this.cy = cy
        }
    }
}
