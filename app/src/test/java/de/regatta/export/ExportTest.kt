package de.regatta.export

import de.regatta.data.Boat
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Beispielregatta für Tests und Vorschau. */
object Sample {
    val regatta = Regatta(
        "reg", "Herbstpokal", "2026-09-19",
        discardEnabled = true, discardMinRaces = 3, discardCount = 1, raceOfficer = "Mike / Werner"
    )
    val boats = listOf(
        Boat("b1", "reg", "Paul Schmidt", "Lena Vogel", "Fighter", 108.0),
        Boat("b2", "reg", "Anna Meyer", "Jonas Meyer", "Snipe", 110.0),
        Boat("b3", "reg", "Bernd Huber", "", "Finn", 110.0),
        Boat("b4", "reg", "Petra Wagner", "Tom Wagner", "Aquila Kiel", 111.0),
        Boat("b5", "reg", "Michael Lang", "Sophie Lang", "Laser Vago", 106.0),
        Boat("b6", "reg", "Karl-Heinz Obermüller-Schönberger", "Maximiliane Obermüller", "Condor55 alt", 118.0)
    )
    private fun fin(r: Int, b: String, sec: Long, adj: Long = 0, note: String = "") =
        RaceResult("r$r:$b", "r$r", b, "FINISHED", sec * 1000 + 300, adj, note)
    private fun st(r: Int, b: String, s: String) = RaceResult("r$r:$b", "r$r", b, s, null)
    val races = (1..3).map { Race("r$it", "reg", it, closedAt = 1L) } + Race("r4", "reg", 4)
    val results = listOf(
        fin(1, "b1", 2710), fin(1, "b2", 2790), fin(1, "b3", 2805), fin(1, "b4", 2850), fin(1, "b5", 2650), st(1, "b6", "DNF"),
        fin(2, "b1", 2600, 120_000, "Frühstart, Einigung +2 min"), fin(2, "b2", 2700), fin(2, "b3", 2690),
        fin(2, "b4", 2760), fin(2, "b5", 2590), fin(2, "b6", 3100),
        fin(3, "b1", 2500), fin(3, "b2", 2560), st(3, "b3", "DNS"), fin(3, "b4", 2700), fin(3, "b5", 2480)
        // b6 in Lauf 3 ohne Ergebnis -> DNC
    )
    fun report() = regattaReport(regatta, boats, races, results)
}

class ExportTest {

    @Test
    fun regattaReportHasOverviewRacesAndFinalPage() {
        val r = Sample.report()
        assertEquals(listOf("Gesamtwertung", "Lauf 1", "Lauf 2", "Lauf 3", "Endergebnis"), r.tables.map { it.title })
        assertTrue(r.tables.last().newPage)
        assertEquals("Mike / Werner", r.officer)
        assertEquals("Samstag, 19. September 2026", r.date)
        assertEquals(6, r.tables.first().rows.size)
        // Spalten Gesamtwertung: Pl, Steuermann, Vorschoter, Boot, YS, L1-L3, Summe
        assertEquals(9, r.tables.first().columns.size)
    }

    @Test
    fun orientationSetting() {
        val r = regattaReport(Sample.regatta, Sample.boats, Sample.races, Sample.results)
        val auto = r.tables.map { it.landscape }
        assertEquals(auto, r.withOrientation(PdfOrientation.AUTO).tables.map { it.landscape })
        assertTrue(r.withOrientation(PdfOrientation.LANDSCAPE).tables.all { it.landscape })
        assertTrue(r.withOrientation(PdfOrientation.PORTRAIT).tables.none { it.landscape })
        assertEquals(PdfOrientation.LANDSCAPE, PdfOrientation.parse("LANDSCAPE"))
        assertEquals(PdfOrientation.AUTO, PdfOrientation.parse(null))
        assertEquals(PdfOrientation.AUTO, PdfOrientation.parse("quatsch"))
        // Querformat: Seiten im PDF-Layout sind breiter als hoch
        val m = TextMeasure { s, size, _ -> s.length * size * 0.5f }
        val pages = layoutReport(r.withOrientation(PdfOrientation.LANDSCAPE), m, true, "Fuß")
        assertTrue(pages.all { it.width > it.height })
    }

    @Test
    fun columnWidthsFollowContent() {
        val m = TextMeasure { s, size, _ -> s.length * size * 0.5f }
        val t = Sample.report().tables.first()            // Gesamtwertung
        for (tableW in listOf(523f, 770f)) {              // A4 hoch / quer
            val w = columnWidths(t, tableW, m)
            assertEquals(tableW, w.sum(), 0.5f)
            // Zahlenspalten (Pl., YS, L1..L3, Summe) bekommen ihre volle Breite
            t.columns.forEachIndexed { i, c ->
                if (c.align != Align.LEFT) {
                    val need = (t.rows.map { m.width(it[i].text, PdfStyle.BODY, it[i].bold) } + m.width(c.header, PdfStyle.BODY, true)).max()
                    assertTrue(w[i] >= need, "Spalte ${c.header} zu schmal")
                }
            }
        }
        // im Querformat passt der lange Name ganz, im Hochformat wird nur er gekürzt
        val q = columnWidths(t, 770f, m)
        val name = "Karl-Heinz Obermüller-Schönberger"
        assertTrue(q[1] - 10f >= m.width(name, PdfStyle.BODY, true))
        val h = columnWidths(t, 523f, m)
        assertTrue(h[1] - 10f < m.width(name, PdfStyle.BODY, true))
    }

