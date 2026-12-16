package com.homelab.deskcam.music

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.homelab.deskcam.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lyrics from LRCLIB (https://lrclib.net), a free, open lyrics database. Only the track name,
 * artist, album and duration are sent.
 */
object LyricsRepository {
    private const val BASE = "https://lrclib.net/api"
    private val cache = LruCache<String, Lyrics>(50)

    suspend fun lyricsFor(track: NowPlaying): Lyrics = withContext(Dispatchers.IO) {
        if (track.isEpisode) return@withContext Lyrics.None
        cache.get(track.id)?.let { return@withContext it }
        val durationSec = (track.durationMs / 1000.0).takeIf { it > 0 }
        var lyrics: Lyrics = Lyrics.None
        val candidates = TitleCleanup.candidates(track.title, track.artists)
        // Real word-by-word timings first, if a matching song has them.
        if (SettingsRepository.settings.value.wordLyrics) {
            for ((title, artist) in candidates) {
                val words = runCatching { WordLyrics.find(title, artist, track.durationMs) }
                    .onFailure { android.util.Log.w("Lyrics", "Word lyrics failed: ${it.message}") }
                    .getOrNull()
                if (words != null) {
                    android.util.Log.i("Lyrics", "Word-timed lyrics for $title (${words.size} lines)")
                    cache.put(track.id, Lyrics.Synced(words))
                    return@withContext Lyrics.Synced(words)
                }
            }
        }
        for ((title, artist) in candidates) {
            lyrics = lookup(title, artist, track.album, durationSec)
            if (lyrics != Lyrics.None) break
        }
        cache.put(track.id, lyrics)
        lyrics
    }

    private fun lookup(title: String, artist: String, album: String, durationSec: Double?): Lyrics {
        if (durationSec != null && artist.isNotEmpty()) {
            val get = Http.request(
                "$BASE/get?" + Http.form(
                    "track_name" to title,
                    "artist_name" to artist,
                    "album_name" to album,
                    "duration" to Math.round(durationSec).toString(),
                )
            )
            when (get.code) {
                200 -> LrclibParse.get(get.body).let { if (it != Lyrics.None) return it }
                404 -> Unit
                else -> throw java.io.IOException("LRCLIB HTTP ${get.code}") // don't cache a server error as "no lyrics"
            }
        }
        val params = if (artist.isNotEmpty()) arrayOf("track_name" to title, "artist_name" to artist) else arrayOf("q" to title)
        val search = Http.request("$BASE/search?" + Http.form(*params))
        if (search.code != 200) throw java.io.IOException("LRCLIB HTTP ${search.code}")
        return LrclibParse.search(search.body, durationSec)
    }
}

/**
 * PC apps (browsers, YouTube) often report titles like "Queen - Bohemian Rhapsody (Official Video)"
 * with the channel as the artist. This produces cleaner (title, artist) guesses to try in order.
 */
object TitleCleanup {
    private val noise = Regex(
        """\s*[(\[][^)\]]*(official|video|audio|lyrics?|lyric video|visuali[sz]er|remaster(ed)?|hd|4k|mv|live)[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val feat = Regex("""\s*[(\[]?\s*(feat\.?|ft\.?|featuring)\s.*$""", RegexOption.IGNORE_CASE)

    fun clean(title: String): String = title.replace(noise, "").replace(feat, "").replace(Regex("\\s+"), " ").trim()

    fun cleanArtist(artist: String): String = artist.substringBefore(",")
        .removeSuffix(" - Topic").replace(Regex("(?i)\\s*(VEVO|Official)$"), "").trim()

    fun candidates(title: String, artists: String): List<Pair<String, String>> {
        val t = clean(title)
        val a = cleanArtist(artists)
        val out = linkedSetOf(title.trim() to artists.substringBefore(",").trim(), t to a)
        // "Artist - Title" in the title itself (common on YouTube).
        val dash = Regex("\\s[-–—]\\s").find(t)
        if (dash != null) {
            val left = t.substring(0, dash.range.first).trim()
            val right = t.substring(dash.range.last + 1).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) {
                out += right to left
                out += left to right
            }
        }
        return out.filter { it.first.isNotEmpty() }
    }
}

/** Album art, downloaded and downsampled to about [TARGET_PX], with a small memory cache. */
object ArtCache {
    private const val TARGET_PX = 600
    private val cache = LruCache<String, ImageBitmap>(8)

    suspend fun load(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        cache.get(url)?.let { return@withContext it }
        decode(Http.bytes(url))?.also { cache.put(url, it) }
    }

    /** Decodes image bytes (JPEG/PNG), downsampled to about [TARGET_PX]. */
    fun decode(bytes: ByteArray): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= TARGET_PX) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?.asImageBitmap()
    }
}
