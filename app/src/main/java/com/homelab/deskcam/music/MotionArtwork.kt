package com.homelab.deskcam.music

import android.content.Context
import android.util.Log
import android.util.LruCache
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer

/**
 * Apple Music "motion artwork": the looping album-cover videos Apple Music shows on the iPhone
 * lock screen and in Now Playing. Only some albums have one.
 *
 * Lookup, all public and without an account:
 * 1. the iTunes Search API finds the song's album id;
 * 2. the album's public music.apple.com page lists the motion artwork's HLS playlist;
 * 3. the playlist's H.264 variant is one fragmented MP4 file, downloaded once and cached.
 *
 * Only the song title and artist are sent to Apple.
 */
object MotionArtwork {
    private const val TAG = "MotionArt"
    private const val MAX_FILE_BYTES = 40L * 1024 * 1024
    private const val KEEP_FILES = 12

    private lateinit var dir: File

    /** Album lookups by "title|artist": the video file, or null if that album has none. */
    private val memo = LruCache<String, Result>(100)

    private class Result(val file: File?)

    fun init(context: Context) {
        dir = File(context.cacheDir, "motion").apply { mkdirs() }
    }

    /** The motion artwork video for [t], downloading it if needed, or null if it has none. */
    @Throws(IOException::class)
    fun videoFor(t: NowPlaying): File? {
        if (t.isEpisode || t.title.isBlank()) return null
        val key = "${t.title}|${t.artists}"
        memo.get(key)?.let { r -> if (r.file == null || r.file.exists()) return r.file }
        val file = lookup(t)
        memo.put(key, Result(file))
        return file
    }

    private fun lookup(t: NowPlaying): File? {
        val title = TitleCleanup.clean(t.title)
        val artist = TitleCleanup.cleanArtist(t.artists)
        val term = Http.enc("$artist $title".trim())
        val search = Http.request("https://itunes.apple.com/search?term=$term&entity=song&limit=15")
        if (search.code != 200) throw IOException("iTunes search HTTP ${search.code}")
        val albumId = MotionParse.pickAlbum(search.body, title, artist, t.album) ?: run {
            Log.i(TAG, "No Apple Music match for $title / $artist")
            return null
        }
        File(dir, "$albumId.mp4").takeIf { it.exists() }?.let { it.setLastModified(System.currentTimeMillis()); return it }

        val page = Http.request("https://music.apple.com/us/album/$albumId", timeoutMs = 15_000)
        if (page.code != 200) throw IOException("Apple Music page HTTP ${page.code}")
        val master = MotionParse.videoFromPage(page.body) ?: run {
            Log.i(TAG, "Album $albumId has no motion artwork")
            return null
        }
        val masterBody = Http.request(master).also { if (it.code != 200) throw IOException("playlist HTTP ${it.code}") }.body
        val variant = MotionParse.pickVariant(masterBody, master) ?: return null
        val variantBody = Http.request(variant).also { if (it.code != 200) throw IOException("variant HTTP ${it.code}") }.body
        val mp4 = MotionParse.mp4FromVariant(variantBody, variant) ?: return null
        val out = File(dir, "$albumId.mp4")
        download(mp4, out)
        Log.i(TAG, "Motion artwork for $title: ${out.length() / 1024} KB")
        trim()
        return out
    }

    private fun download(url: String, out: File) {
        val tmp = File(out.path + ".part")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", Http.USER_AGENT)
            if (c.responseCode != 200) throw IOException("video HTTP ${c.responseCode}")
            if (c.contentLengthLong > MAX_FILE_BYTES) throw IOException("video too large")
            c.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_FILE_BYTES) throw IOException("video too large")
                        output.write(buf, 0, n)
                    }
                }
            }
            if (!tmp.renameTo(out)) throw IOException("can't save video")
        } finally {
            c.disconnect()
            tmp.delete()
        }
    }

    /** Keeps only the most recently used videos. */
    private fun trim() {
        val files = dir.listFiles { f -> f.name.endsWith(".mp4") }?.sortedByDescending { it.lastModified() } ?: return
        files.drop(KEEP_FILES).forEach { it.delete() }
    }
}

