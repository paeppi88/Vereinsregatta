package de.regatta.boats

import de.regatta.data.Boat
import de.regatta.data.BoatClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoatCatalogTest {

    private fun past(helm: String, type: String, date: String, crew: String = "", ys: Double = 100.0) =
        PastBoat(Boat("$helm-$type-$date", "reg-$date", helm, crew, type, ys), date)

    private val history = listOf(
        past("Paul", "Finn", "2025-05-01"),
        past("Paul", "Fighter", "2026-06-01", crew = "Lena"),
        past("Paul", "Fighter", "2026-07-01", crew = "Tom"),
        past("Petra", "Fighter", "2026-05-01"),
        past("Anna Meyer", "Snipe", "2026-05-01", crew = "Jonas"),
        past("Bernd", "Finn", "2026-06-01")
    )

    private fun cls(name: String, ys: Double, year: Int = 2026) = BoatClass("$year-$name", year, name, ys)

    @Test
    fun defaultListHasFourteenClasses() {
        assertEquals(14, DEFAULT_BOAT_CLASSES.size)
        assertEquals(108.0, DEFAULT_BOAT_CLASSES.toMap()["Fighter"])
    }

    @Test
    fun helmsForTypeNewestFirstAndExcludesRegistered() {
        assertEquals(listOf("Paul", "Petra"), helmsForType(history, "fighter"))
        assertEquals(listOf("Petra"), helmsForType(history, "Fighter", exclude = setOf("paul")))
        assertEquals(listOf("Bernd", "Paul"), helmsForType(history, "Finn"))
        assertTrue(helmsForType(history, "").isEmpty())
    }

    @Test
    fun typesForHelmNewestFirst() {
        assertEquals(listOf("Fighter", "Finn"), typesForHelm(history, " paul "))
        assertTrue(typesForHelm(history, "Unbekannt").isEmpty())
    }

    @Test
    fun crewsPreferSameType() {
        assertEquals(listOf("Tom", "Lena"), crewsForHelm(history, "Paul", "Fighter"))
        assertEquals(listOf("Jonas"), crewsForHelm(history, "Anna Meyer"))
    }

    @Test
    fun matchingHelmsByWordStartThenContains() {
        assertEquals(listOf("Paul", "Petra"), matchingHelms(history, "p"))
        assertEquals(listOf("Anna Meyer"), matchingHelms(history, "mey"))
        assertEquals(listOf("Petra"), matchingHelms(history, "p", exclude = setOf("paul")))
        assertTrue(matchingHelms(history, "Paul").isEmpty())   // exakter Treffer: kein Vorschlag
        assertTrue(isKnownHelm(history, "paul"))
    }

    @Test
    fun findAndMatchClasses() {
        val classes = listOf(cls("Laser Pico", 136.0), cls("Laser Vago", 106.0), cls("Fighter", 108.0), cls("Aquila Kiel", 111.0))
        assertEquals(108.0, findClass(classes, " fighter")?.yardstick)
        assertNull(findClass(classes, "Fight"))
        assertEquals(listOf("Laser Pico", "Laser Vago"), matchingClasses(classes, "las").map { it.name })
        assertEquals(listOf("Aquila Kiel"), matchingClasses(classes, "kiel").map { it.name })
        assertEquals(4, matchingClasses(classes, "").size)
    }

    @Test
    fun templateYearPrefersPreviousYear() {
        assertEquals(2026, templateYear(2027, listOf(2024, 2026)))
        assertEquals(2024, templateYear(2023, listOf(2024, 2026)))
        assertNull(templateYear(2026, emptyList()))
    }

    @Test
    fun classChangeUpdatesOnlyMatchingBoats() {
        val boats = listOf(
            Boat("1", "r", "Paul", "", "Fighter", 108.0),
            Boat("2", "r", "Petra", "", "fighter ", 105.0),
            Boat("3", "r", "Bernd", "", "Finn", 110.0)
        )
        // Yardstick Fighter 108 -> 107
        val changed = boatsToUpdate(boats, "Fighter", "Fighter", 107.0)
        assertEquals(listOf("1", "2"), changed.map { it.id })
        assertTrue(changed.all { it.yardstick == 107.0 && it.boatType == "Fighter" })

        // Umbenennen ohne Yardstick-Änderung: Finn -> Finn Dinghy
        val renamed = boatsToUpdate(boats, "Finn", "Finn Dinghy", 110.0)
        assertEquals(listOf("3"), renamed.map { it.id })

        // Nichts zu tun
        assertTrue(boatsToUpdate(boats.take(1), "Fighter", "Fighter", 108.0).isEmpty())
    }
}
