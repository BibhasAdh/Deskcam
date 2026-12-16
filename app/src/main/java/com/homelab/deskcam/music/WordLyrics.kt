package com.homelab.deskcam.music

import com.google.gson.JsonParser

/**
 * Real word-by-word timings from NetEase Cloud Music's public lyrics API ("yrc" lyrics), which
 * time every word for many songs. No account is used; only the song title and artist are sent.
 * Songs without word timings there fall back to LRCLIB (see [LyricsRepository]).
 */
object WordLyrics {
    private const val SEARCH = "https://music.163.com/api/search/get"
    private const val LYRIC = "https://music.163.com/api/song/lyric/v1"

    /** Word-timed lines for this song, or null if none of the matching songs has word timings. */
    fun find(title: String, artist: String, durationMs: Long): List<LyricLine>? {
        val q = Http.form("s" to "$title $artist".trim(), "type" to "1", "limit" to "10")
        val search = Http.request("$SEARCH?$q")
        if (search.code != 200) return null
        for (id in Yrc.matchingSongs(search.body, title, artist, durationMs).take(4)) {
            val r = Http.request("$LYRIC?" + Http.form("id" to id.toString(), "lv" to "1", "yv" to "1", "tv" to "0"))
            if (r.code != 200) continue
            val yrc = Yrc.yrcText(r.body) ?: continue
            val lines = Yrc.parse(yrc)
            if (lines.count { it.words.isNotEmpty() } >= 3) return lines
        }
        return null
    }
}

/** Pure parsing for [WordLyrics], unit-tested on the JVM. */
object Yrc {
    private val lineTag = Regex("""^\[(\d+),(\d+)]""")
    private val wordTag = Regex("""\((\d+),(\d+),-?\d+\)""")

    /** Song ids from a NetEase search reply whose title and artist match (and length, if known). */
    fun matchingSongs(json: String, title: String, artist: String, durationMs: Long): List<Long> {
        val songs = runCatching {
            JsonParser.parseString(json).asJsonObject.getAsJsonObject("result").getAsJsonArray("songs")
        }.getOrNull() ?: return emptyList()
        val t = MotionParse.norm(title)
        val a = MotionParse.norm(artist)
        val out = ArrayList<Long>()
        for (e in songs) {
            val o = e.asJsonObject
            val name = MotionParse.norm(TitleCleanup.clean(o.get("name")?.asString ?: continue))
            if (name != t) continue
            val artists = o.getAsJsonArray("artists")?.map { MotionParse.norm(it.asJsonObject.get("name")?.asString ?: "") }.orEmpty()
            if (a.isNotEmpty() && artists.none { it.isNotEmpty() && (a.contains(it) || it.contains(a)) }) continue
            val d = o.get("duration")?.asLong ?: 0L
            if (durationMs > 0 && d > 0 && kotlin.math.abs(d - durationMs) > 4_000) continue
            out += o.get("id")?.asLong ?: continue
        }
        return out
    }

    /** The "yrc" (word-timed) lyrics text from a lyric reply, if it has one. */
    fun yrcText(json: String): String? = runCatching {
        JsonParser.parseString(json).asJsonObject.getAsJsonObject("yrc")?.get("lyric")?.asString
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * Parses yrc lines such as `[13940,2940](13940,840,0)Imagine (14780,780,0)there's`, where every
     * word has its own start and length in ms. Credit lines (JSON objects) are skipped.
     */
    fun parse(text: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            val head = lineTag.find(line) ?: continue
            val start = head.groupValues[1].toLong()
            val body = line.substring(head.range.last + 1)
            val tags = wordTag.findAll(body).toList()
            val words = ArrayList<LyricWord>()
            for ((i, m) in tags.withIndex()) {
                val end = if (i + 1 < tags.size) tags[i + 1].range.first else body.length
                var w = body.substring(m.range.last + 1, end).replace(Regex("\\s+"), " ")
                // Some files put a space on both sides of a word boundary; keep just one.
                if (words.lastOrNull()?.text?.endsWith(" ") != false) w = w.trimStart()
                if (w.isEmpty()) continue
                val ws = m.groupValues[1].toLong()
                words += LyricWord(w, ws, ws + m.groupValues[2].toLong())
            }
            val text = words.joinToString("") { it.text }.trim()
            if (text.isEmpty()) continue
            out += LyricLine(start, text, words)
        }
        out.sortBy { it.timeMs }
        return out
    }
}
