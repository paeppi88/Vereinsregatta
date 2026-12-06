package de.regatta.eval

import de.regatta.data.Boat
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import de.regatta.scoring.DiscardRule
import de.regatta.scoring.discardedIndices
import de.regatta.scoring.scoreChampionship
import java.util.Locale

/** Alle Daten einer Regatta, die für die Meisterschaft gebraucht werden. */
data class RegattaInput(
    val regatta: Regatta,
    val boats: List<Boat>,
    val races: List<Race>,
    val results: List<RaceResult>
)

/** Eine Regatta der Saison, wie sie in der Meisterschaft erscheint. */
data class ChampionshipRegatta(
    val regatta: Regatta,
    val scoredRaces: Int,        // abgeschlossene Läufe
    val counted: Boolean,        // zählt (Haken gesetzt und mind. ein abgeschlossener Lauf)
    val includesDemo: Boolean
)

data class ChampionshipRow(
    val helmName: String,
    val placings: List<Int?>,    // Regattaplatz je gewerteter Regatta, null = nicht gesegelt (DNC)
    val points: List<Double>,    // Punkte je gewerteter Regatta
    val discarded: Set<Int>,     // Positionen der Streicher
    val total: Double,
    val rank: Int
) {
    val sailed: Int get() = placings.count { it != null }
}

/** Ein Steuermann der Saison (aus den gewerteten Regatten), Mitglied oder Gast. */
data class SeasonHelm(
    val key: String,
    val name: String,
    val guest: Boolean,
    val regattas: Int            // in wie vielen gewerteten Regatten gesegelt
)

data class Championship(
    val year: Int,
    val regattas: List<ChampionshipRegatta>,   // alle Regatten der Saison, nach Datum
    val counted: List<ChampionshipRegatta>,    // nur die gewerteten, in Wertungsreihenfolge
    val rows: List<ChampionshipRow>,
    val dncPoints: Double,
    val helms: List<SeasonHelm> = emptyList()  // alle Steuerleute der Saison, nach Name
) {
    val includesDemo: Boolean get() = counted.any { it.includesDemo }
    val guests: List<SeasonHelm> get() = helms.filter { it.guest }
}

/** Jahr der Saison aus dem Regattadatum (JJJJ-MM-TT). */
fun seasonOf(r: Regatta): Int? = r.date.trim().take(4).toIntOrNull()

/**
 * Schlüssel für den Steuermann über die Saison: Groß-/Kleinschreibung und
 * doppelte Leerzeichen spielen keine Rolle ("Anna  Meyer" = "anna meyer").
 */
fun helmKey(name: String): String = name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.GERMAN)

/** Gäste einer Saison, gespeichert als Steuermann-Schlüssel, einer pro Zeile. */
fun parseGuestKeys(stored: String): Set<String> =
    stored.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()

/** Markiert einen Steuermann als Gast bzw. wieder als Mitglied; Ergebnis zum Speichern. */
fun setGuest(stored: String, key: String, guest: Boolean): String {
    val keys = parseGuestKeys(stored).toMutableSet()
    if (guest) keys += key else keys -= key
    return keys.sorted().joinToString("\n")
}

/**
 * Vereinsmeisterschaft einer Saison.
 * - Gewertet werden Regatten des Jahres mit Haken "zählt zur Meisterschaft" und
 *   mindestens einem abgeschlossenen Lauf, sortiert nach Datum (dann Name).
 * - Regattaplatz je Steuermann aus der Regattawertung (mit deren Streicher-Einstellung).
 *   Steuert jemand in einer Regatta mehrere Boote, zählt der bessere Platz.
 * - Gäste (guestKeys, je Saison) werden herausgerechnet: Die Regattawertung bleibt wie sie ist,
 *   die Mitglieder rücken im Endergebnis nach (Platz = 1 + Mitglieder mit besserem Platz;
 *   Gleichstand bleibt Gleichstand). Gäste zählen auch nicht als Teilnehmer.
 * - Nicht gesegelte Regatta = DNC = Teilnehmer + 1 (siehe scoreChampionship).
 * - Angezeigter Name = Schreibweise aus der letzten gesegelten Regatta.
 */
fun computeChampionship(
    year: Int,
    inputs: List<RegattaInput>,
    rule: DiscardRule,
    guestKeys: Set<String> = emptySet()
): Championship {
    val season = inputs
        .filter { !it.regatta.deleted && seasonOf(it.regatta) == year }
        .sortedWith(compareBy<RegattaInput> { it.regatta.date }.thenBy { it.regatta.name }.thenBy { it.regatta.id })

    val infos = mutableListOf<ChampionshipRegatta>()
    val placings = mutableListOf<Map<String, Int>>()
    val displayName = mutableMapOf<String, String>()
    val sailedCount = mutableMapOf<String, Int>()

    for (inp in season) {
        val r = inp.regatta
        val regattaRule = DiscardRule(r.discardEnabled, r.discardMinRaces, r.discardCount)
        val boats = inp.boats.filter { !it.deleted && it.regattaId == r.id }
        val races = inp.races.filter { it.regattaId == r.id }
        val st = computeStandings(boats, races, inp.results, regattaRule)
        val counted = r.inChampionship && st.rows.isNotEmpty()
        infos += ChampionshipRegatta(r, st.raceNumbers.size, counted, st.includesDemo)
        if (!counted) continue

        // Schreibweise und Anzahl Regatten für alle (auch Gäste)
        st.rows.map { it.boat.helmName.trim() }.filter { it.isNotEmpty() }.forEach { name ->
            displayName[helmKey(name)] = name.replace(Regex("\\s+"), " ")
        }
        st.rows.map { helmKey(it.boat.helmName) }.filter { it.isNotEmpty() }.toSet().forEach { key ->
            sailedCount[key] = (sailedCount[key] ?: 0) + 1
        }

        // Gäste herausnehmen, Mitglieder rücken nach
        val members = st.rows.filter { helmKey(it.boat.helmName) !in guestKeys }
        val byHelm = mutableMapOf<String, Int>()
        for (row in members) {
            val key = helmKey(row.boat.helmName)
            if (key.isEmpty()) continue
            val place = 1 + members.count { it.rank < row.rank }
            val prev = byHelm[key]
            if (prev == null || place < prev) byHelm[key] = place
        }
        placings += byHelm
    }

    val countedInfos = infos.filter { it.counted }
    val dnc = placings.flatMap { it.keys }.toSet().size + 1.0
    val rows = scoreChampionship(placings, rule).map { s ->
        ChampionshipRow(
            helmName = displayName.getValue(s.id),
            placings = placings.map { it[s.id] },
            points = s.scores,
            discarded = discardedIndices(s.scores, rule),
            total = s.total,
            rank = s.rank
        )
    }
    val helms = sailedCount.keys.map { k ->
        SeasonHelm(k, displayName.getValue(k), k in guestKeys, sailedCount.getValue(k))
    }.sortedWith(compareBy<SeasonHelm> { it.name.lowercase(Locale.GERMAN) }.thenBy { it.key })
    return Championship(year, infos, countedInfos, rows, dnc, helms)
}
