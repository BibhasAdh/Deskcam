@file:OptIn(ExperimentalTextApi::class)

package com.homelab.deskcam.ui.clock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.homelab.deskcam.R
import com.homelab.deskcam.pomodoro.Phase
import com.homelab.deskcam.pomodoro.PomodoroService
import com.homelab.deskcam.pomodoro.PomodoroState
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle as DateTextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * iOS-inspired design tokens for the clock faces. The type is Inter (SIL OFL), a free font in the
 * spirit of San Francisco, which Apple does not license for bundling. Its optical-size axis
 * gives a "Display" cut for big numerals and a "Text" cut for small labels.
 */
object Ios {
    // Dark-mode system colours.
    val Card = Color(0xFF1C1C1E)
    val Card2 = Color(0xFF2C2C2E)
    val Label = Color.White
    val Secondary = Color(0x99EBEBF5)
    val Tertiary = Color(0x4DEBEBF5)
    val Red = Color(0xFFFF453A)
    val Orange = Color(0xFFFF9F0A)
    val Yellow = Color(0xFFFFD60A)
    val Green = Color(0xFF30D158)
    val Indigo = Color(0xFF5E5CE6)

    // Activity-ring style colours.
    val RingRed = Color(0xFFFA114F)
    val RingGreen = Color(0xFF92E82A)
    val RingCyan = Color(0xFF1EEAEF)

    private val weights = (100..900 step 100).toList()

    private fun inter(opsz: Float) = FontFamily(weights.map { w ->
        Font(
            resId = R.font.inter,
            weight = FontWeight(w),
            variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.Setting("opsz", opsz)),
        )
    })

    /** Big numerals (tighter, more contrast), like SF Pro Display. */
    val Display: FontFamily = inter(32f)

    /** Small labels (wider spacing for legibility), like SF Pro Text. */
    val Text: FontFamily = inter(14f)

    /** Soft rounded numerals. */
    val Rounded: FontFamily = FontFamily((200..1000 step 100).map { w ->
        Font(
            resId = R.font.nunito,
            weight = FontWeight(w.coerceAtMost(1000)),
            variationSettings = FontVariation.Settings(FontVariation.weight(w)),
        )
    })
}

