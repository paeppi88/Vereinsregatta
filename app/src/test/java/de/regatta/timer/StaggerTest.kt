package de.regatta.timer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StaggerTest {

    @Test
    fun encodeDecode() {
        val m = mapOf("b2" to 1, "b1" to 0, "b3" to 2)
        assertEquals("b1=0;b2=1;b3=2", Stagger.encode(m))
        assertEquals(m, Stagger.decode(Stagger.encode(m)))
        assertEquals(emptyMap(), Stagger.decode(""))
        assertEquals(mapOf("a" to 5), Stagger.decode("a=99;kaputt;=3;x=y"))
    }

    @Test
    fun planBeforeStart() {
        val defaults = mapOf("kreuzer" to 1, "jolle" to 0, "laser" to 0)
        // Schalter aus: alle im Hauptstart
        val off = Stagger.plan(false, false, defaults, "", 1)
        assertEquals(1, off.count)
        assertEquals(0L, off.offsetMs("kreuzer", false))

        // Schalter an: Kreuzer 5 min früher -> 2 Starts, Kreuzer zuerst
        val on = Stagger.plan(true, false, defaults, "", 1)
        assertEquals(2, on.count)
        assertEquals(0, on.indexOf("kreuzer"))
        assertEquals(1, on.indexOf("jolle"))
        assertEquals(0L, on.offsetMs("kreuzer", false))
        assertEquals(300_000L, on.offsetMs("jolle", false))

        // Lauf überschreibt: diesmal starten alle gemeinsam
        val race = Stagger.plan(true, false, defaults, "kreuzer=0", 1)
        assertEquals(1, race.count)
    }

    @Test
    fun planAfterStartIsFrozen() {
        // Beim Start gespeichert: 3 Starts. Später gemeldete Boote behalten ihre Festlegung (begrenzt).
        val defaults = mapOf("a" to 0, "b" to 2, "neu" to 4)
        val p = Stagger.plan(false, true, defaults, "a=0;b=2", 3)
        assertEquals(3, p.count)
        assertEquals(0, p.indexOf("b"))
        assertEquals(2, p.indexOf("a"))
        assertEquals(0, p.indexOf("neu"))
        assertEquals(600_000L, p.offsetMs("a", false))
        assertEquals(100_000L, p.offsetMs("a", true))

        // Alte Läufe (vor v0.19): ein Start, kein Versatz
        assertEquals(0L, Stagger.plan(true, true, defaults, "", 1).offsetMs("b", false))
    }

    @Test
    fun exampleFromBriefing() {
        // Gruppe 1 startet 12:00, Ziel 12:30; Gruppe 2 startet 12:05, Ziel 12:35 -> beide 30:00
        val p = Stagger.plan(true, false, mapOf("g1" to 1, "g2" to 0), "", 1)
        assertEquals(1_800_000L, Stagger.sailedMillis(1_800_000L, p.offsetMs("g1", false)))
        assertEquals(1_800_000L, Stagger.sailedMillis(2_100_000L, p.offsetMs("g2", false)))
        assertNull(Stagger.sailedMillis(200_000L, p.offsetMs("g2", false)))
    }

    @Test
    fun moveBetweenGroups() {
        // 30:00 gesegelt im 2. Start (Zeitmarke 35:00); gehört eigentlich in den 1. Start -> 35:00
        assertEquals(2_100_000L, Stagger.moveSailed(1_800_000L, 300_000L, 0L))
        assertEquals(1_800_000L, Stagger.moveSailed(2_100_000L, 0L, 300_000L))
        assertNull(Stagger.moveSailed(100_000L, 0L, 300_000L))
    }

    @Test
    fun followUpCountdown() {
        assertNull(Stagger.followUp(-1, 2, false))
        assertNull(Stagger.followUp(10_000, 1, false))
        val a = Stagger.followUp(0, 2, false)!!
        assertEquals(1, a.index)
        assertEquals("5:00", a.text)
        assertEquals(Phase.CLASS_FLAG_UP, a.phase)
        assertEquals(Phase.P_FLAG_UP, Stagger.followUp(60_000, 2, false)!!.phase)
        assertEquals(Phase.ONE_MINUTE, Stagger.followUp(240_000, 2, false)!!.phase)
        assertNull(Stagger.followUp(300_000, 2, false))
        assertEquals(2, Stagger.followUp(300_000, 3, false)!!.index)
    }

    @Test
    fun cuesSingleStartUnchanged() {
        val prep = 360_000L
        assertEquals("5", Stagger.cue(60_000, prep, false, 1)!!.big)
        val start = Stagger.cue(360_000, prep, false, 1)!!
        assertEquals("START", start.big)
        assertEquals(1, start.lines.size)
        assertNull(start.lines[0].group)
        assertNull(Stagger.cue(360_000 + 240_000, prep, false, 1))
    }

    @Test
    fun cuesStaggered() {
        val prep = 360_000L
        val first = Stagger.cue(360_000, prep, false, 3)!!
        assertEquals("0-START", first.key)
        assertEquals(listOf("1. Start", "2. Start (5 Minuten)"), first.lines.map { it.group })
        assertEquals(listOf("Klassenflagge RUNTER", "Klassenflagge HOCH"), first.lines.map { it.action })

        val p2 = Stagger.cue(360_000 + 60_000, prep, false, 3)!!
        assertEquals("1-FOUR", p2.key)
        assertEquals("P-Flagge HOCH", p2.lines.single().action)
        assertEquals("1-ONE", Stagger.cue(360_000 + 240_000, prep, false, 3)!!.key)

        val second = Stagger.cue(360_000 + 300_000, prep, false, 3)!!
        assertEquals("1-START", second.key)
        assertEquals(2, second.lines.size)
        val last = Stagger.cue(360_000 + 600_000, prep, false, 3)!!
        assertEquals("2-START", last.key)
        assertEquals(1, last.lines.size)
        assertNull(Stagger.cue(360_000 + 900_000, prep, false, 3))

        // Demo: 5 min = 50 s
        assertEquals("1-START", Stagger.cue(60_000 + 50_000, 60_000, true, 2)!!.key)
    }

    @Test
    fun scheduleText() {
        assertEquals(emptyList(), Stagger.scheduleLines(1, false))
        val l = Stagger.scheduleLines(2, false)
        assertEquals("+1:00  2. Start: P-Flagge hoch", l[0])
        assertEquals("+5:00  2. Start: Klassenflagge runter, Start", l[2])
    }
}
