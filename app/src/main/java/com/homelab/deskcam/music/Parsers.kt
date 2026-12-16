package com.homelab.deskcam.music

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlin.math.abs

/*
 * JSON parsing with Gson's tree API (no reflection, so it survives R8 and runs in JVM unit tests).
 */

private fun JsonObject.obj(name: String): JsonObject? = get(name)?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonObject.arr(name: String): JsonArray? = get(name)?.takeIf { it.isJsonArray }?.asJsonArray
private fun JsonObject.str(name: String): String? = get(name)?.takeIf { it.isJsonPrimitive }?.asString
private fun JsonObject.long(name: String): Long? = get(name)?.takeIf { it.isJsonPrimitive }?.asNumber?.toLong()
private fun JsonObject.double(name: String): Double? = get(name)?.takeIf { it.isJsonPrimitive }?.asNumber?.toDouble()
private fun JsonObject.bool(name: String): Boolean? = get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean

/** The image closest to [target] px wide (Spotify lists 640, 300 and 64 px versions). */
private fun bestImage(images: JsonArray?, target: Int = 640): String? =
    images?.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
        ?.minByOrNull { abs((it.long("width") ?: target.toLong()) - target) }
        ?.str("url")

object SpotifyParse {
    /**
     * Parses a `/me/player/currently-playing` reply. Returns null when there is no item
     * (for example an advert, or a local file with no details).
     */
    fun nowPlaying(json: String, receivedAtMs: Long): NowPlaying? {
        val root = JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val item = root.obj("item") ?: return null
        val episode = root.str("currently_playing_type") == "episode" || item.str("type") == "episode"
        val title = item.str("name") ?: return null
        val artists: String
        val album: String
        val art: String?
        if (episode) {
            val show = item.obj("show")
            artists = show?.str("publisher") ?: show?.str("name") ?: ""
            album = show?.str("name") ?: ""
            art = bestImage(item.arr("images")) ?: bestImage(show?.arr("images"))
        } else {
            artists = item.arr("artists")
                ?.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject?.str("name") }
                ?.joinToString(", ") ?: ""
            album = item.obj("album")?.str("name") ?: ""
            art = bestImage(item.obj("album")?.arr("images"))
        }
        return NowPlaying(
            id = item.str("id") ?: item.str("uri") ?: "$title|$artists",
            title = title,
            artists = artists,
            album = album,
            artUrl = art,
            durationMs = item.long("duration_ms") ?: 0,
            progressMs = root.long("progress_ms") ?: 0,
            isPlaying = root.bool("is_playing") ?: false,
            isEpisode = episode,
            receivedAtMs = receivedAtMs,
        )
    }

    data class Token(val accessToken: String, val expiresInSec: Long, val refreshToken: String?)

    fun token(json: String): Token? {
        val o = JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val access = o.str("access_token") ?: return null
        return Token(access, o.long("expires_in") ?: 3600, o.str("refresh_token"))
    }

    /** The `error` field of an OAuth error reply, such as "invalid_grant". */
    fun error(json: String): String? = runCatching {
        JsonParser.parseString(json).asJsonObject.let { o ->
            o.str("error") ?: o.obj("error")?.str("message")
        }
    }.getOrNull()
}

object LrclibParse {
    /** Lyrics from one LRCLIB record (the `/api/get` reply). */
    fun record(o: JsonObject): Lyrics {
        if (o.bool("instrumental") == true) return Lyrics.Instrumental
        o.str("syncedLyrics")?.takeIf { it.isNotBlank() }?.let { synced ->
            val lines = Lrc.parse(synced)
            if (lines.isNotEmpty()) return Lyrics.Synced(lines)
        }
        o.str("plainLyrics")?.takeIf { it.isNotBlank() }?.let { return Lyrics.Plain(it.trim()) }
        return Lyrics.None
    }

    fun get(json: String): Lyrics =
        JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject?.let(::record) ?: Lyrics.None

    /**
     * Picks the best result of `/api/search`: only records whose duration is within [toleranceSec]
     * of the track's (when known), preferring synced lyrics, then plain, then instrumental.
     */
    fun search(json: String, durationSec: Double?, toleranceSec: Double = 3.0): Lyrics {
        val arr = JsonParser.parseString(json).takeIf { it.isJsonArray }?.asJsonArray ?: return Lyrics.None
        val candidates = arr.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
            .filter { o ->
                val d = o.double("duration")
                durationSec == null || d == null || abs(d - durationSec) <= toleranceSec
            }
            .map(::record)
        return candidates.firstOrNull { it is Lyrics.Synced }
            ?: candidates.firstOrNull { it is Lyrics.Plain }
            ?: candidates.firstOrNull { it is Lyrics.Instrumental }
            ?: Lyrics.None
    }
}
