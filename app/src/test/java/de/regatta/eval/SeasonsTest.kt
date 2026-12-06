package de.regatta.eval

import de.regatta.data.Regatta
import kotlin.test.Test
import kotlin.test.assertEquals

class SeasonsTest {

    @Test
    fun groupsByYearNewestFirstEvenWhenEnteredLater() {
        // Reihenfolge des Anlegens: erst 2026, dann 2027 geplant, dann 2025 nachgetragen
        val list = listOf(
            Regatta("a", "Frühjahr", "2026-05-01"),
            Regatta("b", "Herbst", "2026-09-20"),
            Regatta("c", "Pokal", "2027-06-12"),
            Regatta("d", "Alt 1", "2025-06-14"),
            Regatta("e", "Alt 2", "2025-08-30"),
            Regatta("f", "B gleicher Tag", "2026-09-20"),
            Regatta("g", "Kaputt", "irgendwann")
        )
        val g = groupByYear(list)
        assertEquals(listOf(2027, 2026, 2025, null), g.map { it.year })
        assertEquals(listOf("f", "b", "a"), g[1].regattas.map { it.id })
        assertEquals(listOf("e", "d"), g[2].regattas.map { it.id })
        assertEquals(listOf("g"), g[3].regattas.map { it.id })
    }

    @Test
    fun germanDate() {
        assertEquals("Sa., 14.06.2025", formatDateDe("2025-06-14"))
        assertEquals("irgendwann", formatDateDe("irgendwann"))
    }
}
