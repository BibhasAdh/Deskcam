package com.homelab.deskcam.ui.clock

/** Turns a time into a fuzzy English phrase, e.g. 10:21 → "twenty past" + "ten". Pure, so unit-testable. */
object WordTime {
    data class Phrase(
        /** "quarter past", "half past", "ten to"… or "" on the hour. */
        val lead: String,
        /** The hour word, already moved to the next hour for "… to" phrases. */
        val hour: String,
        /** "o'clock" on the hour, otherwise "". */
        val suffix: String,
    ) {
        override fun toString() = listOf(lead, hour, suffix).filter { it.isNotEmpty() }.joinToString(" ")
    }

    private val hours = listOf(
        "twelve", "one", "two", "three", "four", "five",
        "six", "seven", "eight", "nine", "ten", "eleven",
    )

    fun phrase(hour: Int, minute: Int): Phrase {
        val rounded = ((minute + 2) / 5) * 5 // nearest 5 minutes, 0..60
        val lead = when (rounded) {
            0, 60 -> ""
            5 -> "five past"
            10 -> "ten past"
            15 -> "quarter past"
            20 -> "twenty past"
            25 -> "twenty-five past"
            30 -> "half past"
            35 -> "twenty-five to"
            40 -> "twenty to"
            45 -> "quarter to"
            50 -> "ten to"
            else -> "five to"
        }
        val h = if (rounded >= 35) hour + 1 else hour
        return Phrase(lead, hours[h.mod(12)], if (lead.isEmpty()) "o'clock" else "")
    }
}
