package de.regatta.briefing

import de.regatta.data.BriefingItem
import de.regatta.data.BriefingTemplateItem
import de.regatta.data.Race
import de.regatta.export.briefingTable
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BriefingTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun item(id: String, pos: Int, checked: Boolean = false, value: String = "", at: Long? = null, deleted: Boolean = false) =
        BriefingItem(id, "reg", pos, "Punkt $id", "", value.isNotEmpty(), checked, value, at, deleted)

    @Test
    fun defaultTemplateHasElevenPointsInOrder() {
        var n = 0
        val t = defaultTemplate(5L) { "t${++n}" }
        assertEquals(11, t.size)
        assertEquals((0..10).toList(), t.map { it.position })
        assertEquals("Kurs / Bahn", t.first().title)
        assertEquals(listOf("Kurs / Bahn", "Bahnmarken an Backbord oder Steuerbord", "Anzahl der Runden"),
            t.filter { it.withValue }.map { it.title })
        assertTrue(t.all { it.hint.isNotBlank() })
    }

    @Test
    fun copyForRegattaKeepsOrderAndSkipsDeleted() {
        val tpl = listOf(
            BriefingTemplateItem("a", 2, "Zwei"),
            BriefingTemplateItem("b", 0, "Null", "Hinweis", withValue = true),
            BriefingTemplateItem("c", 1, "Weg", deleted = true)
        )
        var n = 0
        val items = briefingFromTemplate(tpl, "reg1", 9L) { "i${++n}" }
        assertEquals(listOf("Null", "Zwei"), items.map { it.title })
        assertEquals(listOf(0, 1), items.map { it.position })
        assertTrue(items.all { it.regattaId == "reg1" && !it.checked && it.checkedAt == null })
        assertEquals("Hinweis", items.first().hint)
        assertTrue(items.first().withValue)
    }

    @Test
    fun moveRenumbersOnlyChangedItems() {
        val tpl = listOf(BriefingTemplateItem("a", 0, "A"), BriefingTemplateItem("b", 1, "B"), BriefingTemplateItem("c", 2, "C"))
        val moved = moveTemplateItem(tpl, "c", -1, 7L)
        assertEquals(listOf("b" to 2, "c" to 1), moved.map { it.id to it.position }.sortedBy { it.first })
        assertTrue(moveTemplateItem(tpl, "a", -1, 7L).isEmpty())   // schon oben
        assertTrue(moveTemplateItem(tpl, "c", 1, 7L).isEmpty())    // schon unten
        assertEquals(3, nextPosition(tpl.map { it.position }))
        assertEquals(0, nextPosition(emptyList()))
    }

    @Test
    fun toggleAndDoneTime() {
        val a = toggleChecked(item("a", 0), 100L)
        assertTrue(a.checked); assertEquals(100L, a.checkedAt)
        val back = toggleChecked(a, 200L)
        assertTrue(!back.checked); assertNull(back.checkedAt)

        val items = listOf(item("a", 0, true, at = 100L), item("b", 1, true, at = 300L), item("x", 2, deleted = true))
        assertEquals(300L, briefingDoneAt(items))
        assertEquals(0, openCount(items))
        assertNull(briefingDoneAt(items + item("c", 3)))
        assertNull(briefingDoneAt(emptyList()))
    }

    @Test
    fun reminderOnlyBeforeFirstStart() {
        val fresh = listOf(Race("r1", "reg", 1))
        val open = listOf(item("a", 0), item("b", 1, true, at = 1L))
        assertEquals(StartReminder.NotOpened, startReminder(true, fresh, emptyList(), opened = false))
        assertEquals(StartReminder.Open(1), startReminder(true, fresh, open, opened = true))
        assertNull(startReminder(false, fresh, open, opened = true))                       // ausgeschaltet
        assertNull(startReminder(true, fresh, listOf(item("a", 0, true, at = 1L)), true)) // alles abgehakt
        val started = listOf(Race("r1", "reg", 1, pressedAtWall = 5L), Race("r2", "reg", 2))
        assertNull(startReminder(true, started, open, opened = true))                     // 2. Lauf: keine Frage
        val closed = listOf(Race("r1", "reg", 1, closedAt = 5L, manual = true), Race("r2", "reg", 2))
        assertNull(startReminder(true, closed, open, opened = true))
    }

    @Test
    fun reportTable() {
        // 13:42 Berliner Zeit am 14.06.2026 (Sommerzeit, UTC+2)
        val t1342 = java.time.ZonedDateTime.of(2026, 6, 14, 13, 42, 0, 0, berlin).toInstant().toEpochMilli()
        val all = listOf(
            item("a", 0, true, value = "2", at = t1342 - 60_000),
            item("b", 1, true, at = t1342)
        )
        val t = briefingTable(all, berlin)!!
        assertEquals("Steuerleutebesprechung (abgeschlossen 13:42 Uhr)", t.title)
        assertEquals(listOf("2", "besprochen"), t.rows.map { it[1].text })
        assertTrue(t.notes.isEmpty())

        val partly = briefingTable(all + item("c", 2), berlin)!!
        assertEquals("Steuerleutebesprechung", partly.title)
        assertEquals(listOf("Nicht abgehakt: Punkt c"), partly.notes)

        assertNull(briefingTable(listOf(item("c", 0)), berlin))   // nichts abgehakt: kein Block
    }
}
