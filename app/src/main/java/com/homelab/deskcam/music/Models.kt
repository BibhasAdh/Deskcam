package com.homelab.deskcam.music

import androidx.compose.ui.graphics.ImageBitmap

/** What the Spotify account is playing, as of [receivedAtMs]. */
data class NowPlaying(
    val id: String,
    val title: String,
    val artists: String,
    val album: String,
    val artUrl: String?,
    val durationMs: Long,
    val progressMs: Long,
    val isPlaying: Boolean,
    val isEpisode: Boolean,
    val receivedAtMs: Long,
) {
    /** Playback position at [nowMs]: advances while playing, frozen while paused, never past the end. */
    fun positionAt(nowMs: Long): Long {
        val p = if (isPlaying) progressMs + (nowMs - receivedAtMs).coerceAtLeast(0) else progressMs
        return if (durationMs > 0) p.coerceIn(0, durationMs) else p.coerceAtLeast(0)
    }
}

sealed interface Lyrics {
    data class Synced(val lines: List<LyricLine>) : Lyrics
    data class Plain(val text: String) : Lyrics
    data object Instrumental : Lyrics
    data object None : Lyrics
}

sealed interface MusicState {
    /** Spotify is not connected (no Client ID or not signed in). */
    data object Disconnected : MusicState

    /** Connected, but Spotify refuses the request or can't be reached. */
    data class Problem(val message: String) : MusicState

    /** Connected, but nothing is playing on the account. */
    data object Idle : MusicState

    /**
     * [lyrics] and [art] are null while they are still loading. [motion] is the album's Apple Music
     * motion artwork video, if it has one and it has been downloaded.
     */
    data class Playing(
        val track: NowPlaying,
        val lyrics: Lyrics?,
        val art: ImageBitmap?,
        val motion: java.io.File? = null,
    ) : MusicState
}