    @Test
    fun manualRaceShowsWholeSecondsAndNote() {
        val races = Sample.races.map { if (it.number == 1) it.copy(manual = true) else it }
        val r = regattaReport(Sample.regatta, Sample.boats, races, Sample.results)
        val lauf1 = r.tables[1]
        val paul = lauf1.rows.first { it[1].text == "Paul Schmidt" }
        assertEquals("45:10", paul[5].text)
        assertTrue(lauf1.notes.any { it.startsWith("Nachgetragen") })
        // Lauf 2 mit Uhr: weiter mit Zehnteln und normalem Hinweis
        val lauf2 = r.tables[2]
        assertEquals("43:20,3", lauf2.rows.first { it[1].text == "Paul Schmidt" }[5].text)
        assertTrue(lauf2.notes.none { it.startsWith("Nachgetragen") })
    }

    @Test
    fun raceTableShowsAdjustmentAndNote() {
        val lauf2 = Sample.report().tables[2]
        val paul = lauf2.rows.first { it[1].text == "Paul Schmidt" }
        assertEquals("+2:00", paul[6].text)
        assertTrue(lauf2.notes.any { it.contains("Frühstart") && it.contains("+2:00") })
        val lauf3 = Sample.report().tables[3]
        assertTrue(lauf3.rows.any { it[0].text == "DNC" })
        assertTrue(lauf3.rows.any { it[0].text == "DNS" })
    }

    @Test
    fun discardIsBracketedAndNotNumeric() {
        val rows = Sample.report().tables.first().rows
        val bracketed = rows.flatten().filter { it.text.startsWith("[") }
        assertEquals(6, bracketed.size)                    // ein Streicher je Boot
        assertTrue(bracketed.all { it.number == null && it.muted })
    }

    @Test
    fun formatting() {
        assertEquals("1,5", fmtPoints(1.5))
        assertEquals("7", fmtPoints(7.0))
        assertEquals("-0:30,5", fmtAdjust(-30_500))
        assertEquals("", fmtAdjust(0))
        assertEquals("2026-09-19_Herbstpokal_Brücke", safeFileName("2026-09-19 Herbstpokal/Brücke"))
    }

    @Test
    fun xlsxContainsAllParts() {
        val out = ByteArrayOutputStream()
        writeXlsx(Sample.report(), out)
        val names = mutableListOf<String>()
        ZipInputStream(out.toByteArray().inputStream()).use { z ->
            while (true) names += (z.nextEntry ?: break).name
        }
        assertTrue("[Content_Types].xml" in names)
        assertTrue("xl/workbook.xml" in names)
        assertEquals(5, names.count { it.startsWith("xl/worksheets/sheet") })
    }

    @Test
    fun sheetNamesAndColumns() {
        val t = Table("x", "Lauf: 1/2", emptyList(), emptyList())
        assertEquals(listOf("Lauf  1 2", "Lauf  1 2 (2)"), sheetNames(listOf(t, t)))
        assertEquals("A", colName(0))
        assertEquals("Z", colName(25))
        assertEquals("AA", colName(26))
    }

    @Test
    fun layoutRepeatsHeaderAndNumbersPages() {
        val measure = TextMeasure { s, size, _ -> s.length * size * 0.5f }
        val many = Sample.report().let { r ->
            r.copy(tables = listOf(r.tables.first().copy(rows = List(80) { r.tables.first().rows[it % 6] })))
        }
        val pages = layoutReport(many, measure, hasLogo = true, footerLeft = "Test")
        assertTrue(pages.size >= 2)
        val texts = pages[1].ops.filterIsInstance<TextOp>().map { it.text }
        assertTrue("Gesamtwertung (Fortsetzung)" in texts)
        assertTrue("Steuermann" in texts)
        assertTrue("Seite 2 von ${pages.size}" in texts)
        assertTrue(pages.all { p -> p.ops.any { it is LogoOp } })
    }

    @Test
    fun finalSummaryStartsOnOwnPage() {
        val measure = TextMeasure { s, size, _ -> s.length * size * 0.5f }
        val pages = layoutReport(Sample.report(), measure, hasLogo = false, footerLeft = "")
        val last = pages.last().ops.filterIsInstance<TextOp>().map { it.text }
        assertTrue("Endergebnis" in last)
        assertTrue("Lauf 3" !in last)
    }
}
