package de.regatta.eval

import de.regatta.data.Boat
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import de.regatta.scoring.DiscardRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChampionshipTest {

    /** Regatta mit einem abgeschlossenen Lauf; Steuerleute in Zielreihenfolge (alle YS 100). */
    private fun regatta(
        id: String,
        date: String,
        vararg helmsInFinishOrder: String,
        inChampionship: Boolean = true,
        closed: Boolean = true
    ): RegattaInput {
        val reg = Regatta(id, "Regatta $id", date, inChampionship = inChampionship)
        val boats = helmsInFinishOrder.mapIndexed { i, h -> Boat("$id-b$i", id, h, "", "Jolle", 100.0) }
        val race = Race("$id-r1", id, 1, closedAt = if (closed) 1L else null)
        val results = boats.mapIndexed { i, b ->
            RaceResult("${race.id}:${b.id}", race.id, b.id, "FINISHED", (1000L + i * 60) * 1000)
        }
        return RegattaInput(reg, boats, listOf(race), results)
    }

    @Test
    fun placingsAndDncAcrossSeason() {
        val c = computeChampionship(
            2026,
            listOf(
                regatta("A", "2026-05-01", "Anna", "Bernd", "Carla"),
                regatta("B", "2026-06-01", "Bernd", "Anna"),
                regatta("C", "2026-07-01", "Anna", "Bernd")
            ),
            DiscardRule()
        )
        // 3 Teilnehmer -> DNC = 4
        assertEquals(4.0, c.dncPoints)
        assertEquals(listOf("Anna", "Bernd", "Carla"), c.rows.map { it.helmName })
        assertEquals(listOf(4.0, 5.0, 11.0), c.rows.map { it.total })
        val carla = c.rows.last()
        assertEquals(listOf(3, null, null), carla.placings)
        assertEquals(1, carla.sailed)
    }

    @Test
    fun helmNameMatchesIgnoringCaseAndSpaces() {
        val c = computeChampionship(
            2026,
            listOf(
                regatta("A", "2026-05-01", "anna  meyer", "Bernd"),
                regatta("B", "2026-06-01", "Bernd", " Anna Meyer ")
            ),
            DiscardRule()
        )
        assertEquals(2, c.rows.size)
        assertEquals(setOf("Anna Meyer", "Bernd"), c.rows.map { it.helmName }.toSet())
    }

    @Test
    fun onlySeasonCheckedAndScoredRegattasCount() {
        val c = computeChampionship(
            2026,
            listOf(
                regatta("A", "2026-05-01", "Anna", "Bernd"),
                regatta("X", "2025-09-01", "Bernd", "Anna"),                       // andere Saison
                regatta("N", "2026-06-01", "Bernd", "Anna", inChampionship = false), // Haken aus
                regatta("O", "2026-07-01", "Bernd", "Anna", closed = false)         // kein Lauf fertig
            ),
            DiscardRule()
        )
        assertEquals(listOf("A", "N", "O"), c.regattas.map { it.regatta.id })
        assertEquals(listOf("A"), c.counted.map { it.regatta.id })
        assertEquals("Anna", c.rows.first().helmName)
        assertEquals(0, c.regattas.first { it.regatta.id == "O" }.scoredRaces)
    }

    @Test
    fun discardAppliesFromMinRegattas() {
        val inputs = listOf(
            regatta("A", "2026-05-01", "Anna", "Bernd"),
            regatta("B", "2026-06-01", "Bernd", "Anna"),
            regatta("C", "2026-07-01", "Bernd", "Anna")
        )
        val rule = DiscardRule(enabled = true, minRaces = 3, count = 1)
        val c = computeChampionship(2026, inputs, rule)
        val anna = c.rows.first { it.helmName == "Anna" }
        assertEquals(3.0, anna.total)          // 1 + 2 + [2]
        assertEquals(setOf(2), anna.discarded) // bei Gleichstand fällt die spätere weg

        val fewer = computeChampionship(2026, inputs.take(2), rule)
        assertTrue(fewer.rows.all { it.discarded.isEmpty() })
    }

    @Test
    fun sameHelmWithTwoBoatsKeepsBetterPlacing() {
        val c = computeChampionship(2026, listOf(regatta("A", "2026-05-01", "Bernd", "Anna", "Anna")), DiscardRule())
        assertEquals(2, c.rows.first { it.helmName == "Anna" }.placings[0])
        assertEquals(3.0, c.dncPoints)
    }

    @Test
    fun guestsAreRemovedAndMembersMoveUp() {
        val inputs = listOf(
            // Gast gewinnt, Anna 2., Gast 3., Bernd 4., Carla 5.
            regatta("A", "2026-05-01", "Gast Eins", "Anna", "Gast Zwei", "Bernd", "Carla"),
            regatta("B", "2026-06-01", "Anna", "gast  eins", "Bernd")
        )
        val guests = setOf(helmKey("Gast Eins"), helmKey("Gast Zwei"))
        val c = computeChampionship(2026, inputs, DiscardRule(), guests)
        // Nur Mitglieder gewertet, Plätze rücken nach
        assertEquals(listOf("Anna", "Bernd", "Carla"), c.rows.map { it.helmName })
        assertEquals(listOf(1, 1), c.rows[0].placings)      // Anna: 2. -> 1., 1. bleibt 1.
        assertEquals(listOf(2, 2), c.rows[1].placings)      // Bernd: 4. -> 2., 3. -> 2.
        assertEquals(listOf(3, null), c.rows[2].placings)   // Carla: 5. -> 3., nicht gesegelt
        // DNC = Mitglieder + 1 (Gäste zählen nicht als Teilnehmer)
        assertEquals(4.0, c.dncPoints)
        assertEquals(7.0, c.rows[2].total)
        // Steuerleute der Saison mit Gast-Markierung, nach Name
        assertEquals(listOf("Anna", "Bernd", "Carla", "gast eins", "Gast Zwei"), c.helms.map { it.name })
        assertEquals(listOf("gast eins", "Gast Zwei"), c.guests.map { it.name })
        assertEquals(2, c.helms.first { it.key == helmKey("Gast Eins") }.regattas)
    }

    @Test
    fun withoutGuestsPlacingsStayAsInRegatta() {
        val inputs = listOf(regatta("A", "2026-05-01", "Gast", "Anna", "Bernd"))
        val all = computeChampionship(2026, inputs, DiscardRule())
        assertEquals(listOf(listOf(1), listOf(2), listOf(3)), all.rows.map { it.placings })
        assertTrue(all.guests.isEmpty())
        assertEquals(3, all.helms.size)
    }

    @Test
    fun tiedMembersStayTiedAfterMovingUp() {
        // Lauf mit Anna und Bernd zeitgleich hinter einem Gast
        val reg = Regatta("T", "Regatta T", "2026-05-01")
        val boats = listOf("Gast", "Anna", "Bernd", "Carla").mapIndexed { i, h -> Boat("b$i", "T", h, "", "Jolle", 100.0) }
        val race = Race("T-r1", "T", 1, closedAt = 1L)
        val secs = listOf(1000L, 1100L, 1100L, 1200L)
        val results = boats.mapIndexed { i, b -> RaceResult("${race.id}:${b.id}", race.id, b.id, "FINISHED", secs[i] * 1000) }
        val c = computeChampionship(2026, listOf(RegattaInput(reg, boats, listOf(race), results)), DiscardRule(), setOf("gast"))
        val pl = c.rows.associate { it.helmName to it.placings.single() }
        assertEquals(1, pl["Anna"])
        assertEquals(1, pl["Bernd"])
        assertEquals(3, pl["Carla"])
    }

    @Test
    fun reportNamesGuests() {
        val inputs = listOf(regatta("A", "2026-05-01", "Gast Eins", "Anna", "Bernd"))
        val with = de.regatta.export.championshipReport(
            computeChampionship(2026, inputs, DiscardRule(), setOf("gast eins")), DiscardRule()
        )
        val notes = with.tables.single().notes
        assertTrue(notes.any { it.startsWith("Gäste nicht gewertet: Gast Eins.") })
        assertEquals(2, with.tables.single().rows.size)
        val without = de.regatta.export.championshipReport(computeChampionship(2026, inputs, DiscardRule()), DiscardRule())
        assertTrue(without.tables.single().notes.none { it.startsWith("Gäste") })
    }

    @Test
    fun guestKeysStoreAndToggle() {
        var stored = ""
        stored = setGuest(stored, "hans muster", true)
        stored = setGuest(stored, "anna meyer", true)
        assertEquals(setOf("hans muster", "anna meyer"), parseGuestKeys(stored))
        stored = setGuest(stored, "hans muster", false)
        assertEquals(setOf("anna meyer"), parseGuestKeys(stored))
        assertEquals(emptySet(), parseGuestKeys("  \n\n"))
    }

    @Test
    fun emptySeason() {
        val c = computeChampionship(2027, listOf(regatta("A", "2026-05-01", "Anna")), DiscardRule())
        assertEquals(0, c.rows.size)
        assertEquals(0, c.regattas.size)
        assertNull(c.counted.firstOrNull())
    }
}
