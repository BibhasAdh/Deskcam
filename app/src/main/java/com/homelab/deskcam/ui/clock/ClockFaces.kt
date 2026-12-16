package com.homelab.deskcam.ui.clock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.homelab.deskcam.data.AppSettings
import com.homelab.deskcam.ui.common.amPm
import com.homelab.deskcam.ui.common.formatHm
import com.homelab.deskcam.ui.common.hour12
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

/*
 * How faces are sized: every face is laid out at a fixed design size (based on [FACE_UNIT]),
 * measured, and then scaled uniformly by [FitToBox] to fill the available area. Font metrics,
 * screen density, MIUI "display size" and font-size settings can no longer make a face overflow,
 * wrap or end up tiny.
 */

/** Design unit for faces: roughly the height of the main digits before scaling. */
internal val FACE_UNIT = 120.dp

@Composable
internal fun Dp.sp() = with(LocalDensity.current) { this@sp.toSp() }

/** A single-line text that never wraps, because faces are measured without width limits. */
@Composable
internal fun Line(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) =
    Text(text, modifier, color = color, style = style, maxLines = 1, softWrap = false)

/**
 * Measures [content] at its natural size, then scales it uniformly (up or down) so that it fills
 * [fill] of this layout's width or height, whichever runs out first. The result is centred.
 */
@Composable
fun FitToBox(modifier: Modifier = Modifier, fill: Float = 0.92f, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placeable = measurables.first().measure(Constraints())
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else placeable.height
        val scale = if (placeable.width == 0 || placeable.height == 0) 1f
        else min(w * fill / placeable.width, h * fill / placeable.height)
        layout(w, h) {
            placeable.placeWithLayer((w - placeable.width) / 2, (h - placeable.height) / 2) {
                scaleX = scale
                scaleY = scale
            }
        }
    }
}

/** "Tuesday 15 December", the iOS Lock Screen date line. */
internal fun iosDate(now: LocalDateTime): String =
    now.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault()))

// ---------------- Lock Screen ----------------

/** The iOS Lock Screen layout: the date in small semibold type above large, tightly spaced numerals. */
@Composable
fun DigitalClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (s.showDate) {
            Line(iosDate(now), iosStyle((u * 0.17f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
            Spacer(Modifier.height(u * 0.1f))
        }
        Row {
            Line(formatHm(now, s.use24h), iosStyle(u.sp(), 700, tracking = -0.035f), Ios.Label, Modifier.alignByBaseline())
            if (s.showSeconds) {
                Spacer(Modifier.width(u * 0.06f))
                Line("%02d".format(now.second), iosStyle((u * 0.3f).sp(), 600), accent, Modifier.alignByBaseline())
            }
        }
    }
}

// ---------------- Analog ----------------

/** StandBy-style: in landscape a clock widget and a calendar widget side by side. */
@Composable
fun AnalogClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    val d = u * 2.6f
    if (wide) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IosCard(Modifier.size(d), corner = d * 0.14f) {
                IosDial(now, accent, Modifier.size(d * 0.86f), showSeconds = s.showSeconds)
            }
            Spacer(Modifier.width(d * 0.07f))
            if (s.showDate) CalendarCard(now.toLocalDate(), d)
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IosDial(now, accent, Modifier.size(d), showSeconds = s.showSeconds)
            if (s.showDate) {
                Spacer(Modifier.height(u * 0.16f))
                Line(iosDate(now), iosStyle((u * 0.16f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
            }
        }
    }
}

// ---------------- Flip ----------------

@Composable
fun FlipClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    val h = if (s.use24h) now.hour else hour12(now.hour)
    val hh = "%02d".format(h)
    val mm = "%02d".format(now.minute)
    val ss = "%02d".format(now.second)
    val cardW = u * 0.8f
    val gap = cardW * 0.07f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            FlipDigit(hh[0], cardW); Spacer(Modifier.width(gap)); FlipDigit(hh[1], cardW)
            Colon(cardW)
            FlipDigit(mm[0], cardW); Spacer(Modifier.width(gap)); FlipDigit(mm[1], cardW)
            if (s.showSeconds) {
                Spacer(Modifier.width(gap * 3))
                FlipDigit(ss[0], cardW * 0.5f, accent); Spacer(Modifier.width(gap / 2)); FlipDigit(ss[1], cardW * 0.5f, accent)
            }
        }
        if (!s.use24h || s.showDate) {
            Spacer(Modifier.height(cardW * 0.2f))
            val label = listOfNotNull(if (s.showDate) iosDate(now) else null, if (!s.use24h) amPm(now) else null)
                .joinToString("  ·  ")
            Line(label, iosStyle((cardW * 0.2f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
        }
    }
}

@Composable
private fun FlipDigit(ch: Char, width: Dp, color: Color = Ios.Label) {
    Box(
        Modifier
            .size(width, width * 1.36f)
            .clip(RoundedCornerShape(width * 0.18f))
            .background(Ios.Card),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = ch,
            transitionSpec = {
                (slideInVertically { -it } + fadeIn()) togetherWith (slideOutVertically { it } + fadeOut())
            },
            label = "flip",
        ) { c ->
            Line(c.toString(), iosStyle((width * 1.0f).sp(), 700, tracking = 0f), color)
        }
        // The split line of a flip card.
        Box(
            Modifier
                .fillMaxWidth()
                .height((width * 0.025f).coerceAtLeast(1.dp))
                .background(Color.Black)
        )
    }
}

@Composable
private fun Colon(cardW: Dp) {
    Column(
        Modifier
            .padding(horizontal = cardW * 0.14f)
            .height(cardW * 1.36f),
        verticalArrangement = Arrangement.spacedBy(cardW * 0.28f, Alignment.CenterVertically),
    ) {
        repeat(2) {
            Box(
                Modifier
                    .size(cardW * 0.12f)
                    .clip(CircleShape)
                    .background(Ios.Secondary)
            )
        }
    }
}

// ---------------- Thin ----------------

/** Ultra-thin numerals, like the iOS 7–15 Lock Screen. */
@Composable
fun MinimalClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Line(formatHm(now, s.use24h), iosStyle(u.sp(), 100, tracking = -0.01f), Ios.Label)
        if (s.showDate) {
            Spacer(Modifier.height(u * 0.08f))
            Line(iosDate(now), iosStyle((u * 0.15f).sp(), 400, Ios.Text, 0f), Ios.Secondary)
        }
    }
}
