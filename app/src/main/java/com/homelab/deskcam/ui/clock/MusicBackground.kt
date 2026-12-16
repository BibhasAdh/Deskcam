package com.homelab.deskcam.ui.clock

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Shrunk copy of the album art: scaled up again it is already soft, and cheap to draw every frame. */
private const val SMALL_ART_PX = 48

private val vivid = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.5f) })

/**
 * Apple Music-style moving background: the album art, hugely enlarged, blurred and slowly
 * turning in three layers, so the screen glows with the song's colours. Crossfades between songs.
 */
@Composable
fun MusicBackground(art: ImageBitmap?, modifier: Modifier = Modifier) {
    Crossfade(art, modifier, animationSpec = tween(1500), label = "musicBackground") { img ->
        if (img != null) MovingArt(img)
        else Box(Modifier.fillMaxSize())
    }
}

@Composable
private fun MovingArt(art: ImageBitmap) {
    val small = remember(art) { shrink(art) }
    val t = rememberInfiniteTransition(label = "movingArt")
    // Different, unrelated periods so the pattern never visibly repeats.
    val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(70_000, easing = LinearEasing)), label = "a")
    val b by t.animateFloat(360f, 0f, infiniteRepeatable(tween(53_000, easing = LinearEasing)), label = "b")
    val c by t.animateFloat(0f, 360f, infiniteRepeatable(tween(97_000, easing = LinearEasing)), label = "c")
    val drift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(23_000), RepeatMode.Reverse), label = "drift")

    val blur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(72.dp, BlurredEdgeTreatment.Rectangle)
    } else {
        Modifier // older Android has no blur; the enlarged tiny image is already soft
    }
    Canvas(Modifier.fillMaxSize().then(blur)) {
        val m = max(size.width, size.height)
        val orbit = m * 0.08f
        layer(small, center, m * 1.6f, a, 1f)
        layer(
            small,
            Offset(size.width * 0.22f + orbit * cos(Math.toRadians(b.toDouble())).toFloat(), size.height * (0.25f + 0.15f * drift)),
            m * 1.0f, b, 0.85f,
        )
        layer(
            small,
            Offset(size.width * 0.78f + orbit * sin(Math.toRadians(c.toDouble())).toFloat(), size.height * (0.8f - 0.2f * drift)),
            m * 0.85f, c, 0.75f,
        )
        // Darken so white text on the cards stays readable on bright covers.
        drawRect(Color.Black.copy(alpha = 0.38f))
    }
}

private fun DrawScope.layer(img: ImageBitmap, center: Offset, side: Float, degrees: Float, alpha: Float) {
    rotate(degrees, center) {
        drawImage(
            img,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(img.width, img.height),
            dstOffset = IntOffset((center.x - side / 2).toInt(), (center.y - side / 2).toInt()),
            dstSize = IntSize(side.toInt(), side.toInt()),
            alpha = alpha,
            colorFilter = vivid,
            filterQuality = FilterQuality.Low, // bilinear: smooth when enlarged
        )
    }
}

private fun shrink(art: ImageBitmap): ImageBitmap = runCatching {
    var bmp = art.asAndroidBitmap()
    if (bmp.config == Bitmap.Config.HARDWARE) bmp = bmp.copy(Bitmap.Config.ARGB_8888, false)
    Bitmap.createScaledBitmap(bmp, SMALL_ART_PX, SMALL_ART_PX, true).asImageBitmap()
}.getOrDefault(art)
