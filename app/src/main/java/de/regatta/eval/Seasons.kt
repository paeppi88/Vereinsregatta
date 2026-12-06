package de.regatta.eval

import de.regatta.data.Regatta
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Regatten eines Jahres für die Startseite. year = null: Datum ohne lesbares Jahr. */
data class YearGroup(val year: Int?, val regattas: List<Regatta>)

/**
 * Gliedert die Regatten nach Jahr: neuestes Jahr oben, im Jahr die neueste Regatta oben
 * (bei gleichem Datum nach Name). Nachgetragene ältere Regatten landen so immer in ihrem Jahr.
 */
fun groupByYear(regattas: List<Regatta>): List<YearGroup> =
    regattas.groupBy { seasonOf(it) }
        .map { (year, list) ->
            YearGroup(year, list.sortedWith(compareByDescending<Regatta> { it.date.trim() }.thenBy { it.name.lowercase(Locale.GERMAN) }))
        }
        .sortedWith(compareByDescending<YearGroup> { it.year ?: Int.MIN_VALUE })

private val DE_DATE = DateTimeFormatter.ofPattern("EEE, dd.MM.yyyy", Locale.GERMAN)

/** "2025-06-14" -> "Sa., 14.06.2025"; unlesbares Datum bleibt wie es ist. */
fun formatDateDe(iso: String): String =
    runCatching { LocalDate.parse(iso.trim()).format(DE_DATE) }.getOrDefault(iso)
