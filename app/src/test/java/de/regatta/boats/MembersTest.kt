package de.regatta.boats

import de.regatta.data.Boat
import de.regatta.data.BoatClass
import de.regatta.data.Member
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.eval.computeStandings
import de.regatta.scoring.DiscardRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MembersTest {

    private fun past(helm: String, type: String, date: String, crew: String = "", ys: Double = 100.0) =
        PastBoat(Boat("$helm-$type-$date", "reg-$date", helm, crew, type, ys), date)

    private val history = listOf(
        past("Paul Klein", "Finn", "2025-05-01"),
        past("Paul Klein", "Fighter", "2026-06-01", crew = "Lena Berg"),
        past("anna  meyer", "Snipe", "2025-05-01"),
        past("Anna Meyer", "Snipe", "2026-05-01", crew = "Jonas Meyer"),
        past("Bernd Huber", "Finn", "2026-06-01", crew = "Paul Klein")
    )

    private val members = listOf(
        Member("m1", "Anna Meyer", "Snipe"),
        Member("m2", "Peter Zander", "Finn"),
        Member("m3", "Paula Adler", ""),
        Member("m4", "Ausgetreten Alt", "Finn", deleted = true)
    )

    @Test
    fun sortedByLastNameWithoutDeleted() {
        assertEquals(listOf("Paula Adler", "Anna Meyer", "Peter Zander"), sortMembers(members).map { it.name })
    }

    @Test
    fun findMemberIgnoresCaseAndSpaces() {
        assertEquals("m1", findMember(members, "  anna   MEYER ")?.id)
        assertNull(findMember(members, "Ausgetreten Alt"))
        assertEquals("Finn", memberBoat(members, "peter zander"))
        assertNull(memberBoat(members, "Paula Adler"))   // ohne eigenes Boot
    }

    @Test
    fun helmSuggestionsMembersFirstThenHistory() {
        // "pa": Mitglied Paula Adler, dann früherer Steuermann Paul Klein
        assertEquals(listOf("Paula Adler", "Paul Klein"), helmSuggestions(members, history, "pa"))
        // schon gemeldete werden nicht vorgeschlagen
        assertEquals(listOf("Paul Klein"), helmSuggestions(members, history, "pa", setOf("paula adler")))
        // Mitglied und früherer Steuermann mit gleichem Namen nur einmal
        assertEquals(listOf("Anna Meyer"), helmSuggestions(members, history, "ann"))
    }

    @Test
    fun helmsWithoutInputByType() {
        assertEquals(listOf("Peter Zander", "Bernd Huber", "Paul Klein"), helmsWithoutInput(members, history, "Finn"))
        // ohne Klasse: Mitglieder mit eigenem Boot
        assertEquals(listOf("Anna Meyer", "Peter Zander"), helmsWithoutInput(members, history, ""))
    }

    @Test
    fun crewSuggestionsNeverTheHelm() {
        assertEquals(listOf("Paula Adler", "Paul Klein"), crewSuggestions(members, history, "pa", "Bernd Huber"))
        assertEquals(listOf("Paula Adler"), crewSuggestions(members, history, "pa", "Paul Klein"))
    }

    @Test
    fun importFromHistory() {
        var n = 0
        val imp = membersFromHistory(history, members, 99L) { "neu${++n}" }
        // Anna Meyer ist schon Mitglied; Paul Klein mit seiner neuesten Klasse
        assertEquals(listOf("Bernd Huber" to "Finn", "Paul Klein" to "Fighter"), imp.helms.map { it.name to it.boatType })
        // Vorschoter, die nicht schon Steuerleute oder Mitglieder sind, ohne Boot
        assertEquals(listOf("Lena Berg" to "", "Jonas Meyer" to ""), imp.crews.map { it.name to it.boatType })
        assertEquals(99L, imp.helms.first().updatedAt)
    }

    /**
     * Bootswechsel während der Saison: das Mitglied speichert keinen Yardstick, jede Meldung
     * hat ihren eigenen. Frühere Meldungen und deren Wertung bleiben unverändert.
     */
    @Test
    fun boatChangeDoesNotTouchEarlierEntries() {
        val classes = listOf(BoatClass("k1", 2026, "Snipe", 110.0), BoatClass("k2", 2026, "Finn", 110.0), BoatClass("k3", 2026, "Ixylon", 114.0))
        var anna = Member("m1", "Anna Meyer", "Snipe")

        // Juni: Anna meldet mit dem Vorschlag aus der Mitgliederliste
        val juniType = memberBoat(listOf(anna), "Anna Meyer")!!
        val juni = Boat("b1", "juni", "Anna Meyer", "", juniType, findClass(classes, juniType)!!.yardstick)
        val bernd = Boat("b2", "juni", "Bernd Huber", "", "Ixylon", 114.0)
        val race = Race("r1", "juni", 1, closedAt = 1L)
        val results = listOf(
            RaceResult("r1:b1", "r1", "b1", "FINISHED", 3_000_000L),
            RaceResult("r1:b2", "r1", "b2", "FINISHED", 3_100_000L)
        )
        val before = computeStandings(listOf(juni, bernd), listOf(race), results, DiscardRule(false, 4, 1))

        // Juli: Anna segelt jetzt Ixylon
        anna = anna.copy(boatType = "Ixylon")
        val juliType = memberBoat(listOf(anna), "Anna Meyer")!!
        val juli = Boat("b3", "juli", "Anna Meyer", "", juliType, findClass(classes, juliType)!!.yardstick)
        assertEquals("Ixylon", juli.boatType)
        assertEquals(114.0, juli.yardstick)

        // Juni-Meldung und Juni-Wertung unverändert
        assertEquals("Snipe", juni.boatType)
        assertEquals(110.0, juni.yardstick)
        val after = computeStandings(listOf(juni, bernd), listOf(race), results, DiscardRule(false, 4, 1))
        assertEquals(before.rows.map { it.boat.id to it.total }, after.rows.map { it.boat.id to it.total })
    }
}
