package de.regatta.scoring

import kotlin.math.min
import kotlin.math.roundToLong

enum class Status { FINISHED, DNF, DNS, DSQ, RET, DNC }

/** Ein Boot in einem Lauf. elapsedMillis = Zielzeit minus Startzeit (aus Zeitstempeln). */
data class RaceEntry(
    val id: String,
    val yardstick: Double,
    val status: Status,
    val elapsedMillis: Long? = null
)

/** Streicher-Einstellung: aktiv, ab wie vielen Läufen/Regatten, wie viele. */
data class DiscardRule(
    val enabled: Boolean = false,
    val minRaces: Int = 4,
    val count: Int = 1
)

data class SeriesRow(
    val id: String,
    val scores: List<Double>,   // Originalpunkte je Lauf/Regatta
    val kept: List<Double>,     // gewertete Punkte (ohne Streicher), aufsteigend
    val total: Double,
    val rank: Int               // geteilter Rang bei echtem Gleichstand
)

/** Berechnete Zeit in ganzen Sekunden: Zeit * 100 / YS. */
fun correctedSeconds(e: RaceEntry): Long {
    val ms = requireNotNull(e.elapsedMillis) { "Zielzeit fehlt für ${e.id}" }
    return (ms / 1000.0 * 100.0 / e.yardstick).roundToLong()
}

/**
 * Punkte eines Laufs (Low-Point). Alle gemeldeten Boote der Regatta müssen
 * enthalten sein; wer nicht am Start war, bekommt Status DNC.
 * - Ziel: Platz nach berechneter Zeit, bei Gleichstand Mittelwert der Plätze (A7)
 * - DNF/DNS/DSQ/RET: Boote im Startgebiet (alle außer DNC) + 1
 * - DNC: Anzahl gemeldeter Boote + 1
 */
fun scoreRace(entries: List<RaceEntry>): Map<String, Double> {
    val registered = entries.size
    val startArea = entries.count { it.status != Status.DNC }
    val finishers = entries.filter { it.status == Status.FINISHED }
        .map { it to correctedSeconds(it) }
        .sortedBy { it.second }

    val points = mutableMapOf<String, Double>()
    var i = 0
    while (i < finishers.size) {
        var j = i
        while (j + 1 < finishers.size && finishers[j + 1].second == finishers[i].second) j++
        val avg = ((i + 1) + (j + 1)) / 2.0
        for (k in i..j) points[finishers[k].first.id] = avg
        i = j + 1
    }
    for (e in entries) {
        when (e.status) {
            Status.FINISHED -> {}
            Status.DNC -> points[e.id] = registered + 1.0
            else -> points[e.id] = startArea + 1.0
        }
    }
    return points
}

/** Wie viele Ergebnisse bei n Läufen/Regatten gestrichen werden (mindestens eines bleibt). */
fun discardCount(n: Int, rule: DiscardRule): Int =
    if (rule.enabled && n >= rule.minRaces) min(rule.count, n - 1).coerceAtLeast(0) else 0

/** Positionen (0-basiert) der gestrichenen Ergebnisse; bei gleichen Werten fällt der spätere Lauf weg. */
fun discardedIndices(scores: List<Double>, rule: DiscardRule): Set<Int> {
    val drop = discardCount(scores.size, rule)
    if (drop == 0) return emptySet()
    return scores.indices
        .sortedWith(compareByDescending<Int> { scores[it] }.thenByDescending { it })
        .take(drop)
        .toSet()
}

/**
 * Gesamtwertung (Regatta aus Läufen oder Meisterschaft aus Regatten).
 * scores: id -> Punkte je Lauf (alle Listen gleich lang, gleiche Reihenfolge).
 * Streicher: die schlechtesten [count] Ergebnisse, aber nur wenn enabled
 * und Anzahl >= minRaces. Gleichstand nach A8:
 * 1) beste Ergebnisse (ohne Streicher) der Reihe nach vergleichen
 * 2) Ergebnis im letzten Lauf
 */
fun scoreSeries(scores: Map<String, List<Double>>, rule: DiscardRule): List<SeriesRow> {
    val rows = scores.map { (id, list) ->
        val n = list.size
        val drop = discardCount(n, rule)
        val kept = list.sortedDescending().drop(drop).sorted()
        Triple(id, list, kept)
    }

    val cmp = Comparator<Triple<String, List<Double>, List<Double>>> { a, b ->
        val t = a.third.sum().compareTo(b.third.sum())
        if (t != 0) return@Comparator t
        for (k in 0 until min(a.third.size, b.third.size)) {
            val c = a.third[k].compareTo(b.third[k])
            if (c != 0) return@Comparator c
        }
        val la = a.second.lastOrNull() ?: 0.0
        val lb = b.second.lastOrNull() ?: 0.0
        la.compareTo(lb)
    }

    val sorted = rows.sortedWith(cmp)
    val result = mutableListOf<SeriesRow>()
    var rank = 1
    sorted.forEachIndexed { idx, r ->
        if (idx > 0 && cmp.compare(sorted[idx - 1], r) != 0) rank = idx + 1
        result += SeriesRow(r.first, r.second, r.third, r.third.sum(), rank)
    }
    return result
}

/**
 * Vereinsmeisterschaft: je Regatta Steuermann -> Platz in dieser Regatta.
 * Teilnehmer = jeder Steuermann mit mindestens einer Regatta.
 * Nicht gesegelte Regatta = DNC = Teilnehmerzahl + 1.
 */
fun scoreChampionship(
    regattaPlacings: List<Map<String, Int>>,
    rule: DiscardRule
): List<SeriesRow> {
    val helms = regattaPlacings.flatMap { it.keys }.toSet()
    val dnc = helms.size + 1.0
    val scores = helms.associateWith { h ->
        regattaPlacings.map { it[h]?.toDouble() ?: dnc }
    }
    return scoreSeries(scores, rule)
}
