package de.regatta.timer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TimeInputTest {

    @Test
    fun minutesAndSeconds() {
        assertEquals((43 * 60 + 12) * 1000L, TimeInput.parse("43:12"))
        assertEquals((43 * 60 + 12) * 1000L, TimeInput.parse(" 43.12 "))
        assertEquals((43 * 60 + 12) * 1000L, TimeInput.parse("43,12"))
        assertEquals((75 * 60 + 20) * 1000L, TimeInput.parse("75:20"))
        assertEquals(5_000L, TimeInput.parse("0:05"))
    }

    @Test
    fun hoursMinutesSeconds() {
        assertEquals((3600 + 5 * 60 + 30) * 1000L, TimeInput.parse("1:05:30"))
        assertEquals((3600 + 5 * 60 + 30) * 1000L, TimeInput.parse("1.05.30"))
    }

    @Test
    fun digitsOnly() {
        assertEquals((43 * 60 + 12) * 1000L, TimeInput.parse("4312"))
        assertEquals((5 * 60 + 9) * 1000L, TimeInput.parse("509"))
        assertEquals((3600 + 5 * 60 + 30) * 1000L, TimeInput.parse("10530"))
        assertEquals((12 * 3600 + 5 * 60 + 30) * 1000L, TimeInput.parse("120530"))
    }

    @Test
    fun invalid() {
        assertNull(TimeInput.parse(""))
        assertNull(TimeInput.parse("43"))          // zu kurz: Minuten oder Sekunden?
        assertNull(TimeInput.parse("4360"))        // 60 Sekunden
        assertNull(TimeInput.parse("43:60"))
        assertNull(TimeInput.parse("1:60:00"))
        assertNull(TimeInput.parse("0:00"))
        assertNull(TimeInput.parse("12:3a"))
        assertNull(TimeInput.parse("1:2:3:4"))
        assertNull(TimeInput.parse(":12"))
        assertNull(TimeInput.parse("1234567"))
    }

    @Test
    fun formatRoundTrip() {
        assertEquals("43:12", TimeInput.format(TimeInput.parse("4312")!!))
        assertEquals("1:05:30", TimeInput.format(TimeInput.parse("1:05:30")!!))
    }
}
