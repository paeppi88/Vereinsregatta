package de.regatta.export

import de.regatta.briefing.briefingDoneAt
import de.regatta.briefing.formatTime
import de.regatta.data.BriefingItem
import java.time.ZoneId
import de.regatta.data.Boat
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import de.regatta.eval.Championship
import de.regatta.eval.computeStandings
import de.regatta.eval.raceLines
import de.regatta.scoring.DiscardRule
import de.regatta.scoring.Status
import de.regatta.scoring.discardCount
import de.regatta.timer.StartSequence
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/*
 * Berichtsmodell für den Export: eine Folge von Tabellen, unabhängig vom Format.
 * Daraus entstehen das PDF (PdfLayout.kt) und die Excel-Datei (Xlsx.kt).
 */

enum class Align { LEFT, RIGHT, CENTER }

data class Column(
    val header: String,
    val weight: Float,               // relative Breite im PDF
    val align: Align = Align.LEFT,
    val excelWidth: Double = 12.0    // Spaltenbreite in Excel (Zeichen)
)

/** Zelle: Text für PDF; number gesetzt = in Excel als Zahl. muted = grau (z. B. Streicher). */
data class Cell(
    val text: String,
    val number: Double? = null,
    val bold: Boolean = false,
    val muted: Boolean = false
)

data class Table(
    val title: String,
    val sheetName: String,
    val columns: List<Column>,
    val rows: List<List<Cell>>,
    val notes: List<String> = emptyList(),
    val newPage: Boolean = false,
    val landscape: Boolean = false
)

data class Report(
    val title: String,
    val date: String,        // schon formatiert, z. B. "Samstag, 12. Juli 2026"
    val officer: String,     // Wettfahrtsleitung, leer = nicht anzeigen
    val tables: List<Table>,
    val fileBase: String     // Dateiname ohne Endung
)

/** PDF-Ausrichtung (Einstellung): automatisch = quer nur bei vielen Läufen/Regatten. */
enum class PdfOrientation(val label: String) {
    AUTO("Automatisch"),
    PORTRAIT("Immer Hochformat"),
    LANDSCAPE("Immer Querformat");

    companion object {
        fun parse(s: String?): PdfOrientation = entries.firstOrNull { it.name == s } ?: AUTO
    }
}

/** Setzt die Ausrichtung aller Tabellen; AUTO lässt die automatische Wahl stehen. */
fun Report.withOrientation(o: PdfOrientation): Report = when (o) {
    PdfOrientation.AUTO -> this
    PdfOrientation.PORTRAIT -> copy(tables = tables.map { it.copy(landscape = false) })
    PdfOrientation.LANDSCAPE -> copy(tables = tables.map { it.copy(landscape = true) })
}

// ---------- Formatierung ----------

private val GERMAN = Locale.GERMAN

fun fmtPoints(p: Double): String =
    if (p % 1.0 == 0.0) p.toLong().toString() else String.format(GERMAN, "%.1f", p)

fun fmtYardstick(d: Double): String =
    if (d % 1.0 == 0.0) d.toLong().toString() else String.format(GERMAN, "%.1f", d)

