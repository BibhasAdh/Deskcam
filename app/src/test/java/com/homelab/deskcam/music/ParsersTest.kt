package com.homelab.deskcam.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersTest {
    private val track = """
        {"timestamp":1,"progress_ms":42000,"is_playing":true,"currently_playing_type":"track",
         "item":{"id":"abc","type":"track","name":"Song","duration_ms":200000,
           "artists":[{"name":"A"},{"name":"B"}],
           "album":{"name":"Album","images":[
             {"url":"https://i/640","width":640,"height":640},
             {"url":"https://i/300","width":300,"height":300},
             {"url":"https://i/64","width":64,"height":64}]}}}
    """.trimIndent()

    @Test
    fun parsesTrack() {
        val np = SpotifyParse.nowPlaying(track, receivedAtMs = 1000)!!
        assertEquals("abc", np.id)
        assertEquals("Song", np.title)
        assertEquals("A, B", np.artists)
        assertEquals("Album", np.album)
        assertEquals("https://i/640", np.artUrl)
        assertEquals(200_000L, np.durationMs)
        assertEquals(42_000L, np.progressMs)
        assertTrue(np.isPlaying)
        assertFalse(np.isEpisode)
    }

    @Test
    fun parsesEpisodeAndPausedAndMissingImages() {
        val json = """
            {"progress_ms":5,"is_playing":false,"currently_playing_type":"episode",
             "item":{"id":"ep","type":"episode","name":"Ep 1","duration_ms":60000,
               "show":{"name":"Show","publisher":"Pub","images":[]}}}
        """.trimIndent()
        val np = SpotifyParse.nowPlaying(json, 0)!!
        assertTrue(np.isEpisode)
        assertFalse(np.isPlaying)
        assertEquals("Pub", np.artists)
        assertEquals("Show", np.album)
        assertNull(np.artUrl)
    }

    @Test
    fun nullItemMeansNothingToShow() {
        assertNull(SpotifyParse.nowPlaying("""{"is_playing":true,"currently_playing_type":"ad","item":null}""", 0))
    }

    @Test
    fun parsesTokenAndError() {
        val t = SpotifyParse.token("""{"access_token":"x","expires_in":3600,"refresh_token":"r"}""")!!
        assertEquals("x", t.accessToken)
        assertEquals("r", t.refreshToken)
        assertNull(SpotifyParse.token("""{"error":"invalid_grant"}"""))
        assertEquals("invalid_grant", SpotifyParse.error("""{"error":"invalid_grant","error_description":"x"}"""))
    }

    @Test
    fun lrclibGetPrefersSyncedThenPlain() {
        val synced = LrclibParse.get("""{"instrumental":false,"plainLyrics":"a","syncedLyrics":"[00:01.00]a"}""")
        assertTrue(synced is Lyrics.Synced)
        val plain = LrclibParse.get("""{"instrumental":false,"plainLyrics":"a\nb","syncedLyrics":null}""")
        assertEquals(Lyrics.Plain("a\nb"), plain)
        assertEquals(Lyrics.Instrumental, LrclibParse.get("""{"instrumental":true,"plainLyrics":null,"syncedLyrics":null}"""))
        assertEquals(Lyrics.None, LrclibParse.get("""{"instrumental":false,"plainLyrics":"","syncedLyrics":""}"""))
    }

    @Test
    fun lrclibSearchFiltersByDuration() {
        val json = """[
            {"duration":100.0,"instrumental":false,"plainLyrics":"wrong","syncedLyrics":"[00:01.00]wrong"},
            {"duration":200.5,"instrumental":false,"plainLyrics":"right plain","syncedLyrics":null},
            {"duration":201.0,"instrumental":false,"plainLyrics":"x","syncedLyrics":"[00:01.00]right"}
        ]"""
        val l = LrclibParse.search(json, 200.0)
        assertTrue(l is Lyrics.Synced)
        assertEquals("right", (l as Lyrics.Synced).lines.single().text)
        assertEquals(Lyrics.None, LrclibParse.search("[]", 200.0))
    }

    @Test
    fun positionExtrapolatesWhilePlayingOnly() {
        val np = SpotifyParse.nowPlaying(track, receivedAtMs = 1000)!!
        assertEquals(42_000L, np.positionAt(1000))
        assertEquals(45_000L, np.positionAt(4000))
        assertEquals(200_000L, np.positionAt(10_000_000)) // capped at the track length
        assertEquals(42_000L, np.copy(isPlaying = false).positionAt(9000)) // frozen while paused
    }
}
