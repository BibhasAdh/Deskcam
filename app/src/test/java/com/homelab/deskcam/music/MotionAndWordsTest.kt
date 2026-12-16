package com.homelab.deskcam.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MotionAndWordsTest {
    @Test
    fun parsesYrcWordTimings() {
        val lines = Yrc.parse(
            """
            {"t":0,"c":[{"tx":"作词: "},{"tx":"John Lennon"}]}
            [13940,2940](13940,840,0)Imagine (14780,780,0)there's (15560,360,0)no (15920,960,0)heaven
            [20180,3330](20180,210,0)It's (20390,930,0)easy
            """.trimIndent()
        )
        assertEquals(2, lines.size)
        assertEquals("Imagine there's no heaven", lines[0].text)
        assertEquals(13_940L, lines[0].timeMs)
        assertEquals(listOf("Imagine ", "there's ", "no ", "heaven"), lines[0].words.map { it.text })
        assertEquals(LyricWord("heaven", 15_920, 16_880), lines[0].words[3])
        // A space on both sides of a word boundary collapses to one.
        assertEquals("is a baby", Yrc.parse("[0,900](0,300,0)is (300,300,0) a (600,300,0)baby")[0].text)
    }

    @Test
    fun matchesNeteaseSongsByTitleArtistAndLength() {
        val json = """{"result":{"songs":[
            {"id":1,"name":"Imagine","duration":185173,"artists":[{"name":"Some Cover Band"}]},
            {"id":2,"name":"Imagine (Remastered 2010)","duration":184000,"artists":[{"name":"John Lennon"}]},
            {"id":3,"name":"Imagine","duration":240000,"artists":[{"name":"John Lennon"}]}
        ]}}"""
        assertEquals(listOf(2L), Yrc.matchingSongs(json, "Imagine", "John Lennon", 183_000))
        assertEquals(listOf(2L, 3L), Yrc.matchingSongs(json, "Imagine", "John Lennon", 0))
    }

    @Test
    fun picksAppleAlbumForSong() {
        val json = """{"results":[
            {"trackName":"IMPULSIVE (REMIX)","artistName":"Thekidszn & Jordan Adetunji","collectionName":"IMPULSIVE (REMIX) - Single","collectionId":11},
            {"trackName":"IMPULSIVE","artistName":"Thekidszn","collectionName":"Other Album","collectionId":22},
            {"trackName":"IMPULSIVE","artistName":"Thekidszn","collectionName":"IMPULSIVE - Single","collectionId":33}
        ]}"""
        assertEquals(33L, MotionParse.pickAlbum(json, "IMPULSIVE", "Thekidszn", "IMPULSIVE"))
        assertEquals(22L, MotionParse.pickAlbum(json, "IMPULSIVE", "Thekidszn", ""))
        assertNull(MotionParse.pickAlbum(json, "Something Else", "Thekidszn", ""))
    }

    @Test
    fun findsMotionVideoAndPicksH264Variant() {
        val page = """..."videoArtwork":{"dictionary":{"motionDetailSquare":{"previewFrame":{"url":"https://x/{w}x{h}bb.{f}","width":3840},"video":"https://mvod.example/a/P1_default.m3u8"},"motionDetailTall":{}}}..."""
        assertEquals("https://mvod.example/a/P1_default.m3u8", MotionParse.videoFromPage(page))
        assertNull(MotionParse.videoFromPage("<html>no motion here</html>"))

        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2251189,CODECS="avc1.64001f",RESOLUTION=768x768
            https://cdn.example/v/P1_video_768.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1936668,CODECS="hvc1.2.20000000.L123.B0",RESOLUTION=768x768
            https://cdn.example/v/P1_hevc_768.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=289412,CODECS="avc1.64001f",RESOLUTION=360x360
            https://cdn.example/v/P1_video_360.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=8039360,CODECS="avc1.640020",RESOLUTION=1080x1080
            P1_video_1080.m3u8
        """.trimIndent()
        assertEquals("https://cdn.example/v/P1_video_768.m3u8", MotionParse.pickVariant(master, "https://mvod.example/a/P1_default.m3u8"))

        val variant = """
            #EXTM3U
            #EXT-X-MAP:URI="P1_video_768.mp4",BYTERANGE="895@0"
            #EXTINF:2.83,
            #EXT-X-BYTERANGE:622920@895
            P1_video_768.mp4
            #EXTINF:2.83,
            #EXT-X-BYTERANGE:717742@623815
            P1_video_768.mp4
        """.trimIndent()
        assertEquals("https://cdn.example/v/P1_video_768.mp4", MotionParse.mp4FromVariant(variant, "https://cdn.example/v/P1_video_768.m3u8"))
        // Separate segment files can't be fetched as one download.
        assertNull(MotionParse.mp4FromVariant("#EXTM3U\nseg1.ts\nseg2.ts", "https://cdn.example/v/x.m3u8"))
    }
}
