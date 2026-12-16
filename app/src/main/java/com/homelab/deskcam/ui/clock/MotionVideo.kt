package com.homelab.deskcam.ui.clock

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

/**
 * The Music face's big cover: the album's motion artwork when it has one, otherwise the still
 * album art in the same place, so the layout never changes between songs.
 */
@Composable
fun MusicCover(motion: File?, art: ImageBitmap?, playing: Boolean, modifier: Modifier = Modifier) {
    if (motion != null) {
        MotionVideo(motion, art, playing, modifier)
        return
    }
    Crossfade(art, modifier, animationSpec = tween(700), label = "cover") { img ->
        if (img != null) {
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.MusicNote, null, Modifier.fillMaxSize(0.18f), tint = Ios.Tertiary)
            }
        }
    }
}

/**
 * An album's motion artwork: [file] looped silently, with the still [art] shown until the first
 * frame is ready. The video pauses while the song is paused.
 */
@Composable
fun MotionVideo(file: File, art: ImageBitmap?, playing: Boolean, modifier: Modifier = Modifier) {
    var ready by remember(file) { mutableStateOf(false) }
    val videoAlpha by animateFloatAsState(if (ready) 1f else 0f, tween(700), label = "motionAlpha")
    Box(modifier) {
        if (art != null && videoAlpha < 1f) {
            Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        AndroidView(
            factory = { LoopingVideoView(it) },
            modifier = Modifier.fillMaxSize().alpha(videoAlpha),
            update = { v ->
                v.onFirstFrame = { ready = true }
                v.setVideo(file)
                v.setPlaying(playing)
            },
            onRelease = { it.release() },
        )
    }
}

/** A TextureView that loops one local video file with MediaPlayer, muted. */
private class LoopingVideoView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var file: File? = null
    private var playing = true
    var onFirstFrame: () -> Unit = {}

    init {
        surfaceTextureListener = this
        isOpaque = false
    }

    fun setVideo(f: File) {
        if (f == file) return
        file = f
        startPlayer()
    }

    fun setPlaying(p: Boolean) {
        playing = p
        val mp = player ?: return
        runCatching { if (p && !mp.isPlaying) mp.start() else if (!p && mp.isPlaying) mp.pause() }
    }

    private fun startPlayer() {
        stopPlayer()
        val s = surface ?: return
        val f = file ?: return
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setDataSource(f.path)
            mp.setSurface(s)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnPreparedListener { if (player === it && playing) it.start() }
            mp.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onFirstFrame()
                false
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.w("MotionArt", "Can't play motion artwork ($what/$extra)")
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.w("MotionArt", "Can't play motion artwork: ${e.message}")
            stopPlayer()
        }
    }

    private fun stopPlayer() {
        player?.let { runCatching { it.reset(); it.release() } }
        player = null
    }

    fun release() {
        stopPlayer()
        surface?.release()
        surface = null
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(st)
        startPlayer()
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        stopPlayer()
        surface?.release()
        surface = null
        return true
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
}
