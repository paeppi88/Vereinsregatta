package de.regatta.scoring

import kotlin.test.Test
import kotlin.test.assertEquals

class ScoringTest {

    private fun fin(id: String, ys: Double, seconds: Long) =
        RaceEntry(id, ys, Status.FINISHED, seconds * 1000)

    @Test
    fun yardstickDecidesNotFinishOrder() {
        // A: 3000 s bei YS 100 = 3000; B: 3300 s bei YS 120 = 2750 -> B gewinnt
        val p = scoreRace(listOf(fin("A", 100.0, 3000), fin("B", 120.0, 3300)))
        assertEquals(2.0, p["A"])
        assertEquals(1.0, p["B"])
    }

    @Test
    fun dnfGetsStartAreaPlusOne() {
        val p = scoreRace(
            listOf(
                fin("A", 100.0, 1000), fin("B", 100.0, 1100),
                fin("C", 100.0, 1200), fin("D", 100.0, 1300),
                RaceEntry("E", 100.0, Status.DNF)
            )
        )
        assertEquals(4.0, p["D"])
        assertEquals(6.0, p["E"])
    }

    @Test
    fun dncGetsRegisteredPlusOne() {
        val p = scoreRace(
            listOf(
                fin("A", 100.0, 1000), fin("B", 100.0, 1100),
                RaceEntry("C", 100.0, Status.DNC)
            )
        )
        assertEquals(4.0, p["C"])
    }

    @Test
    fun equalCorrectedTimeSharesPoints() {
        val p = scoreRace(listOf(fin("A", 100.0, 1000), fin("B", 100.0, 1000), fin("C", 100.0, 1500)))
        assertEquals(1.5, p["A"])
        assertEquals(1.5, p["B"])
        assertEquals(3.0, p["C"])
    }

    @Test
    fun discardDropsWorstOnlyFromMinRaces() {
        val rule = DiscardRule(enabled = true, minRaces = 3, count = 1)
        val row = scoreSeries(mapOf("A" to listOf(1.0, 5.0, 2.0)), rule).first()
        assertEquals(3.0, row.total)

        val noDiscard = scoreSeries(mapOf("A" to listOf(1.0, 5.0)), rule).first()
        assertEquals(6.0, noDiscard.total)
    }

    @Test
    fun a8BestScoresBreakTie() {
        val rows = scoreSeries(
            mapOf("X" to listOf(1.0, 4.0), "Y" to listOf(2.0, 3.0)),
            DiscardRule()
        )
        assertEquals("X", rows[0].id)
        assertEquals(1, rows[0].rank)
        assertEquals(2, rows[1].rank)
    }

    @Test
    fun championshipDncIsParticipantsPlusOne() {
        val rows = scoreChampionship(
            listOf(mapOf("A" to 1, "B" to 2), mapOf("A" to 1), mapOf("A" to 1)),
            DiscardRule()
        )
        val b = rows.first { it.id == "B" }
        assertEquals(2.0 + 3.0 + 3.0, b.total)   // DNC = 2 Teilnehmer + 1
        assertEquals(1, rows.first { it.id == "A" }.rank)
    }
}
