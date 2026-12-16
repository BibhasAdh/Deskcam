@file:OptIn(ExperimentalTextApi::class)

package com.homelab.deskcam.ui.clock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homelab.deskcam.data.AppSettings
import com.homelab.deskcam.pomodoro.PomodoroController
import com.homelab.deskcam.ui.common.amPm
import com.homelab.deskcam.ui.common.formatHm
import com.homelab.deskcam.ui.common.hour12
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// ---------------- Rounded ----------------

/** Big soft rounded numerals with a gentle vertical gradient of the accent colour. */
@Composable
fun RoundedClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    val brush = Brush.verticalGradient(listOf(lerp(accent, Color.White, 0.45f), accent))
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Line(
            formatHm(now, s.use24h),
            iosStyle(u.sp(), 900, Ios.Rounded, -0.01f).copy(brush = brush),
            accent,
        )
        val sub = listOfNotNull(
            if (s.showDate) iosDate(now) else null,
            if (!s.use24h) amPm(now) else null,
            if (s.showSeconds) ":%02d".format(now.second) else null,
        ).joinToString("  ·  ")
        if (sub.isNotEmpty()) {
            Spacer(Modifier.height(u * 0.08f))
            Line(sub, iosStyle((u * 0.16f).sp(), 700, Ios.Rounded, 0f), Ios.Secondary)
        }
    }
}

// ---------------- Sunlight ----------------

/** The time over a soft glow that follows the sun: low and orange at dawn and dusk, high and yellow at noon, indigo at night. */
@Composable
fun SunlightClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    val minutes = now.hour * 60 + now.minute
    val dayT = (minutes - 360) / 720f // 0 at 06:00, 1 at 18:00
    val isDay = dayT in 0f..1f
    val height = if (isDay) sin(PI * dayT).toFloat() else 0.25f // 0 = horizon, 1 = zenith
    val glow = if (isDay) lerp(Ios.Orange, Ios.Yellow, height) else Ios.Indigo
    Box(Modifier.size(u * 4.2f, u * 2.4f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height * (0.78f - 0.5f * height)
            val radius = size.height * 0.62f
            drawCircle(
                Brush.radialGradient(
                    listOf(glow.copy(alpha = 0.55f), glow.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset(size.width / 2, cy),
                    radius = radius,
                ),
                radius = radius,
                center = Offset(size.width / 2, cy),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Line(formatHm(now, s.use24h), iosStyle(u.sp(), 600, tracking = -0.03f), Ios.Label)
            val sub = listOfNotNull(
                if (s.showDate) iosDate(now) else null,
                if (!s.use24h) amPm(now) else null,
            ).joinToString("  ·  ")
            if (sub.isNotEmpty()) {
                Spacer(Modifier.height(u * 0.08f))
                Line(sub, iosStyle((u * 0.15f).sp(), 600, Ios.Text, 0f), Color.White.copy(alpha = 0.75f))
            }
        }
    }
}

// ---------------- Rings ----------------

/** Activity-style rings: hours (red), minutes (green), seconds (cyan), with the time in the centre. */
@Composable
fun RingsClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    val d = u * 2.6f
    if (wide && s.showDate) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RingsDial(now, s, d)
            Spacer(Modifier.width(d * 0.07f))
            CalendarCard(now.toLocalDate(), d)
        }
    } else {
        RingsDial(now, s, d)
    }
}

