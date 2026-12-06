package de.regatta.backup

import de.regatta.data.Regatta
import de.regatta.eval.computeStandings
import de.regatta.eval.formatDateDe
import de.regatta.export.Report
import de.regatta.export.regattaReport
import de.regatta.scoring.DiscardRule
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Eine Regatta, deren Ergebnis-PDF mit der Mail-Sicherung verschickt wird. */
class MailRegatta(val regatta: Regatta, val report: Report, val podium: List<String>)

/**
 * Regatten eines Tages für die Mail: nicht gelöscht, Datum = [day], mindestens ein
 * abgeschlossener Lauf (sonst gibt es noch nichts zu werten). Nach Name sortiert.
 */
/** includeBriefing = Steuerleutebesprechung mit ins PDF (Einstellung unter ☰ > Besprechung). */
fun mailRegattas(d: BackupData, day: LocalDate, includeBriefing: Boolean = false): List<MailRegatta> {
    val iso = day.toString()
    return d.regattas
        .filter { !it.deleted && it.date.trim() == iso }
        .sortedBy { it.name.lowercase(Locale.GERMAN) }
        .mapNotNull { reg ->
            val races = d.races.filter { it.regattaId == reg.id && !it.deleted }
            if (races.none { it.closedAt != null }) return@mapNotNull null
            val boats = d.boats.filter { it.regattaId == reg.id && !it.deleted }
            val raceIds = races.map { it.id }.toSet()
            val results = d.results.filter { it.raceId in raceIds && !it.deleted }
            val rule = DiscardRule(reg.discardEnabled, reg.discardMinRaces, reg.discardCount)
            val podium = computeStandings(boats, races, results, rule).rows
                .filter { it.rank <= 3 }
                .map { "${it.rank}. ${it.boat.helmName} (${it.boat.boatType})" }
            val briefing = if (includeBriefing) d.briefingItems.filter { it.regattaId == reg.id && !it.deleted } else emptyList()
            MailRegatta(reg, regattaReport(reg, boats, races, results, briefing), podium)
        }
}

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** Betreff, z. B. "Vereinsregatta 14.06.2026: Herbstpokal – Ergebnis + Sicherung". */
fun mailSubject(day: LocalDate, regs: List<MailRegatta>, createdAt: Long): String =
    if (regs.isEmpty()) "Vereinsregatta Sicherung ${formatBackupTime(createdAt)}"
    else "Vereinsregatta ${day.format(SHORT_DATE)}: ${regs.joinToString(", ") { it.regatta.name }} – Ergebnis + Sicherung"

/** Text der Mail: Endergebnis (Plätze 1–3) je Regatta, dann Hinweis zur Sicherung. */
fun mailText(d: BackupData, regs: List<MailRegatta>): String = buildString {
    regs.forEach { r ->
        append("${r.regatta.name} (${formatDateDe(r.regatta.date)})\n")
        if (r.podium.isEmpty()) append("Noch keine Wertung.\n") else r.podium.forEach { append(it).append('\n') }
        append('\n')
    }
    if (regs.isNotEmpty()) append("Das vollständige Ergebnis steht im angehängten PDF.\n\n")
    append("Sicherung der App Vereinsregatta vom ${formatBackupTime(d.createdAt)}.\n")
    append(d.summary().text()).append("\n\n")
    append("Wiederherstellen: Datei aufs Handy laden, in der App ☰ > Einstellungen & Datensicherung > \"Sicherung einlesen\".")
}
