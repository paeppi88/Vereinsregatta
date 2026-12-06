package de.regatta.timer

import java.util.Locale
import kotlin.math.abs

enum class Phase { PREPARATION, CLASS_FLAG_UP, P_FLAG_UP, ONE_MINUTE, RUNNING }

/** Die vier Signale, bei denen der große Hinweis erscheint. */
enum class Signal(
    val big: String,
    val unit: String,
    val flag: String,
    val move: String,
    val horn: String
) {
    FIVE("5", "MINUTEN", "Klassenflagge", "HOCH", "1x hupen"),
    FOUR("4", "MINUTEN", "P-Flagge", "HOCH", "1x hupen"),
    ONE("1", "MINUTE", "P-Flagge", "RUNTER", "1x hupen"),
    START("START", "", "Klassenflagge", "RUNTER", "1x hupen");

    val action: String get() = "$flag $move"
}

data class SequenceState(val phase: Phase, val seconds: Long, val signal: Signal?) {
    val text: String get() = StartSequence.formatClock(seconds)
}

/**
 * Startsequenz: Die Uhr startet bei 6:00. Alles wird aus dem Zeitpunkt des
 * Startknopfs berechnet (kein zählender Timer), daher ist es egal, ob das
 * Display zwischendurch gesperrt war oder die App kurz pausiert wurde.
 */
object StartSequence {
    /**
     * Standard: Uhr startet bei 6:00. Einstellbar von 5:00 (Start direkt mit dem 5-Minuten-Signal)
     * bis 15:00 in 10-Sekunden-Schritten.
     */
    const val PREP_MS = 6 * 60_000L
    const val DEFAULT_PREP_SECONDS = 360
    const val MIN_PREP_SECONDS = 300
    const val MAX_PREP_SECONDS = 900

    /** Vorlaufzeit ändern (z. B. +10 s oder -1 min), begrenzt auf den erlaubten Bereich. */
    fun adjustPrep(current: Int, deltaSeconds: Int): Int =
        (current + deltaSeconds).coerceIn(MIN_PREP_SECONDS, MAX_PREP_SECONDS)
    const val SIGNAL_VISIBLE_MS = 8_000L
    private const val MAX_CLOCK_DEVIATION_MS = 120_000L

    /**
     * Millisekunden seit Druck auf Start. Normalfall: elapsedRealtime (springt nicht
     * bei Uhrzeit-Änderungen). Nach einem Neustart des Handys ist elapsedRealtime
     * zurückgesetzt; dann (Abweichung zur Wanduhr > 2 min) gilt die Wanduhr.
     */
    fun sinceMillis(pressedElapsed: Long, pressedWall: Long, nowElapsed: Long, nowWall: Long): Long {
        val byElapsed = nowElapsed - pressedElapsed
        val byWall = nowWall - pressedWall
        return if (byElapsed >= 0 && abs(byElapsed - byWall) <= MAX_CLOCK_DEVIATION_MS) byElapsed else byWall
    }

    /** Demo-Modus: Die Vorlaufphase läuft 6x schneller (aus 5 Minuten werden 50 Sekunden). */
    const val DEMO_DIVISOR = 6

    fun prepMs(prepSeconds: Int, demo: Boolean): Long =
        if (demo) prepSeconds * 1000L / DEMO_DIVISOR else prepSeconds * 1000L

    /** Das Hochzählen nach dem Start läuft immer in normaler Geschwindigkeit. */
    fun state(sinceMillis: Long, prepMs: Long = PREP_MS, demo: Boolean = false): SequenceState {
        val k = if (demo) DEMO_DIVISOR else 1
        val five = 300_000L / k
        val four = 240_000L / k
        val one = 60_000L / k
        val since = sinceMillis.coerceAtLeast(0L)
        val remaining = prepMs - since
        val phase = when {
            remaining > five -> Phase.PREPARATION
            remaining > four -> Phase.CLASS_FLAG_UP
            remaining > one -> Phase.P_FLAG_UP
            remaining > 0L -> Phase.ONE_MINUTE
            else -> Phase.RUNNING
        }
        // Abwärts aufrunden (5:00 erscheint genau beim Signal), aufwärts abrunden.
        val seconds = if (remaining > 0) (remaining + 999) / 1000 else (-remaining) / 1000
        val signal = when {
            inWindow(since, prepMs - five) -> Signal.FIVE
            inWindow(since, prepMs - four) -> Signal.FOUR
            inWindow(since, prepMs - one) -> Signal.ONE
            inWindow(since, prepMs) -> Signal.START
            else -> null
        }
        return SequenceState(phase, seconds, signal)
    }

    private fun inWindow(since: Long, start: Long) = since >= start && since < start + SIGNAL_VISIBLE_MS

    fun formatClock(totalSeconds: Long): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    /** Wie formatClock, aber mit Zehntelsekunden, z. B. "45:12,3" (für Zeitmarken). */
    fun formatClockTenths(millis: Long): String {
        val m = millis.coerceAtLeast(0L)
        return formatClock(m / 1000) + "," + ((m % 1000) / 100)
    }
}
