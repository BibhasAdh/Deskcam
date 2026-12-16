package com.homelab.deskcam.music

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Debug builds only: shows a sample track on the Music face without a Spotify login, to check the
 * layout and lyric sync. Lyrics still come from LRCLIB.
 *
 *   adb shell am broadcast -n com.homelab.deskcam/.music.PreviewMusicReceiver \
 *     --es title "Bohemian Rhapsody" --es artist Queen --es album "A Night at the Opera" \
 *     --el duration 355000 --el progress 60000 [--ez playing false] [--es art <https url>]
 */
class PreviewMusicReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "Bohemian Rhapsody"
        val artist = intent.getStringExtra("artist") ?: "Queen"
        NowPlayingController.preview(
            NowPlaying(
                id = "preview:$title|$artist",
                title = title,
                artists = artist,
                album = intent.getStringExtra("album") ?: "A Night at the Opera",
                artUrl = intent.getStringExtra("art"),
                durationMs = intent.getLongExtra("duration", 355_000),
                progressMs = intent.getLongExtra("progress", 0),
                isPlaying = intent.getBooleanExtra("playing", true),
                isEpisode = false,
                receivedAtMs = System.currentTimeMillis(),
            )
        )
    }
}
