package de.regatta.eval

import de.regatta.data.Boat
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.scoring.DiscardRule
import de.regatta.scoring.RaceEntry
import de.regatta.scoring.Status
import de.regatta.scoring.discardedIndices
import de.regatta.scoring.scoreRace
import de.regatta.scoring.scoreSeries

data class StandingRow(
    val boat: Boat,
    val points: List<Double>,      // Punkte je gewertetem Lauf
    val statuses: List<Status>,    // Status je gewertetem Lauf
    val discarded: Set<Int>,       // Positionen der Streicher
    val total: Double,
    val rank: Int
)

data class Standings(
    val raceNumbers: List<Int>,
    val rows: List<StandingRow>,
    val includesDemo: Boolean
)

/** Aus Ergebnis eines Laufs den Wertungseintrag bauen. Fehlendes oder ungültiges Ergebnis = DNC. */
private fun entryFor(b: Boat, res: RaceResult?): RaceEntry {
    val st = res?.let { runCatching { Status.valueOf(it.status) }.getOrNull() }
    if (res == null || st == null) return RaceEntry(b.id, b.yardstick, Status.DNC)
    if (st == Status.FINISHED) {
        val t = res.finishMillis ?: return RaceEntry(b.id, b.yardstick, Status.DNC)
        return RaceEntry(b.id, b.yardstick, st, (t + res.adjustMillis).coerceAtLeast(0L))
    }
    return RaceEntry(b.id, b.yardstick, st, null)
}

/**
 * Wertung einer Regatta über alle abgeschlossenen Läufe (Low-Point, Yardstick,
 * optional Streicher, Gleichstand nach A8).
 */
fun computeStandings(
    boats: List<Boat>,
    races: List<Race>,
    results: List<RaceResult>,
    rule: DiscardRule
): Standings {
    val closed = races.filter { it.closedAt != null && !it.deleted }.sortedBy { it.number }
    val numbers = closed.map { it.number }
    val demo = closed.any { it.demo }
    if (closed.isEmpty() || boats.isEmpty()) return Standings(numbers, emptyList(), demo)

    val pointsByBoat = boats.associate { it.id to mutableListOf<Double>() }
    val statusByBoat = boats.associate { it.id to mutableListOf<Status>() }

    for (race in closed) {
        val byBoat = results.filter { it.raceId == race.id && !it.deleted }.associateBy { it.boatId }
        val entries = boats.map { entryFor(it, byBoat[it.id]) }
        val pts = scoreRace(entries)
        for (e in entries) {
            pointsByBoat.getValue(e.id).add(pts.getValue(e.id))
            statusByBoat.getValue(e.id).add(e.status)
        }
    }

    val boatById = boats.associateBy { it.id }
    val rows = scoreSeries(pointsByBoat, rule).map { s ->
        StandingRow(
            boat = boatById.getValue(s.id),
            points = s.scores,
            statuses = statusByBoat.getValue(s.id),
            discarded = discardedIndices(s.scores, rule),
            total = s.total,
            rank = s.rank
        )
    }
    return Standings(numbers, rows, demo)
}

/** Ein Boot in einem abgeschlossenen Lauf, für Ergebnislisten und Export. */
data class RaceLine(
    val boat: Boat,
    val status: Status,
    val finishMillis: Long?,      // gemessene Zeit seit Startsignal (ohne Korrektur)
    val adjustMillis: Long,       // Zuschlag (+) / Abzug (-)
    val note: String,             // Grund der Korrektur
    val correctedSeconds: Long?,  // berechnete Zeit (mit Korrektur), nur im Ziel
    val points: Double
) {
    /** Gesegelte Zeit inkl. Korrektur. */
    val elapsedMillis: Long? get() = finishMillis?.let { (it + adjustMillis).coerceAtLeast(0L) }
}

/** Einzelergebnis eines Laufs: sortiert nach Punkten, dann Steuermann. */
fun raceLines(boats: List<Boat>, race: Race, results: List<RaceResult>): List<RaceLine> {
    val byBoat = results.filter { it.raceId == race.id && !it.deleted }.associateBy { it.boatId }
    val entries = boats.map { entryFor(it, byBoat[it.id]) }
    val pts = scoreRace(entries)
    return entries.map { e ->
        val res = byBoat[e.id]
        val boat = boats.first { it.id == e.id }
        RaceLine(
            boat = boat,
            status = e.status,
            finishMillis = if (e.status == Status.FINISHED) res?.finishMillis else null,
            adjustMillis = if (e.status == Status.FINISHED) res?.adjustMillis ?: 0L else 0L,
            note = res?.note.orEmpty(),
            correctedSeconds = if (e.status == Status.FINISHED) de.regatta.scoring.correctedSeconds(e) else null,
            points = pts.getValue(e.id)
        )
    }.sortedWith(compareBy<RaceLine> { it.points }.thenBy { it.boat.helmName.lowercase() })
}
