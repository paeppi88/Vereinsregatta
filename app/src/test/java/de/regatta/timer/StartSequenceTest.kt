package de.regatta.timer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StartSequenceTest {

    @Test
    fun startsAtSixMinutes() {
        val s = StartSequence.state(0)
        assertEquals(Phase.PREPARATION, s.phase)
        assertEquals("6:00", s.text)
        assertNull(s.signal)
    }

    @Test
    fun fiveMinuteSignal() {
        val before = StartSequence.state(59_999)
        assertEquals(Phase.PREPARATION, before.phase)
        assertEquals("5:01", before.text)

        val at = StartSequence.state(60_000)
        assertEquals(Phase.CLASS_FLAG_UP, at.phase)
        assertEquals("5:00", at.text)
        assertEquals(Signal.FIVE, at.signal)

        assertNull(StartSequence.state(68_000).signal)
    }

    @Test
    fun fourAndOneMinuteSignals() {
        val four = StartSequence.state(120_000)
        assertEquals(Phase.P_FLAG_UP, four.phase)
        assertEquals("4:00", four.text)
        assertEquals(Signal.FOUR, four.signal)

        val one = StartSequence.state(300_000)
        assertEquals(Phase.ONE_MINUTE, one.phase)
        assertEquals("1:00", one.text)
        assertEquals(Signal.ONE, one.signal)
    }

    @Test
    fun startAndCountUp() {
        val start = StartSequence.state(360_000)
        assertEquals(Phase.RUNNING, start.phase)
        assertEquals("0:00", start.text)
        assertEquals(Signal.START, start.signal)

        val later = StartSequence.state(425_500)
        assertEquals("1:05", later.text)
        assertNull(later.signal)
    }

    @Test
    fun formatClockWithHours() {
        assertEquals("1:02:05", StartSequence.formatClock(3725))
        assertEquals("1:05", StartSequence.formatClock(65))
        assertEquals("0:00", StartSequence.formatClock(0))
    }

    @Test
    fun usesElapsedTimeNormally() {
        assertEquals(5_000, StartSequence.sinceMillis(1_000, 100_000, 6_000, 105_000))
    }

    @Test
    fun fallsBackToWallClockAfterReboot() {
        // elapsedRealtime wurde zurückgesetzt (jetzt kleiner als beim Start)
        assertEquals(300_000, StartSequence.sinceMillis(9_000_000, 100_000, 50_000, 400_000))
    }

    @Test
    fun shortPreparationFiveTenStartsClockAtFiveTen() {
        val prep = 310_000L
        val s0 = StartSequence.state(0, prep)
        assertEquals(Phase.PREPARATION, s0.phase)
        assertEquals("5:10", s0.text)
        assertNull(s0.signal)

        val five = StartSequence.state(10_000, prep)
        assertEquals(Phase.CLASS_FLAG_UP, five.phase)
        assertEquals("5:00", five.text)
        assertEquals(Signal.FIVE, five.signal)

        assertEquals(Signal.FOUR, StartSequence.state(70_000, prep).signal)
        assertEquals(Signal.ONE, StartSequence.state(250_000, prep).signal)

        val start = StartSequence.state(310_000, prep)
        assertEquals(Phase.RUNNING, start.phase)
        assertEquals("0:00", start.text)
        assertEquals(Signal.START, start.signal)
    }

    @Test
    fun prepFiveMinutesStartsDirectlyWithFiveMinuteSignal() {
        val prep = 300_000L
        val s0 = StartSequence.state(0, prep)
        assertEquals(Phase.CLASS_FLAG_UP, s0.phase)
        assertEquals("5:00", s0.text)
        assertEquals(Signal.FIVE, s0.signal)
        assertEquals(Signal.FOUR, StartSequence.state(60_000, prep).signal)
        assertEquals(Signal.START, StartSequence.state(300_000, prep).signal)
    }

    @Test
    fun prepFifteenMinutes() {
        val prep = 900_000L
        val s0 = StartSequence.state(0, prep)
        assertEquals(Phase.PREPARATION, s0.phase)
        assertEquals("15:00", s0.text)
        assertNull(s0.signal)
        assertEquals(Signal.FIVE, StartSequence.state(600_000, prep).signal)
        assertEquals(Phase.RUNNING, StartSequence.state(900_000, prep).phase)
    }

    @Test
    fun adjustPrepStaysInRange() {
        assertEquals(370, StartSequence.adjustPrep(360, 10))
        assertEquals(300, StartSequence.adjustPrep(310, -60))
        assertEquals(900, StartSequence.adjustPrep(880, 60))
        assertEquals(420, StartSequence.adjustPrep(360, 60))
        assertEquals(360, StartSequence.DEFAULT_PREP_SECONDS)
    }

    @Test
    fun formatClockTenths() {
        assertEquals("0:45,1", StartSequence.formatClockTenths(45_123))
        assertEquals("1:02:05,9", StartSequence.formatClockTenths(3_725_950))
    }

    @Test
    fun demoModeScalesCountdownButNotCountUp() {
        val prep = StartSequence.prepMs(360, true)
        assertEquals(60_000L, prep)

        val s0 = StartSequence.state(0, prep, true)
        assertEquals(Phase.PREPARATION, s0.phase)
        assertEquals("1:00", s0.text)

        val five = StartSequence.state(10_000, prep, true)
        assertEquals(Phase.CLASS_FLAG_UP, five.phase)
        assertEquals("0:50", five.text)
        assertEquals(Signal.FIVE, five.signal)

        assertEquals(Signal.FOUR, StartSequence.state(20_000, prep, true).signal)
        assertEquals(Signal.ONE, StartSequence.state(50_000, prep, true).signal)

        val start = StartSequence.state(60_000, prep, true)
        assertEquals(Phase.RUNNING, start.phase)
        assertEquals(Signal.START, start.signal)

        // Nach dem Start läuft die Zeit normal weiter
        assertEquals("1:05", StartSequence.state(125_000, prep, true).text)
    }
}
