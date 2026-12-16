package com.homelab.deskcam.ui.clock

import org.junit.Assert.assertEquals
import org.junit.Test

class WordTimeTest {
    private fun say(h: Int, m: Int) = WordTime.phrase(h, m).toString()

    @Test
    fun onTheHour() {
        assertEquals("ten o'clock", say(10, 0))
        assertEquals("ten o'clock", say(10, 2))
        assertEquals("twelve o'clock", say(0, 1))
        assertEquals("twelve o'clock", say(12, 0))
    }

    @Test
    fun pastTheHour() {
        assertEquals("five past ten", say(10, 3))
        assertEquals("quarter past ten", say(10, 15))
        assertEquals("twenty past ten", say(22, 21))
        assertEquals("half past ten", say(10, 30))
    }

    @Test
    fun toTheNextHour() {
        assertEquals("twenty-five to eleven", say(10, 35))
        assertEquals("quarter to eleven", say(10, 44))
        assertEquals("five to twelve", say(11, 55))
        assertEquals("eleven o'clock", say(10, 58)) // rounds up to the next hour
        assertEquals("twelve o'clock", say(23, 58))
    }
}
