package de.regatta.eval

import de.regatta.data.Boat
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.scoring.DiscardRule
import de.regatta.scoring.Status
import kotlin.test.Test
import kotlin.test.assertEquals

class EvaluationTest {
    private val boats = listOf("A", "B", "C").map { Boat(it, "reg", "Steuer $it", "", "Typ", 100.0) }

    private fun race(n: Int, closed: Boolean = true) =
        Race("r$n", "reg", n, closedAt = if (closed) 1L else null)

    private fun fin(r: Int, boat: String, sec: Long) =
        RaceResult("r$r:$boat", "r$r", boat, "FINISHED", sec * 1000)

    private fun st(r: Int, boat: String, s: Status) = RaceResult("r$r:$boat", "r$r", boat, s.name, null)

    private val races = listOf(race(1), race(2), race(3), race(4, closed = false))
    private val results = listOf(
        fin(1, "A", 1000), fin(1, "B", 1100), fin(1, "C", 1200),
        fin(2, "A", 1300), fin(2, "B", 1200), st(2, "C", Status.DNF),
        st(3, "A", Status.DNF), fin(3, "B", 1000), fin(3, "C", 1100),
        fin(4, "C", 500)   // Lauf 4 nicht abgeschlossen -> zählt nicht
    )

    @Test
    fun sumsAllClosedRacesWithoutDiscard() {
        val s = computeStandings(boats, races, results, DiscardRule())
        assertEquals(listOf(1, 2, 3), s.raceNumbers)
        assertEquals(listOf("B", "A", "C"), s.rows.map { it.boat.id })
        assertEquals(listOf(4.0, 7.0, 9.0), s.rows.map { it.total })
        assertEquals(listOf(1, 2, 3), s.rows.map { it.rank })
    }

    @Test
    fun discardDropsWorstRace() {
        val s = computeStandings(boats, races, results, DiscardRule(enabled = true, minRaces = 3, count = 1))
        assertEquals(listOf("B", "A", "C"), s.rows.map { it.boat.id })
        assertEquals(listOf(2.0, 3.0, 5.0), s.rows.map { it.total })
        assertEquals(setOf(0), s.rows[0].discarded)   // B: Lauf 1 (2 Punkte)
        assertEquals(setOf(2), s.rows[1].discarded)   // A: Lauf 3 (DNF = 4)
        assertEquals(setOf(1), s.rows[2].discarded)   // C: Lauf 2 (DNF = 4)
    }

    @Test
    fun adjustmentChangesRanking() {
        val adjusted = results.map {
            // A bekommt +10 Minuten in Lauf 1 und fällt hinter B und C
            if (it.id == "r1:A") it.copy(adjustMillis = 600_000L) else it
        }
        val s = computeStandings(boats, races, adjusted, DiscardRule())
        assertEquals(3.0, s.rows.first { it.boat.id == "A" }.points[0])
    }

    @Test
    fun noClosedRaceGivesEmptyStandings() {
        val s = computeStandings(boats, listOf(race(1, closed = false)), results, DiscardRule())
        assertEquals(0, s.rows.size)
        assertEquals(0, s.raceNumbers.size)
    }
}
