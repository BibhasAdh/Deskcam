package com.homelab.deskcam.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The current time, updated just after each whole second. */
@Composable
fun rememberNow(): LocalDateTime {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(1000 - System.currentTimeMillis() % 1000 + 5)
        }
    }
    return now
}

/** The current epoch milliseconds, updated every [periodMs] (for smooth countdowns). */
@Composable
fun rememberNowMillis(periodMs: Long = 250): Long {
    val now by produceState(System.currentTimeMillis(), periodMs) {
        while (true) {
            value = System.currentTimeMillis()
            delay(periodMs)
        }
    }
    return now
}

fun hour12(hour: Int): Int = (hour % 12).let { if (it == 0) 12 else it }

fun formatHm(now: LocalDateTime, use24h: Boolean, padHour: Boolean = use24h): String {
    val h = if (use24h) now.hour else hour12(now.hour)
    return if (padHour) "%02d:%02d".format(h, now.minute) else "%d:%02d".format(h, now.minute)
}

fun amPm(now: LocalDateTime): String = if (now.hour < 12) "AM" else "PM"

private val dateFormatter: DateTimeFormatter
    get() = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())

fun formatDate(now: LocalDateTime): String = now.format(dateFormatter)

/** A text style for very large digits, with no extra font padding. */
fun bigDigitStyle(size: TextUnit, weight: FontWeight = FontWeight.Bold) = TextStyle(
    fontSize = size,
    lineHeight = size,
    fontWeight = weight,
    fontFeatureSettings = "tnum",
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)
