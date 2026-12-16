package com.homelab.deskcam.music

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

class PcLinkTest {
    @Test
    fun parsesUpdateWithArt() {
        val art = byteArrayOf(1, 2, 3)
        val u = PcParse.update(
            """{"title":"Song","artist":"Band","album":"LP","durationMs":200000,"positionMs":1500,"playing":true,""" +
                """"app":"Spotify.exe","art":"${Base64.getEncoder().encodeToString(art)}"}""",
            receivedAtMs = 42,
        )
        val t = u.track!!
        assertEquals("pc:Song|Band|LP", t.id)
        assertEquals(200_000L, t.durationMs)
        assertEquals(1_500L, t.progressMs)
        assertTrue(t.isPlaying)
        assertEquals(42L, t.receivedAtMs)
        assertArrayEquals(art, u.art)
        assertEquals("Spotify.exe", u.app)
    }

    @Test
    fun emptyTitleMeansNothingPlaying() {
        assertNull(PcParse.update("""{"title":"","playing":false}""", 0).track)
    }

    @Test
    fun serverChecksKeyAndForwardsUpdates() {
        var received: PcUpdate? = null
        val server = PcLinkServer(0, key = { "ABC123" }) { received = it; true }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.boundPort}"
            assertEquals(200, get("$base/ping").first)

            val body = """{"title":"Ünïcode ✓","artist":"A","playing":true,"positionMs":5}"""
            assertEquals(403, post("$base/nowplaying", body, "WRONG").first)
            assertNull(received)

            val (code, reply) = post("$base/nowplaying", body, "abc123") // key is case-insensitive
            assertEquals(200, code)
            assertTrue(reply.contains("\"needArt\":true"))
            assertEquals("Ünïcode ✓", received!!.track!!.title) // UTF-8 body read by bytes, not chars

            assertEquals(400, post("$base/nowplaying", "not json", "ABC123").first)
            assertEquals(404, get("$base/other").first)
        } finally {
            server.stop()
        }
    }

    @Test
    fun titleCleanupMakesUsefulGuesses() {
        assertEquals("Bohemian Rhapsody", TitleCleanup.clean("Bohemian Rhapsody (Official Video Remastered)"))
        assertEquals("Song", TitleCleanup.clean("Song [Lyrics] feat. Someone"))
        assertEquals("Queen", TitleCleanup.cleanArtist("Queen - Topic"))
        assertEquals("Queen", TitleCleanup.cleanArtist("QueenVEVO"))
        val c = TitleCleanup.candidates("Queen - Bohemian Rhapsody (Official Video)", "Queen Official")
        assertTrue(c.contains("Bohemian Rhapsody" to "Queen"))
    }

    private fun get(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.responseCode to ((if (c.responseCode >= 400) c.errorStream else c.inputStream)?.readBytes()?.decodeToString() ?: "")
        } finally {
            c.disconnect()
        }
    }

    private fun post(url: String, body: String, key: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("X-DeskCam-Key", key)
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toByteArray()) }
            c.responseCode to ((if (c.responseCode >= 400) c.errorStream else c.inputStream)?.readBytes()?.decodeToString() ?: "")
        } finally {
            c.disconnect()
        }
    }
}
