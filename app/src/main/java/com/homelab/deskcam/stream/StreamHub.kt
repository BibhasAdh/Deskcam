package com.homelab.deskcam.stream

import kotlinx.coroutines.flow.MutableStateFlow

data class StreamStatus(
    val running: Boolean = false,
    val url: String? = null,
    val cameraId: String? = null,
    val cameraLabel: String? = null,
    val frameSize: String? = null,
    val viewers: Int = 0,
    val fps: Float = 0f,
    val error: String? = null,
)

/** Shared between [CameraStreamService] and the UI. */
object StreamHub {
    /** The latest encoded JPEG frame. */
    val frames = MutableStateFlow<ByteArray?>(null)

    val status = MutableStateFlow(StreamStatus())

    /** How many in-app previews are on screen. Frames are encoded only while someone is watching. */
    val previewWatchers = MutableStateFlow(0)
}
