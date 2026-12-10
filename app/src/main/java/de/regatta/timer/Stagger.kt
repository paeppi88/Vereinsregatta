package de.regatta.timer

/**
 * Versetzter Start (v0.19): mehrere Startgruppen im Abstand von 5 Minuten, gemeinsame Wertung.
 * Der Start einer Gruppe ist zugleich das 5-Minuten-Signal der nächsten.
 *
 * Jede Meldung speichert "earlier" = um wie viele Starts sie VOR dem Hauptstart startet
 * (0 = Hauptstart, 1 = 5 min früher, 2 = 10 min früher ...). Bei n Starts hat eine Meldung
 * den Startindex n-1-earlier (0 = erster Start, beginnt bei 0:00 der Uhr).
 *
 * Zeitmarken zählen ab dem ersten Start. Ein Ergebnis speichert die GESEGELTE Zeit, also
 * Zeitmarke minus Versatz der eigenen Gruppe. Damit bleiben Wertung, Export und Nachtragen
 * unverändert, und ein zweites Handy (v0.20) kann Ergebnisse ohne Umrechnung liefern.
 */
object Stagger {
    const val INTERVAL_MS = 300_000L
    const val MAX_EARLIER = 5

    fun intervalMs(demo: Boolean): Long =
        if (demo) INTERVAL_MS / StartSequence.DEMO_DIVISOR else INTERVAL_MS

    // ---------- Einteilung ----------

    /** "bootId=1;bootId=2" (sortiert, nur Einträge > 0 nötig, 0 wird aber auch gelesen). */
    fun encode(map: Map<String, Int>): String =
        map.entries.sortedBy { it.key }.joinToString(";") { "${it.key}=${it.value}" }

    fun decode(text: String): Map<String, Int> =
        text.split(';').mapNotNull { part ->
            val i = part.lastIndexOf('=')
            if (i <= 0) null
            else part.substring(i + 1).toIntOrNull()?.let { part.substring(0, i) to it.coerceIn(0, MAX_EARLIER) }
        }.toMap()

    /** Wirksame Einteilung: Lauf-Festlegung vor der Festlegung der Meldung. */
    fun effective(defaults: Map<String, Int>, overrides: Map<String, Int>): Map<String, Int> =
        defaults.mapValues { (id, e) -> (overrides[id] ?: e).coerceIn(0, MAX_EARLIER) }

    /** Anzahl der Starts. Leere Gruppen dazwischen zählen mit (fester 5-Minuten-Takt). */
    fun startCount(plan: Map<String, Int>): Int = (plan.values.maxOrNull() ?: 0) + 1

    /** Startindex (0 = erster Start). Meldungen außerhalb des Plans rutschen in den frühesten Start. */
    fun startIndex(earlier: Int, count: Int): Int = (count - 1) - earlier.coerceIn(0, count - 1)

    fun offsetMs(earlier: Int, count: Int, demo: Boolean): Long =
        startIndex(earlier, count) * intervalMs(demo)

    /** Einteilung eines Laufs: Anzahl Starts und "earlier" je Meldung. */
    data class Plan(val count: Int, val earlier: Map<String, Int>) {
        fun earlierOf(boatId: String): Int = (earlier[boatId] ?: 0).coerceIn(0, count - 1)
        fun indexOf(boatId: String): Int = startIndex(earlierOf(boatId), count)
        fun offsetMs(boatId: String, demo: Boolean): Long = indexOf(boatId) * intervalMs(demo)
        val staggered: Boolean get() = count > 1
    }

    /**
     * Plan eines Laufs. Vor dem Start: nur bei eingeschaltetem versetztem Start, Festlegung der
     * Meldung, vom Lauf überschrieben. Ab dem Start: der beim Start gespeicherte Plan
     * (raceCount, raceGroups); spätere Meldungen bekommen ihre Festlegung, höchstens den frühesten Start.
     */
    fun plan(
        regattaStaggered: Boolean,
        started: Boolean,
        boatDefaults: Map<String, Int>,
        raceGroups: String,
        raceCount: Int
    ): Plan {
        if (started) {
            val n = raceCount.coerceAtLeast(1)
            val frozen = decode(raceGroups)
            return Plan(n, boatDefaults.mapValues { (id, e) -> (frozen[id] ?: e).coerceIn(0, n - 1) })
        }
        if (!regattaStaggered) return Plan(1, boatDefaults.mapValues { 0 })
        val eff = effective(boatDefaults, decode(raceGroups))
        return Plan(startCount(eff), eff)
    }

    fun earlierLabel(earlier: Int): String =
        if (earlier <= 0) "Hauptstart" else "${earlier * 5} min früher"

    fun startName(index: Int): String = "${index + 1}. Start"

    /** Gesegelte Zeit aus einer Zeitmarke (ab erstem Start); null, wenn die Gruppe da noch nicht gestartet war. */
    fun sailedMillis(stampMillis: Long, offsetMs: Long): Long? =
        (stampMillis - offsetMs).takeIf { it >= 0 }