/** Pure parsing for [MotionArtwork], unit-tested on the JVM. */
object MotionParse {
    private val motionVideo = Regex(
        """"(?:motionDetailSquare|motionSquareVideo1x1)"\s*:\s*\{.{0,2000}?"video"\s*:\s*"(https://[^"]+?\.m3u8)"""",
        RegexOption.DOT_MATCHES_ALL,
    )

    fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    /**
     * Album id of the best iTunes Search (entity=song) result for this song: the title and artist
     * must match; an album name that matches too wins.
     */
    fun pickAlbum(json: String, title: String, artist: String, album: String): Long? {
        val results = runCatching { JsonParser.parseString(json).asJsonObject.getAsJsonArray("results") }.getOrNull() ?: return null
        val t = norm(title)
        val a = norm(artist)
        val al = norm(TitleCleanup.clean(album))
        var best: Long? = null
        var bestScore = 0
        for (e in results) {
            val o = e.asJsonObject
            val track = norm(TitleCleanup.clean(o.get("trackName")?.asString ?: continue))
            val art = norm(o.get("artistName")?.asString ?: continue)
            val id = o.get("collectionId")?.asLong ?: continue
            val coll = norm((o.get("collectionName")?.asString ?: "").removeSuffix(" - Single").removeSuffix(" - EP"))
            if (track != t) continue
            if (a.isNotEmpty() && !art.contains(a) && !a.contains(art)) continue
            var score = 2
            if (art == a) score += 1
            if (al.isNotEmpty() && coll == al) score += 3
            if (score > bestScore) {
                best = id
                bestScore = score
            }
        }
        return best
    }

    /** The motion artwork's HLS playlist URL from an album page, or null if the album has none. */
    fun videoFromPage(html: String): String? =
        motionVideo.find(html)?.groupValues?.get(1)?.replace("\\u002F", "/")?.replace("\\/", "/")

    /**
     * From an HLS master playlist: the H.264 variant whose size is closest to 768 px (above 600 px),
     * lowest bitrate first. H.264 because every Android phone can decode it.
     */
    fun pickVariant(master: String, masterUrl: String): String? {
        val lines = master.lines()
        data class V(val size: Int, val bandwidth: Long, val uri: String)
        val variants = ArrayList<V>()
        for ((i, line) in lines.withIndex()) {
            if (!line.startsWith("#EXT-X-STREAM-INF:")) continue
            if (!Regex("""CODECS="[^"]*avc1""").containsMatchIn(line)) continue
            val size = Regex("""RESOLUTION=(\d+)x(\d+)""").find(line)?.groupValues?.get(1)?.toInt() ?: continue
            val bw = Regex("""(?:^|[:,])BANDWIDTH=(\d+)""").find(line)?.groupValues?.get(1)?.toLong() ?: Long.MAX_VALUE
            val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim() ?: continue
            variants += V(size, bw, resolve(masterUrl, uri))
        }
        val big = variants.filter { it.size >= 600 }.ifEmpty { variants }
        return big.minWithOrNull(compareBy<V> { kotlin.math.abs(it.size - 768) }.thenBy { it.bandwidth })?.uri
    }

    /** The single MP4 file a byte-range HLS media playlist reads from. */
    fun mp4FromVariant(playlist: String, variantUrl: String): String? {
        val map = Regex("""#EXT-X-MAP:URI="([^"]+)"""").find(playlist)?.groupValues?.get(1)
        val file = map ?: playlist.lines().firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim() ?: return null
        if (!file.substringBefore('?').endsWith(".mp4")) return null
        // Every segment must come from that one file, or downloading it alone isn't enough.
        val segments = playlist.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.trim() }.toSet()
        if (segments.any { it != file }) return null
        return resolve(variantUrl, file)
    }

    private fun resolve(base: String, ref: String): String =
        if (ref.startsWith("http")) ref else base.substring(0, base.lastIndexOf('/') + 1) + ref
}