/** "2026-07-12" -> "Sonntag, 12. Juli 2026"; ungültig = unverändert. */
fun fmtDateLong(iso: String): String = runCatching {
    LocalDate.parse(iso.trim()).format(DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", GERMAN))
}.getOrDefault(iso)

/** Korrektur als "+2:00" / "-0:30,5". */
fun fmtAdjust(ms: Long): String {
    if (ms == 0L) return ""
    val a = abs(ms)
    val t = if (a % 1000 == 0L) StartSequence.formatClock(a / 1000) else StartSequence.formatClockTenths(a)
    return (if (ms > 0) "+" else "-") + t
}

/** Dateiname ohne problematische Zeichen. */
fun safeFileName(s: String): String =
    s.trim().replace(Regex("[^A-Za-z0-9ÄÖÜäöüß._ -]"), " ").trim().replace(Regex("\\s+"), "_").take(60).ifEmpty { "Export" }

private fun text(s: String, bold: Boolean = false, muted: Boolean = false) = Cell(s, null, bold, muted)
private fun num(d: Double, bold: Boolean = false, muted: Boolean = false, label: String = fmtPoints(d)) =
    Cell(label, d, bold, muted)

private fun discardNote(rule: DiscardRule, n: Int, unit: String): String =
    if (!rule.enabled) "Keine Streicher."
    else "Streicher: ${rule.count} ab ${rule.minRaces} $unit; hier ${discardCount(n, rule)} gestrichen, in [ ] markiert."

// ---------- Regatta ----------

/**
 * Regatta-Bericht: Gesamtwertung mit Punkten je Lauf, dann jeder abgeschlossene Lauf
 * mit Zeiten und Korrekturen, zuletzt noch einmal nur die Gesamtwertung (eigene Seite).
 */
/**
 * Steuerleutebesprechung als Tabelle: abgehakte Punkte mit Wert, offene Punkte als Hinweis.
 * null = nichts abgehakt (dann kein Block im Export).
 */
fun briefingTable(items: List<BriefingItem>, zone: ZoneId = ZoneId.systemDefault()): Table? {
    val live = items.filter { !it.deleted }.sortedBy { it.position }
    val done = live.filter { it.checked }
    if (done.isEmpty()) return null
    val at = briefingDoneAt(live)
    val title = "Steuerleutebesprechung" + (at?.let { " (abgeschlossen ${formatTime(it, zone)} Uhr)" } ?: "")
    val cols = listOf(
        Column("Punkt", 2.2f, Align.LEFT, 36.0),
        Column("Festgelegt", 2.8f, Align.LEFT, 44.0)
    )
    val rows = done.map { listOf(text(it.title, bold = true), text(it.value.trim().ifEmpty { "besprochen" })) }
    val open = live.filter { !it.checked }
    val notes = if (open.isEmpty()) emptyList() else listOf("Nicht abgehakt: " + open.joinToString(", ") { it.title })
    return Table(title, "Besprechung", cols, rows, notes)
}

fun regattaReport(
    regatta: Regatta,
    boats: List<Boat>,
    races: List<Race>,
    results: List<RaceResult>,
    briefing: List<BriefingItem> = emptyList()
): Report {
    val rule = DiscardRule(regatta.discardEnabled, regatta.discardMinRaces, regatta.discardCount)
    val st = computeStandings(boats, races, results, rule)
    val n = st.raceNumbers.size
    val closed = races.filter { it.closedAt != null && !it.deleted }.sortedBy { it.number }
    val tables = mutableListOf<Table>()

    val baseNotes = listOf(
        "Low-Point-System (WR Anhang A). Berechnete Zeit = gesegelte Zeit × 100 / Yardstick, auf ganze Sekunden.",
        "DNF/DNS/DSQ/RET = Boote im Startgebiet + 1, DNC (nicht gestartet) = gemeldete Boote + 1.",
        discardNote(rule, n, "Läufen") + " Gleichstand nach A8."
    ) + if (st.includesDemo) listOf("Achtung: Enthält Demo-Lauf(e).") else emptyList()

    // 1) Gesamtwertung mit Läufen
    val cols = listOf(
        Column("Pl.", 0.55f, Align.RIGHT, 5.0),
        Column("Steuermann", 2.2f, Align.LEFT, 22.0),
        Column("Vorschoter", 1.8f, Align.LEFT, 20.0),
        Column("Boot", 1.6f, Align.LEFT, 16.0),
        Column("YS", 0.6f, Align.RIGHT, 6.0)
    ) + st.raceNumbers.map { Column("L$it", 1.0f, Align.RIGHT, 8.0) } +
        Column("Summe", 0.9f, Align.RIGHT, 9.0)
    val rows = st.rows.map { r ->
        listOf(
            num(r.rank.toDouble(), bold = true, label = "${r.rank}."),
            text(r.boat.helmName, bold = true),
            text(r.boat.crewName),
            text(r.boat.boatType),
            num(r.boat.yardstick, label = fmtYardstick(r.boat.yardstick))
        ) + r.points.indices.map { i ->
            val p = fmtPoints(r.points[i])
            val s = r.statuses[i]
            val lbl = if (s == Status.FINISHED) p else "$p $s"
            val disc = i in r.discarded
            Cell(if (disc) "[$lbl]" else lbl, if (s == Status.FINISHED && !disc) r.points[i] else null, muted = disc)
        } + num(r.total, bold = true)
    }
    tables += Table("Gesamtwertung", "Gesamtwertung", cols, rows, baseNotes, landscape = n > 6)
    briefingTable(briefing)?.let { tables += it }

    // 2) Einzelne Läufe
    for (race in closed) {
        val lines = raceLines(boats, race, results)
        val rc = listOf(
            Column("Pl.", 0.6f, Align.RIGHT, 6.0),
            Column("Steuermann", 2.0f, Align.LEFT, 22.0),
            Column("Vorschoter", 1.6f, Align.LEFT, 20.0),
            Column("Boot", 1.4f, Align.LEFT, 16.0),
            Column("YS", 0.55f, Align.RIGHT, 6.0),
            Column("Zielzeit", 1.0f, Align.RIGHT, 11.0),
            Column("Korr.", 0.8f, Align.RIGHT, 9.0),
            Column("Berechnet", 1.25f, Align.RIGHT, 11.0),
            Column("Pkt.", 0.7f, Align.RIGHT, 8.0)
        )
        val rr = lines.map { l ->
            val fin = l.status == Status.FINISHED
            listOf(
                if (fin) text(fmtPoints(l.points) + ".") else text(l.status.name),
                text(l.boat.helmName, bold = true),
                text(l.boat.crewName),
                text(l.boat.boatType),
                num(l.boat.yardstick, label = fmtYardstick(l.boat.yardstick)),
                text(l.finishMillis?.let {
                    // Nachgetragene Zeiten sind ganze Sekunden, dort keine Zehntel zeigen
                    if (race.manual) StartSequence.formatClock(it / 1000) else StartSequence.formatClockTenths(it)
                } ?: ""),
                text(fmtAdjust(l.adjustMillis)),
                text(l.correctedSeconds?.let { StartSequence.formatClock(it) } ?: ""),
                num(l.points)
            )
        }
        val notes = lines.filter { it.adjustMillis != 0L }.map { l ->
            "Korrektur ${l.boat.helmName}: ${fmtAdjust(l.adjustMillis)}" + if (l.note.isNotBlank()) " - ${l.note.trim()}" else ""
        } + (if (race.demo) listOf("Demo-Lauf (verkürzter Countdown).") else emptyList()) +
            (if (race.manual) "Nachgetragen: Zielzeit = gesegelte Zeit laut Protokoll; Berechnet = (Zielzeit + Korrektur) × 100 / YS."
            else "Zielzeit = gemessen ab Startsignal; Berechnet = (Zielzeit + Korrektur) × 100 / YS.")
        tables += Table("Lauf ${race.number}", "Lauf ${race.number}", rc, rr, notes)
    }

    // 3) Zum Schluss nur die Gesamtwertung
    val sc = listOf(
        Column("Platz", 0.7f, Align.RIGHT, 7.0),
        Column("Steuermann", 2.4f, Align.LEFT, 24.0),
        Column("Vorschoter", 2.0f, Align.LEFT, 22.0),
        Column("Boot", 1.7f, Align.LEFT, 16.0),
        Column("YS", 0.6f, Align.RIGHT, 6.0),
        Column("Punkte", 0.9f, Align.RIGHT, 9.0)
    )
    val sr = st.rows.map { r ->
        listOf(
            num(r.rank.toDouble(), bold = true, label = "${r.rank}."),
            text(r.boat.helmName, bold = true),
            text(r.boat.crewName),
            text(r.boat.boatType),
            num(r.boat.yardstick, label = fmtYardstick(r.boat.yardstick)),
            num(r.total, bold = true)
        )
    }
    tables += Table(
        "Endergebnis", "Endergebnis", sc, sr,
        listOf("$n ${if (n == 1) "Lauf" else "Läufe"} gewertet. " + discardNote(rule, n, "Läufen")),
        newPage = true
    )

    return Report(
        title = regatta.name,
        date = fmtDateLong(regatta.date),
        officer = regatta.raceOfficer.trim(),
        tables = tables,
        fileBase = safeFileName("${regatta.date}_${regatta.name}")
    )
}

// ---------- Vereinsmeisterschaft ----------

fun championshipReport(c: Championship, rule: DiscardRule): Report {
    val n = c.counted.size
    val cols = listOf(
        Column("Pl.", 0.55f, Align.RIGHT, 5.0),
        Column("Steuermann", 2.4f, Align.LEFT, 24.0)
    ) + (1..n).map { Column("R$it", 1.0f, Align.RIGHT, 8.0) } + listOf(
        Column("Summe", 0.9f, Align.RIGHT, 9.0),
        Column("Gesegelt", 0.9f, Align.RIGHT, 9.0)
    )
    val rows = c.rows.map { r ->
        listOf(num(r.rank.toDouble(), bold = true, label = "${r.rank}."), text(r.helmName, bold = true)) +
            r.points.indices.map { i ->
                val pl = r.placings[i]
                val lbl = if (pl == null) "${fmtPoints(r.points[i])} DNC" else fmtPoints(r.points[i])
                val disc = i in r.discarded
                Cell(if (disc) "[$lbl]" else lbl, if (pl != null && !disc) r.points[i] else null, muted = disc)
            } + listOf(num(r.total, bold = true), Cell("${r.sailed} von $n", r.sailed.toDouble()))
    }
    val notes = c.counted.mapIndexed { i, cr -> "R${i + 1} = ${cr.regatta.name} (${fmtDateLong(cr.regatta.date)})" } +
        "Punkte = Platz in der Regattawertung. Nicht gesegelt = DNC = Teilnehmer + 1 = ${fmtPoints(c.dncPoints)} Punkte." +
        (if (c.guests.isEmpty()) emptyList() else listOf(
            "Gäste nicht gewertet: ${c.guests.joinToString(", ") { it.name }}. " +
                "Die Vereinsmitglieder rücken in der Regattawertung nach."
        )) +
        (discardNote(rule, n, "Regatten") + " Gleichstand nach A8.") +
        (if (c.includesDemo) listOf("Achtung: Enthält Regatten mit Demo-Lauf.") else emptyList())
    val table = Table("Gesamtwertung", "Meisterschaft ${c.year}", cols, rows, notes, landscape = n > 8)
    return Report(
        title = "Vereinsmeisterschaft ${c.year}",
        date = "Stand: " + LocalDate.now().format(DateTimeFormatter.ofPattern("d. MMMM yyyy", GERMAN)),
        officer = "",
        tables = listOf(table),
        fileBase = safeFileName("Vereinsmeisterschaft_${c.year}")
    )
}