/** An iOS-style text style. Big numerals use negative tracking, as iOS does. */
fun iosStyle(
    size: TextUnit,
    weight: Int,
    family: FontFamily = Ios.Display,
    tracking: Float = -0.02f,
) = TextStyle(
    fontFamily = family,
    fontSize = size,
    lineHeight = size,
    fontWeight = FontWeight(weight),
    letterSpacing = tracking.em,
    fontFeatureSettings = "tnum",
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

/** A StandBy-style widget card: dark, with large continuous-looking corners. */
@Composable
fun IosCard(modifier: Modifier, corner: Dp, color: Color = Ios.Card, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(color),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

// ---------------- Analog dial ----------------

/**
 * iOS clock-style dial: numerals 1–12, fine minute ticks, hands with a thin neck, and a coloured
 * second hand with a counterweight. [light] gives the white daytime face used by World Clock.
 */
@Composable
fun IosDial(
    time: LocalDateTime,
    secondHand: Color,
    modifier: Modifier,
    light: Boolean = false,
    showSeconds: Boolean = true,
) {
    val measurer = rememberTextMeasurer()
    val face = if (light) Color.White else Color.Black
    val ink = if (light) Color.Black else Color.White
    val tick = if (light) Color(0x66000000) else Ios.Tertiary
    Canvas(modifier) {
        val r = size.minDimension / 2f
        val c = center
        fun point(deg: Float, len: Float): Offset {
            val rad = Math.toRadians(deg.toDouble())
            return Offset(c.x + len * sin(rad).toFloat(), c.y - len * cos(rad).toFloat())
        }

        drawCircle(face, r, c)
        for (i in 0 until 60) {
            val major = i % 5 == 0
            drawLine(
                if (major) ink.copy(alpha = 0.7f) else tick,
                point(i * 6f, r * if (major) 0.88f else 0.91f),
                point(i * 6f, r * 0.96f),
                strokeWidth = r * if (major) 0.018f else 0.008f,
                cap = StrokeCap.Round,
            )
        }
        val numeralStyle = TextStyle(
            fontFamily = Ios.Text,
            fontWeight = FontWeight(500),
            fontSize = (r * 0.19f / density / fontScale).sp,
            color = ink,
        )
        for (n in 1..12) {
            val layout = measurer.measure(n.toString(), numeralStyle)
            val p = point(n * 30f, r * 0.72f)
            drawText(layout, topLeft = Offset(p.x - layout.size.width / 2f, p.y - layout.size.height / 2f))
        }

        val sec = time.second.toFloat()
        val minute = time.minute + sec / 60f
        val hour = (time.hour % 12) + minute / 60f
        fun hand(deg: Float, len: Float, width: Float) {
            val neck = r * 0.12f
            drawLine(ink, c, point(deg, neck), width * 0.4f, StrokeCap.Round)
            drawLine(ink, point(deg, neck), point(deg, len), width, StrokeCap.Round)
        }
        hand(hour * 30f, r * 0.5f, r * 0.06f)
        hand(minute * 6f, r * 0.8f, r * 0.045f)
        drawCircle(ink, r * 0.045f, c)
        if (showSeconds) {
            drawLine(secondHand, point(sec * 6f + 180f, r * 0.18f), point(sec * 6f, r * 0.9f), r * 0.014f, StrokeCap.Round)
            drawCircle(secondHand, r * 0.032f, c)
            drawCircle(face, r * 0.012f, c)
        }
    }
}

// ---------------- Calendar widget ----------------

/** StandBy-style month widget: red month name, weekday initials, today circled in red. */
@Composable
fun CalendarCard(today: LocalDate, size: Dp) {
    val pad = size * 0.09f
    val cell = (size - pad * 2) / 7f
    val rowH = cell * 0.76f
    val firstDow = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    val first = today.withDayOfMonth(1)
    val offset = (first.dayOfWeek.value - firstDow.value + 7) % 7
    val days = today.lengthOfMonth()
    val rows = (offset + days + 6) / 7
    IosCard(Modifier.size(size), corner = size * 0.14f) {
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(pad)
        ) {
            Line(
                today.month.getDisplayName(DateTextStyle.FULL, Locale.getDefault()).uppercase(),
                iosStyle((cell * 0.42f).sp(), 700, Ios.Text, 0.02f),
                Ios.Red,
            )
            Spacer(Modifier.height(cell * 0.25f))
            Row {
                for (i in 0 until 7) {
                    val dow = firstDow.plus(i.toLong())
                    Box(Modifier.size(cell, rowH), contentAlignment = Alignment.Center) {
                        Line(
                            dow.getDisplayName(DateTextStyle.NARROW, Locale.getDefault()),
                            iosStyle((cell * 0.34f).sp(), 600, Ios.Text, 0f),
                            Ios.Secondary,
                        )
                    }
                }
            }
            for (r in 0 until rows) {
                Row {
                    for (col in 0 until 7) {
                        val day = r * 7 + col - offset + 1
                        Box(Modifier.size(cell, rowH), contentAlignment = Alignment.Center) {
                            if (day in 1..days) {
                                val isToday = day == today.dayOfMonth
                                if (isToday) {
                                    Box(
                                        Modifier
                                            .size(rowH * 0.92f)
                                            .clip(CircleShape)
                                            .background(Ios.Red)
                                    )
                                }
                                Line(
                                    day.toString(),
                                    iosStyle((cell * 0.36f).sp(), if (isToday) 700 else 500, Ios.Text, 0f),
                                    Ios.Label,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Pomodoro widget ----------------

@Composable
fun PomodoroCard(state: PomodoroState, nowMs: Long, accent: Color, size: Dp) {
    val color = if (state.phase == Phase.WORK) accent else Ios.Green
    IosCard(Modifier.size(size), corner = size * 0.14f) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(size * 0.62f), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(size * 0.62f)) { progressRing(1f - state.progress(nowMs), color) }
                Line(PomodoroService.formatMs(state.remainingMs(nowMs)), iosStyle((size * 0.13f).sp(), 600), Ios.Label)
            }
            Spacer(Modifier.height(size * 0.06f))
            Line(
                (state.phase.label + if (state.running) "" else " · Paused").uppercase(),
                iosStyle((size * 0.06f).sp(), 700, Ios.Text, 0.03f),
                color,
            )
        }
    }
}

/** A single activity-style ring: tinted track plus a round-capped arc. */
fun DrawScope.progressRing(fraction: Float, color: Color, strokeFraction: Float = 0.1f) {
    val stroke = size.minDimension * strokeFraction
    val inset = stroke / 2
    val arc = Size(size.width - stroke, size.height - stroke)
    drawArc(color.copy(alpha = 0.22f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
    drawArc(
        color, -90f, 360f * fraction.coerceIn(0.002f, 1f), false, Offset(inset, inset), arc,
        style = Stroke(stroke, cap = StrokeCap.Round),
    )
}