    /**
     * Neue gesegelte Zeit, wenn eine Meldung nachträglich in eine andere Gruppe kommt.
     * null = nicht möglich (die Zeit läge vor dem neuen Start).
     */
    fun moveSailed(sailed: Long, oldOffsetMs: Long, newOffsetMs: Long): Long? =
        (sailed + oldOffsetMs - newOffsetMs).takeIf { it >= 0 }

    // ---------- Uhr nach dem ersten Start ----------

    data class FollowUp(val index: Int, val remainingMs: Long, val phase: Phase) {
        val text: String get() = StartSequence.formatClock((remainingMs + 999) / 1000)
    }

    /**
     * Nächste Gruppe, die noch starten muss. sinceStartMs = Zeit seit dem ersten Start
     * (negativ = davor). null, wenn alle gestartet sind.
     */
    fun followUp(sinceStartMs: Long, count: Int, demo: Boolean): FollowUp? {
        if (sinceStartMs < 0 || count <= 1) return null
        val iv = intervalMs(demo)
        val k = (1 until count).firstOrNull { sinceStartMs < it * iv } ?: return null
        val rem = k * iv - sinceStartMs
        val div = if (demo) StartSequence.DEMO_DIVISOR else 1
        val phase = when {
            rem > 240_000L / div -> Phase.CLASS_FLAG_UP
            rem > 60_000L / div -> Phase.P_FLAG_UP
            else -> Phase.ONE_MINUTE
        }
        return FollowUp(k, rem, phase)
    }

    // ---------- Großer Hinweis bei jedem Signal ----------

    data class CueLine(val group: String?, val flag: String, val move: String) {
        val action: String get() = "$flag $move"
    }

    /** key ist je Signal eindeutig (zum Ausblenden durch Antippen). */
    data class Cue(val key: String, val big: String, val unit: String, val lines: List<CueLine>, val horn: String)

    /**
     * Hinweis zum Zeitpunkt sinceMillis (ab Druck auf START). Bei einem Start ohne Versatz
     * genau die bisherigen vier Signale. Bei mehreren Starts kommen nach dem ersten Start
     * je Gruppe 4 min, 1 min und Start dazu; ein Start nennt auch das 5-Minuten-Signal der nächsten Gruppe.
     */
    fun cue(sinceMillis: Long, prepMs: Long, demo: Boolean, count: Int): Cue? {
        val n = count.coerceAtLeast(1)
        val name: (Int) -> String? = { if (n > 1) startName(it) else null }
        val first = StartSequence.state(sinceMillis, prepMs, demo).signal
        if (first != null) {
            if (first == Signal.START && n > 1) return startCue(0, n)
            return Cue("0-${first.name}", first.big, first.unit, listOf(CueLine(name(0), first.flag, first.move)), first.horn)
        }
        val t = sinceMillis - prepMs
        if (n <= 1 || t < 0) return null
        val iv = intervalMs(demo)
        val div = if (demo) StartSequence.DEMO_DIVISOR else 1
        for (k in 1 until n) {
            val s = k * iv
            if (inWindow(t, s - 240_000L / div)) {
                return Cue("$k-FOUR", "4", "MINUTEN", listOf(CueLine(name(k), "P-Flagge", "HOCH")), "1x hupen")
            }
            if (inWindow(t, s - 60_000L / div)) {
                return Cue("$k-ONE", "1", "MINUTE", listOf(CueLine(name(k), "P-Flagge", "RUNTER")), "1x hupen")
            }
            if (inWindow(t, s)) return startCue(k, n)
        }
        return null
    }

    private fun startCue(k: Int, n: Int): Cue {
        val lines = mutableListOf(CueLine(startName(k), "Klassenflagge", "RUNTER"))
        if (k + 1 < n) lines += CueLine("${startName(k + 1)} (5 Minuten)", "Klassenflagge", "HOCH")
        return Cue("$k-START", "START", startName(k), lines, "1x hupen")
    }

    private fun inWindow(t: Long, at: Long) = t >= at && t < at + StartSequence.SIGNAL_VISIBLE_MS

    /** Ablauf als Text für den Bildschirm vor dem Start, z. B. "5:00 nach dem 1. Start: 2. Start". */
    fun scheduleLines(count: Int, demo: Boolean): List<String> {
        if (count <= 1) return emptyList()
        val iv = intervalMs(demo)
        val div = if (demo) StartSequence.DEMO_DIVISOR else 1
        return (1 until count).flatMap { k ->
            val s = k * iv
            listOf(
                "+${StartSequence.formatClock((s - 240_000L / div) / 1000)}  ${startName(k)}: P-Flagge hoch",
                "+${StartSequence.formatClock((s - 60_000L / div) / 1000)}  ${startName(k)}: P-Flagge runter",
                "+${StartSequence.formatClock(s / 1000)}  ${startName(k)}: Klassenflagge runter, Start" +
                    if (k + 1 < count) " (= 5 min für ${startName(k + 1)})" else ""
            )
        }
    }
}
