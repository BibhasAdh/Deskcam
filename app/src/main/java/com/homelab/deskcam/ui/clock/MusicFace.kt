package com.homelab.deskcam.ui.clock

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameMillis
import com.homelab.deskcam.music.LyricWord
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homelab.deskcam.data.AppSettings
import com.homelab.deskcam.data.MusicSource
import com.homelab.deskcam.music.Lrc
import com.homelab.deskcam.music.Lyrics
import com.homelab.deskcam.music.MusicState
import com.homelab.deskcam.music.NowPlaying
import com.homelab.deskcam.music.NowPlayingController
import com.homelab.deskcam.ui.common.amPm
import com.homelab.deskcam.ui.common.formatHm
import com.homelab.deskcam.ui.common.rememberNowMillis
import java.time.LocalDateTime

/** Lyrics are shown slightly early so a line appears as it starts being sung, not after. */
private const val LYRIC_LEAD_MS = 300L

/** Words fill a touch early too, so the fill doesn't look late against the voice. */
private const val WORD_LEAD_MS = 120L

/**
 * StandBy-style Now Playing face: an album-art card with the time, and a card of time-synced
 * lyrics, for whatever the user's Spotify account is playing on any device.
 */
@Composable
fun MusicClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    // Poll Spotify more often while this face is on screen, so lyrics stay in step.
    DisposableEffect(Unit) {
        NowPlayingController.fastPolling = true
        onDispose { NowPlayingController.fastPolling = false }
    }
    val state by NowPlayingController.state.collectAsStateWithLifecycle()
    val d = u * 2.6f
    when (val st = state) {
        is MusicState.Playing -> {
            val nowMs = rememberNowMillis(100)
            // Over the moving background the cards turn to tinted glass.
            val glass = s.musicBackground && st.art != null
            val card = if (glass) Color.Black.copy(alpha = 0.26f) else Ios.Card
            // The big cover (animated or still) is drawn by ClockScreen beside this, so the layout is
            // the same for every song; this side shows the time, the song and the lyrics.
            val w = d * 1.75f
            Column {
                MotionInfo(st, now, s, nowMs, w, d, glass)
                Spacer(Modifier.height(d * 0.07f))
                LyricsCard(st, nowMs, w, d * 0.95f, card, s.wordLyrics)
            }
        }
        MusicState.Idle -> {
            val pcSeen by NowPlayingController.pcLastSeen.collectAsStateWithLifecycle()
            val msg = when {
                s.musicSource == MusicSource.SPOTIFY -> "Nothing playing on Spotify"
                pcSeen == 0L || System.currentTimeMillis() - pcSeen > 15_000 -> "Waiting for your PC (Settings → Music)"
                else -> "Nothing playing on your PC"
            }
            TimeWithMessage(now, s, u, msg)
        }
        MusicState.Disconnected -> TimeWithMessage(now, s, u, "Connect Spotify in Settings")
        is MusicState.Problem -> TimeWithMessage(now, s, u, st.message)
    }
}

