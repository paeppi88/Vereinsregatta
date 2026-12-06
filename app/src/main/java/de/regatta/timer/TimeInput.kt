package de.regatta.timer

/**
 * Eingabe einer gesegelten Zeit von Hand (Nachtragen). Ergebnis in Millisekunden,
 * null bei ungültiger Eingabe.
 *
 * Erlaubt sind:
 * - mit Trennzeichen (":", ".", ",", Leerzeichen):  "43:12" = 43 min 12 s,
 *   "1:05:30" = 1 h 5 min 30 s, "75:20" = 75 min 20 s
 * - nur Ziffern (praktisch auf der Zahlentastatur): die letzten zwei Ziffern sind
 *   Sekunden, davor Minuten, bei 5-6 Ziffern davor Stunden: "4312" = 43:12, "10530" = 1:05:30
 * Sekunden (und Minuten bei Stundenangabe) müssen unter 60 liegen, die Zeit über 0.
 */
object TimeInput {

    fun parse(text: String): Long? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val parts: List<String> = if (t.all { it.isDigit() }) {
            when (t.length) {
                3, 4 -> listOf(t.dropLast(2), t.takeLast(2))
                5, 6 -> listOf(t.dropLast(4), t.dropLast(2).takeLast(2), t.takeLast(2))
                else -> return null
            }
        } else {
            t.split(':', '.', ',', ' ').filter { it.isNotEmpty() }
        }
        if (parts.size !in 2..3 || parts.any { p -> p.isEmpty() || !p.all { it.isDigit() } || p.length > 4 }) {
            return null
        }
        val n = parts.map { it.toLong() }
        val total = if (n.size == 2) {
            if (n[1] >= 60) return null
            n[0] * 60 + n[1]
        } else {
            if (n[1] >= 60 || n[2] >= 60) return null
            n[0] * 3600 + n[1] * 60 + n[2]
        }
        if (total <= 0L) return null
        return total * 1000L
    }

    /** Zeit für das Eingabefeld, z. B. "43:12" (ganze Sekunden). */
    fun format(millis: Long): String = StartSequence.formatClock(millis / 1000)
}
