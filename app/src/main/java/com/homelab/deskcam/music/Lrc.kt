package com.homelab.deskcam.music

/** One word of a lyric line, sung from [startMs] until [endMs]. [text] includes its trailing space. */
data class LyricWord(val text: String, val startMs: Long, val endMs: Long)

/**
 * One timed lyric line. [text] may be empty (an instrumental gap). [words] holds real per-word
 * timings when the source had them ("enhanced LRC"); otherwise it is empty and [Lrc.wordsFor]
 * estimates them.
 */
data class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord> = emptyList())

/** Parser for LRC-format synced lyrics, as returned by LRCLIB, including enhanced (word-timed) LRC. */
object Lrc {
    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    /** Estimated words never last longer than this, so a line followed by a long pause doesn't crawl. */
    private const val MAX_MS_PER_CHAR = 110L
    private const val MIN_LINE_MS = 600L

    private fun toMs(min: String, sec: String, frac: String): Long {
        val fracMs = when (frac.length) {
            0 -> 0L
            1 -> frac.toLong() * 100
            2 -> frac.toLong() * 10
            else -> frac.toLong()
        }
        return min.toLong() * 60_000 + sec.toLong() * 1000 + fracMs
    }

    fun parse(lrc: String): List<LyricLine> {
        // A positive offset makes the lyrics appear earlier.
        val offset = offsetTag.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val out = ArrayList<LyricLine>()
        for (raw in lrc.lineSequence()) {
            val line = raw.trim()
            var pos = 0
            val times = ArrayList<Long>(1)
            while (true) {
                val m = timeTag.matchAt(line, pos) ?: break
                val (min, sec, frac) = m.destructured
                times += toMs(min, sec, frac)
                pos = m.range.last + 1
            }
            if (times.isEmpty()) continue // metadata tags such as [ar:], [ti:], [offset:] and plain text
            val body = line.substring(pos)
            val words = parseWords(body, offset)
            val text = if (words.isNotEmpty()) words.joinToString("") { it.text }.trim() else body.trim()
            times.forEach { t ->
                val shift = (t - offset).coerceAtLeast(0) - (words.firstOrNull()?.startMs ?: 0)
                // Repeated lines ([t1][t2]text) reuse word timings relative to each start time.
                val w = if (words.isEmpty() || times.size == 1) words
                else words.map { it.copy(startMs = it.startMs + shift, endMs = it.endMs + shift) }
                out += LyricLine((t - offset).coerceAtLeast(0), text, w)
            }
        }
        out.sortBy { it.timeMs }
        return out
    }

    /** Words from an enhanced-LRC body such as `<00:01.00>Hello <00:01.50>world<00:02.10>`. */
    private fun parseWords(body: String, offset: Long): List<LyricWord> {
        val tags = wordTag.findAll(body).toList()
        if (tags.isEmpty()) return emptyList()
        val words = ArrayList<LyricWord>()
        for ((i, m) in tags.withIndex()) {
            val start = (toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3]) - offset).coerceAtLeast(0)
            val textEnd = if (i + 1 < tags.size) tags[i + 1].range.first else body.length
            val text = body.substring(m.range.last + 1, textEnd)
            if (text.isBlank()) continue // a closing tag that only marks the end of the previous word
            val end = if (i + 1 < tags.size) {
                (toMs(tags[i + 1].groupValues[1], tags[i + 1].groupValues[2], tags[i + 1].groupValues[3]) - offset)
                    .coerceAtLeast(start)
            } else {
                start + 500
            }
            words += LyricWord(text, start, end)
        }
        return words
    }

    /**
     * Word timings for line [index]: the real ones if the lyrics had them, otherwise estimated by
     * spreading the line's time across its words in proportion to their length.
     */
    fun wordsFor(lines: List<LyricLine>, index: Int): List<LyricWord> {
        val line = lines.getOrNull(index) ?: return emptyList()
        if (line.words.isNotEmpty()) return line.words
        if (line.text.isBlank()) return emptyList()
        val pieces = Regex("""\S+\s*""").findAll(line.text).map { it.value }.toList()
        val next = lines.getOrNull(index + 1)?.timeMs ?: (line.timeMs + 5_000)
        val chars = line.text.length
        val duration = (next - line.timeMs).coerceIn(MIN_LINE_MS, maxOf(MIN_LINE_MS, chars * MAX_MS_PER_CHAR))
        // Leave a short breath before the next line starts.
        val sung = (duration * 0.92).toLong()
        val totalWeight = pieces.sumOf { it.trim().length + 1 }.toDouble()
        var t = line.timeMs.toDouble()
        return pieces.map { p ->
            val d = sung * (p.trim().length + 1) / totalWeight
            LyricWord(p, t.toLong(), (t + d).toLong()).also { t += d }
        }
    }

    /** Index of the line being sung at [positionMs], or -1 before the first line. */
    fun indexAt(lines: List<LyricLine>, positionMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