@Composable
private fun TimeWithMessage(now: LocalDateTime, s: AppSettings, u: Dp, message: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Line(formatHm(now, s.use24h), iosStyle(u.sp(), 700, tracking = -0.035f), Ios.Label)
        Spacer(Modifier.height(u * 0.14f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.MusicNote, null, Modifier.size(u * 0.18f), tint = Ios.Secondary)
            Spacer(Modifier.width(u * 0.05f))
            if (message.length <= 40) {
                Line(message, iosStyle((u * 0.15f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
            } else {
                // Long explanations wrap inside a fixed width so they don't shrink the clock.
                Text(
                    message,
                    Modifier.width(u * 2.6f),
                    color = Ios.Secondary,
                    style = iosStyle((u * 0.1f).sp(), 600, Ios.Text, 0f).copy(lineHeight = (u * 0.13f).sp()),
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Song title, artist, clock and progress, laid out to sit beside the motion artwork. */
@Composable
private fun MotionInfo(st: MusicState.Playing, now: LocalDateTime, s: AppSettings, nowMs: Long, w: Dp, d: Dp, glass: Boolean) {
    val t = st.track
    Column(Modifier.width(w)) {
        Row(Modifier.width(w), verticalAlignment = Alignment.Bottom) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!t.isPlaying) {
                        Icon(Icons.Filled.Pause, null, Modifier.size(d * 0.085f), tint = Ios.Secondary)
                        Spacer(Modifier.width(d * 0.015f))
                    }
                    Ellipsized(t.title, w * 0.6f, iosStyle((d * 0.095f).sp(), 700, Ios.Text, -0.01f), Ios.Label)
                }
                Ellipsized(t.artists, w * 0.6f, iosStyle((d * 0.07f).sp(), 500, Ios.Text, 0f), Ios.Secondary)
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                Line(formatHm(now, s.use24h), iosStyle((d * 0.2f).sp(), 700, tracking = -0.03f), Ios.Label)
                if (!s.use24h) {
                    Spacer(Modifier.width(d * 0.015f))
                    Line(amPm(now), iosStyle((d * 0.06f).sp(), 700, Ios.Text, 0.03f), Ios.Secondary)
                }
            }
        }
        Spacer(Modifier.height(d * 0.05f))
        ProgressBar(t, nowMs, w, d * 0.022f, if (glass) Color.White.copy(alpha = 0.22f) else Ios.Card2)
        Spacer(Modifier.height(d * 0.015f))
        Row(Modifier.width(w)) {
            Line(mmss(t.positionAt(nowMs)), iosStyle((d * 0.042f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
            Spacer(Modifier.weight(1f))
            Line("−" + mmss((t.durationMs - t.positionAt(nowMs)).coerceAtLeast(0)), iosStyle((d * 0.042f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
        }
    }
}

@Composable
private fun ProgressBar(t: NowPlaying, nowMs: Long, width: Dp, height: Dp, track: Color) {
    val fraction = if (t.durationMs > 0) t.positionAt(nowMs).toFloat() / t.durationMs else 0f
    Box(
        Modifier
            .size(width, height)
            .clip(RoundedCornerShape(height))
            .background(track)
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(width * fraction.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(height))
                .background(Color.White.copy(alpha = 0.85f))
        )
    }
}

@Composable
private fun LyricsCard(st: MusicState.Playing, nowMs: Long, w: Dp, h: Dp, card: Color, wordByWord: Boolean) {
    val pad = h * 0.08f
    IosCard(Modifier.size(w, h), corner = h * 0.14f, color = card) {
        when (val lyrics = st.lyrics) {
            null -> Message("Finding lyrics…", h)
            Lyrics.Instrumental -> Message("♪  Instrumental", h)
            Lyrics.None -> Message(if (st.track.isEpisode) "Podcast · no lyrics" else "No lyrics found for this song", h)
            is Lyrics.Synced -> {
                val texts = remember(lyrics) { lyrics.lines.map { it.text.ifBlank { "♪" } } }
                // Word fill needs a smooth clock: every frame, but only while this card is on screen.
                val t = if (wordByWord && st.track.isPlaying) rememberFrameMillis() else nowMs
                val pos = st.track.positionAt(t)
                val idx = Lrc.indexAt(lyrics.lines, pos + LYRIC_LEAD_MS)
                val words = remember(lyrics, idx) { if (wordByWord) Lrc.wordsFor(lyrics.lines, idx) else emptyList() }
                val current = if (words.isNotEmpty()) wordFill(words, pos + WORD_LEAD_MS) else null
                ScrollingLines(texts, idx, highlight = true, w - pad * 2, h, current)
            }
            is Lyrics.Plain -> {
                // Not timed: scroll through the text in proportion to the song's progress.
                val lines = remember(lyrics) { lyrics.text.lines().filter { it.isNotBlank() } }
                val fraction = if (st.track.durationMs > 0) st.track.positionAt(nowMs).toFloat() / st.track.durationMs else 0f
                ScrollingLines(lines, (fraction * (lines.size - 1)).toInt(), highlight = false, w - pad * 2, h)
            }
        }
    }
}

@Composable
private fun Message(text: String, h: Dp) {
    Line(text, iosStyle((h * 0.065f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
}

/**
 * A column of lyric lines that slides so the current line ([index]) sits a little above the
 * middle of the card, Apple Music style: current line bright, the others dimmed.
 */
/** Wall-clock time, updated on every frame while composed. */
@Composable
private fun rememberFrameMillis(): Long {
    val t by produceState(System.currentTimeMillis()) {
        while (true) {
            withFrameMillis { }
            value = System.currentTimeMillis()
        }
    }
    return t
}

/** Colour of words in the current line that haven't been sung yet. */
private val Unsung = Color.White.copy(alpha = 0.38f)

/**
 * The current line with its words filled in as they're sung, Apple Music style: sung words are
 * white, upcoming ones dim, and the word being sung fills smoothly from left to right.
 */
private fun wordFill(words: List<LyricWord>, pos: Long): AnnotatedString = buildAnnotatedString {
    for (w in words) {
        val p = when {
            pos >= w.endMs -> 1f
            pos <= w.startMs -> 0f
            else -> (pos - w.startMs).toFloat() / (w.endMs - w.startMs)
        }
        val text = w.text
        val visible = text.trimEnd().length.coerceAtLeast(1)
        var i = 0
        while (i < text.length) {
            val n = Character.charCount(text.codePointAt(i)) // keep emoji and other surrogate pairs whole
            val f = (p * visible - i).coerceIn(0f, 1f)
            withStyle(SpanStyle(color = lerp(Unsung, Ios.Label, f))) { append(text, i, i + n) }
            i += n
        }
    }
}

@Composable
private fun ScrollingLines(
    lines: List<String>,
    index: Int,
    highlight: Boolean,
    width: Dp,
    h: Dp,
    currentText: AnnotatedString? = null,
) {
    val fontSize = h * 0.085f
    val slot = fontSize * 2.75f // room for a line that wraps once
    val anim by animateFloatAsState(
        targetValue = index.coerceAtLeast(-1).toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "lyrics",
    )
    val slotPx = with(LocalDensity.current) { slot.toPx() }
    val anchorPx = with(LocalDensity.current) { (h * 0.4f - slot / 2).toPx() }
    Box(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .clipToBounds()
            // Fade lines out towards the top and bottom edges instead of cutting them off.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.16f to Color.Black,
                        0.8f to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
    ) {
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .graphicsLayer { translationY = anchorPx - anim * slotPx },
        ) {
            lines.forEachIndexed { i, text ->
                val current = i == index
                val dist = kotlin.math.abs(i - anim)
                Box(Modifier.size(width, slot), contentAlignment = Alignment.CenterStart) {
                    Text(
                        if (current && currentText != null) currentText else AnnotatedString(text),
                        Modifier
                            .width(width)
                            .graphicsLayer { alpha = (1f - dist * 0.22f).coerceIn(0.18f, 1f) },
                        color = if (!highlight || current) Ios.Label else Ios.Secondary,
                        style = iosStyle(fontSize.sp(), if (highlight && !current) 600 else 700, Ios.Display, -0.01f)
                            .copy(lineHeight = (fontSize * 1.15f).sp()),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Ellipsized(text: String, width: Dp, style: androidx.compose.ui.text.TextStyle, color: Color) =
    Text(text, Modifier.width(width), color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)

private fun mmss(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
