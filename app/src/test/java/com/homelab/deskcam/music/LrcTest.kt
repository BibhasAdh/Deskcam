package com.homelab.deskcam.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcTest {
    @Test
    fun parsesFractionFormsAndSkipsMetadata() {
        val lines = Lrc.parse(
            """
            [ar:Someone]
            [ti:Song]
            [00:01.5]one
            [00:02.25]two
            [00:03.125]three
            [01:04]four
            plain text without a tag
            """.trimIndent()
        )
        assertEquals(listOf(1500L, 2250L, 3125L, 64000L), lines.map { it.timeMs })
        assertEquals(listOf("one", "two", "three", "four"), lines.map { it.text })
    }

    @Test
    fun multipleTimestampsOnOneLineAreSorted() {
        val lines = Lrc.parse("[00:30.00][00:10.00]chorus\n[00:20.00]verse")
        assertEquals(listOf(10_000L to "chorus", 20_000L to "verse", 30_000L to "chorus"), lines.map { it.timeMs to it.text })
    }

    @Test
    fun emptyLinesAreKeptAsGaps() {
        val lines = Lrc.parse("[00:01.00]a\n[00:05.00]\n[00:09.00]b")
        assertEquals(listOf("a", "", "b"), lines.map { it.text })
    }

    @Test
    fun offsetMovesLinesEarlier() {
        val lines = Lrc.parse("[offset:+500]\n[00:02.00]x\n[00:00.20]y")
        assertEquals(listOf(0L, 1500L), lines.map { it.timeMs })
    }

    @Test
    fun parsesEnhancedWordTimings() {
        val lines = Lrc.parse("[00:01.00]<00:01.00>Hello <00:01.50>big <00:02.00>world<00:02.80>\n[00:04.00]next")
        val first = lines.first()
        assertEquals("Hello big world", first.text)
        assertEquals(listOf("Hello ", "big ", "world"), first.words.map { it.text })
        assertEquals(listOf(1000L, 1500L, 2000L), first.words.map { it.startMs })
        assertEquals(2800L, first.words.last().endMs)
        assertEquals(first.words, Lrc.wordsFor(lines, 0)) // real timings are used as they are
    }

    @Test
    fun estimatesWordTimingsInsideTheLine() {
        val lines = Lrc.parse("[00:10.00]aa bbbb\n[00:12.00]next")
        val words = Lrc.wordsFor(lines, 0)
        assertEquals(listOf("aa ", "bbbb"), words.map { it.text })
        assertEquals(10_000L, words.first().startMs)
        assertTrue(words.zipWithNext().all { (a, b) -> a.endMs <= b.startMs + 1 }) // in order, no overlap
        assertTrue(words.last().endMs <= 12_000) // finished before the next line
        assertTrue(words[1].endMs - words[1].startMs > words[0].endMs - words[0].startMs) // longer word, longer time
        // A long pause after a short line doesn't stretch the words out.
        val paused = Lrc.wordsFor(Lrc.parse("[00:00.00]hi\n[00:30.00]x"), 0)
        assertTrue(paused.last().endMs < 2_000)
    }

    @Test
    fun indexAtFindsCurrentLine() {
        val lines = listOf(LyricLine(1000, "a"), LyricLine(2000, "b"), LyricLine(5000, "c"))
        assertEquals(-1, Lrc.indexAt(lines, 999))
        assertEquals(0, Lrc.indexAt(lines, 1000))
        assertEquals(1, Lrc.indexAt(lines, 4999))
        assertEquals(2, Lrc.indexAt(lines, 99_999))
        assertEquals(-1, Lrc.indexAt(emptyList(), 10))
    }
}