@Composable
private fun RingsDial(now: LocalDateTime, s: AppSettings, d: Dp) {
    Box(Modifier.size(d), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sec = now.second
            val minuteF = now.minute + sec / 60f
            val hourP = if (s.use24h) (now.hour + minuteF / 60f) / 24f else ((now.hour % 12) + minuteF / 60f) / 12f
            val rings = buildList {
                add(hourP to Ios.RingRed)
                add(minuteF / 60f to Ios.RingGreen)
                if (s.showSeconds) add(sec / 60f to Ios.RingCyan)
            }
            val stroke = size.minDimension * 0.085f
            var inset = stroke / 2 // arcs are drawn on the stroke's centre line
            rings.forEach { (p, color) ->
                val sz = size.minDimension - inset * 2
                val topLeft = Offset(inset, inset)
                drawArc(color.copy(alpha = 0.22f), 0f, 360f, false, topLeft, Size(sz, sz), style = Stroke(stroke))
                drawArc(
                    color, -90f, 360f * p.coerceIn(0.002f, 1f), false, topLeft, Size(sz, sz),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
                inset += stroke * 1.12f
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Line(formatHm(now, s.use24h), iosStyle((d * 0.15f).sp(), 700, tracking = -0.03f), Ios.Label)
            if (!s.use24h) Line(amPm(now), iosStyle((d * 0.05f).sp(), 700, Ios.Text, 0.03f), Ios.Secondary)
        }
    }
}

// ---------------- Words ----------------

@Composable
fun WordsClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    val p = WordTime.phrase(now.hour, now.minute)
    val size = u * 0.55f
    Column(horizontalAlignment = Alignment.Start) {
        Line("It's", iosStyle(size.sp(), 600, tracking = -0.025f), Ios.Secondary)
        if (p.lead.isNotEmpty()) Line(p.lead, iosStyle(size.sp(), 700, tracking = -0.025f), Ios.Label)
        Row(verticalAlignment = Alignment.Bottom) {
            Line(p.hour, iosStyle(size.sp(), 800, tracking = -0.025f), accent)
            if (p.suffix.isNotEmpty()) Line(" ${p.suffix}", iosStyle(size.sp(), 700, tracking = -0.025f), Ios.Label)
        }
        Spacer(Modifier.height(size * 0.35f))
        val exact = listOfNotNull(
            formatHm(now, s.use24h) + if (s.use24h) "" else " ${amPm(now)}",
            if (s.showDate) iosDate(now) else null,
        ).joinToString("  ·  ")
        Line(exact, iosStyle((size * 0.26f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
    }
}

// ---------------- World ----------------

private val WORLD_CITIES = listOf("Europe/London", "America/New_York", "Asia/Tokyo")

/** World Clock widgets: here plus three cities, with white dials in daytime and black at night. */
@Composable
fun WorldClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    val here = ZoneId.systemDefault()
    val instant = now.atZone(here)
    val zones = (listOf(here.id) + WORLD_CITIES).distinct().take(4).map { ZoneId.of(it) }
    val cards: List<@Composable () -> Unit> = zones.map { z -> { WorldCard(instant, z, z == here, s, accent, u) } }
    if (wide) {
        Row(horizontalArrangement = Arrangement.spacedBy(u * 0.14f)) { cards.forEach { it() } }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(u * 0.14f)) {
            cards.chunked(2).forEach { pair -> Row(horizontalArrangement = Arrangement.spacedBy(u * 0.14f)) { pair.forEach { it() } } }
        }
    }
}

@Composable
private fun WorldCard(here: ZonedDateTime, zone: ZoneId, isHere: Boolean, s: AppSettings, accent: Color, u: Dp) {
    val t = here.withZoneSameInstant(zone)
    val city = if (isHere) "Here" else zone.id.substringAfterLast('/').replace('_', ' ')
    val dayDiff = t.toLocalDate().toEpochDay() - here.toLocalDate().toEpochDay()
    val rel = when {
        dayDiff > 0 -> "Tomorrow"
        dayDiff < 0 -> "Yesterday"
        else -> "Today"
    }
    val offsetMin = (t.offset.totalSeconds - here.offset.totalSeconds) / 60
    val offset = if (offsetMin == 0) "" else {
        val sign = if (offsetMin > 0) "+" else "−"
        val h = abs(offsetMin) / 60
        val m = abs(offsetMin) % 60
        ", $sign$h" + (if (m != 0) ":%02d".format(m) else "") + "h"
    }
    val day = t.hour in 6..17
    IosCard(Modifier.size(u * 1.6f, u * 2.3f), corner = u * 0.24f) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(u * 0.12f)) {
            IosDial(t.toLocalDateTime(), accent, Modifier.size(u * 1.1f), light = day, showSeconds = s.showSeconds)
            Spacer(Modifier.height(u * 0.14f))
            Line(city, iosStyle((u * 0.15f).sp(), 600, Ios.Text, 0f), Ios.Label)
            Spacer(Modifier.height(u * 0.03f))
            Line(rel + offset, iosStyle((u * 0.105f).sp(), 500, Ios.Text, 0f), Ios.Secondary)
            Spacer(Modifier.height(u * 0.06f))
            val hm = if (s.use24h) "%02d:%02d".format(t.hour, t.minute) else "%d:%02d".format(hour12(t.hour), t.minute)
            Line(hm + if (s.use24h) "" else " " + (if (t.hour < 12) "AM" else "PM"), iosStyle((u * 0.2f).sp(), 600), Ios.Label)
        }
    }
}

// ---------------- Widgets ----------------

/** StandBy-style widget pair: a time card, plus the Pomodoro timer when active or the calendar otherwise. */
@Composable
fun WidgetsClock(now: LocalDateTime, s: AppSettings, accent: Color, wide: Boolean, u: Dp = FACE_UNIT) {
    val pomodoro by PomodoroController.state.collectAsStateWithLifecycle()
    val d = u * 2.6f
    val timeCard: @Composable () -> Unit = {
        IosCard(Modifier.size(d * 1.3f, d), corner = d * 0.14f) {
            Column(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(horizontal = d * 0.1f),
            ) {
                Line(
                    now.format(java.time.format.DateTimeFormatter.ofPattern("EEEE", java.util.Locale.getDefault())).uppercase(),
                    iosStyle((d * 0.065f).sp(), 700, Ios.Text, 0.03f),
                    Ios.Red,
                )
                Spacer(Modifier.height(d * 0.03f))
                Line(formatHm(now, s.use24h), iosStyle((d * 0.42f).sp(), 700, tracking = -0.035f), Ios.Label)
                Spacer(Modifier.height(d * 0.04f))
                val sub = listOfNotNull(
                    now.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.getDefault())),
                    if (!s.use24h) amPm(now) else null,
                    if (s.showSeconds) ":%02d".format(now.second) else null,
                ).joinToString("  ·  ")
                Line(sub, iosStyle((d * 0.07f).sp(), 600, Ios.Text, 0f), Ios.Secondary)
            }
        }
    }
    val sideCard: @Composable () -> Unit = {
        if (!pomodoro.untouched) PomodoroCard(pomodoro, System.currentTimeMillis(), accent, d)
        else CalendarCard(now.toLocalDate(), d)
    }
    if (wide) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            timeCard()
            Spacer(Modifier.width(d * 0.07f))
            sideCard()
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            timeCard()
            Spacer(Modifier.height(d * 0.07f))
            sideCard()
        }
    }
}
