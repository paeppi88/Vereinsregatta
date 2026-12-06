package de.regatta.backup

import de.regatta.data.Boat
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MailContentTest {

    private fun data(): BackupData {
        val regattas = listOf(
            Regatta("r1", "Herbstpokal", "2026-06-14"),
            Regatta("r2", "Abendregatta", "2026-06-14"),          // ohne abgeschlossenen Lauf
            Regatta("r3", "Gelöscht", "2026-06-14", deleted = true),
            Regatta("r4", "Andere", "2026-06-13")
        )
        val boats = listOf(
            Boat("a", "r1", "Anna", "", "Snipe", 100.0),
            Boat("b", "r1", "Bernd", "", "Finn", 100.0),
            Boat("c", "r1", "Carla", "", "Snipe", 100.0),
            Boat("d", "r1", "Dieter", "", "Finn", 100.0),
            Boat("x", "r1", "Weg", "", "Finn", 100.0, deleted = true)
        )
        val races = listOf(
            Race("q1", "r1", 1, closedAt = 1L),
            Race("q2", "r2", 1),
            Race("q3", "r3", 1, closedAt = 1L),
            Race("q4", "r4", 1, closedAt = 1L)
        )
        val secs = mapOf("a" to 1300L, "b" to 1000L, "c" to 1200L, "d" to 1100L)
        val results = secs.map { (b, s) -> RaceResult("q1:$b", "q1", b, "FINISHED", s * 1000) }
        return BackupData(DB_VERSION, "0.16", 1L, regattas, boats, races, results, emptyList(), emptyList(), emptyList(), null)
    }

    @Test
    fun onlyRegattasOfTheDayWithClosedRace() {
        val regs = mailRegattas(data(), LocalDate.parse("2026-06-14"))
        assertEquals(listOf("r1"), regs.map { it.regatta.id })
        assertEquals(listOf("1. Bernd (Finn)", "2. Dieter (Finn)", "3. Carla (Snipe)"), regs.single().podium)
        // gelöschtes Boot nicht im Bericht
        assertTrue(regs.single().report.tables.flatMap { it.rows }.none { row -> row.any { it.text == "Weg" } })
        assertTrue(mailRegattas(data(), LocalDate.parse("2026-06-15")).isEmpty())
    }

    @Test
    fun subjectAndText() {
        val d = data()
        val day = LocalDate.parse("2026-06-14")
        val regs = mailRegattas(d, day)
        assertEquals("Vereinsregatta 14.06.2026: Herbstpokal – Ergebnis + Sicherung", mailSubject(day, regs, d.createdAt))
        assertTrue(mailSubject(day, emptyList(), d.createdAt).startsWith("Vereinsregatta Sicherung "))
        val text = mailText(d, regs)
        assertTrue(text.startsWith("Herbstpokal (So., 14.06.2026)\n1. Bernd (Finn)\n"))
        assertTrue(text.contains("angehängten PDF"))
        assertTrue(!mailText(d, emptyList()).contains("PDF"))
    }
}
