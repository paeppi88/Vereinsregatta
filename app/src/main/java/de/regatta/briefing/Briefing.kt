package de.regatta.briefing

import de.regatta.data.BriefingItem
import de.regatta.data.BriefingTemplateItem
import de.regatta.data.Race
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * Steuerleutebesprechung: Vereinsvorlage (☰ > Besprechung) und je Regatta eine Kopie zum Abhaken.
 * Reine Logik, ohne Android, getestet.
 */

/** Ein Punkt der Startvorlage: Titel, Hinweis für Anfänger, Wert eintragen (z. B. Rundenzahl). */
data class DefaultBriefingPoint(val title: String, val hint: String, val withValue: Boolean = false)

/** Startvorlage beim ersten Öffnen; danach pflegt der Verein seine Vorlage selbst. */
val DEFAULT_BRIEFING: List<DefaultBriefingPoint> = listOf(
    DefaultBriefingPoint("Kurs / Bahn", "Welche Bahnmarken in welcher Reihenfolge? Am besten an einer Skizze zeigen.", true),
    DefaultBriefingPoint("Bahnmarken an Backbord oder Steuerbord", "Backbord = die Boje bleibt links vom Boot, Steuerbord = rechts.", true),
    DefaultBriefingPoint("Anzahl der Runden", "Wie oft wird die Bahn gesegelt, bevor es ins Ziel geht?", true),
    DefaultBriefingPoint("Start- und Ziellinie", "Zwischen welchen Punkten liegen die Linien, z. B. Startschiff und Boje?"),
    DefaultBriefingPoint("Startverfahren", "Signale bei 5, 4 und 1 Minute vor dem Start und beim Start. Wer beim Startsignal über der Linie ist, muss zurück."),
    DefaultBriefingPoint("Schwimmwestenpflicht", "Gilt sie für alle, ab einer Windstärke oder gar nicht?"),
    DefaultBriefingPoint("Abmelden beim Aufgeben", "Wer aufgibt, meldet sich bei der Regattaleitung ab, damit niemand gesucht wird."),
    DefaultBriefingPoint("Gewitter und Abbruch", "Welches Signal gilt für einen Abbruch, und wohin fährt man dann?"),
    DefaultBriefingPoint("Strafen und Proteste", "Bei einem Regelverstoß den Strafkringel segeln. Proteste nach dem Zieleinlauf bei der Regattaleitung anmelden."),
    DefaultBriefingPoint("Wertung", "Yardstick, Anzahl der geplanten Läufe, ab wann ein Lauf gestrichen wird."),
    DefaultBriefingPoint("Kontakt Regattaleitung", "Telefonnummer und Kanal für Notfälle.")
)

fun defaultTemplate(now: Long, newId: () -> String): List<BriefingTemplateItem> =
    DEFAULT_BRIEFING.mapIndexed { i, p ->
        BriefingTemplateItem(newId(), i, p.title, p.hint, p.withValue, updatedAt = now)
    }

/** Kopie der Vorlage für eine Regatta (Reihenfolge wie in der Vorlage, nichts abgehakt). */
fun briefingFromTemplate(
    template: List<BriefingTemplateItem>, regattaId: String, now: Long, newId: () -> String
): List<BriefingItem> =
    template.filter { !it.deleted }.sortedBy { it.position }.mapIndexed { i, t ->
        BriefingItem(newId(), regattaId, i, t.title, t.hint, t.withValue, updatedAt = now)
    }

/** Position für einen neuen Punkt: hinter dem letzten. */
fun nextPosition(positions: List<Int>): Int = (positions.maxOrNull() ?: -1) + 1

/**
 * Punkt in der Liste um eine Stelle verschieben (delta -1 = nach oben, +1 = nach unten).
 * Gibt die neu nummerierten Punkte zurück, deren Position sich geändert hat.
 */
fun moveTemplateItem(items: List<BriefingTemplateItem>, id: String, delta: Int, now: Long): List<BriefingTemplateItem> {
    val list = items.filter { !it.deleted }.sortedBy { it.position }.toMutableList()
    val i = list.indexOfFirst { it.id == id }
    val j = i + delta
    if (i < 0 || j < 0 || j >= list.size) return emptyList()
    list.add(j, list.removeAt(i))
    return list.mapIndexedNotNull { pos, t -> if (t.position != pos) t.copy(position = pos, updatedAt = now) else null }
}

fun openCount(items: List<BriefingItem>): Int = items.count { !it.deleted && !it.checked }

/** Zeitpunkt, zu dem der letzte Punkt abgehakt wurde; null = noch nicht alles abgehakt. */
fun briefingDoneAt(items: List<BriefingItem>): Long? {
    val live = items.filter { !it.deleted }
    if (live.isEmpty() || live.any { !it.checked }) return null
    return live.mapNotNull { it.checkedAt }.maxOrNull()
}

/** Abhaken oder Haken entfernen; beim Abhaken wird die Uhrzeit gemerkt. */
fun toggleChecked(item: BriefingItem, now: Long): BriefingItem =
    if (item.checked) item.copy(checked = false, checkedAt = null, updatedAt = now)
    else item.copy(checked = true, checkedAt = now, updatedAt = now)

/** Was der Hinweis vor dem ersten Start der Regatta sagen soll; null = kein Hinweis. */
sealed interface StartReminder {
    /** Besprechung wurde für diese Regatta noch nie geöffnet. */
    data object NotOpened : StartReminder
    data class Open(val count: Int) : StartReminder
}

/**
 * Erinnerung nur vor dem ERSTEN Start der Regatta (kein Lauf gestartet oder abgeschlossen),
 * nur wenn eingeschaltet. opened = für die Regatta gibt es schon Punkte (auch gelöschte).
 */
fun startReminder(
    enabled: Boolean, races: List<Race>, items: List<BriefingItem>, opened: Boolean
): StartReminder? {
    if (!enabled) return null
    val anyStarted = races.any { !it.deleted && (it.pressedAtWall != null || it.closedAt != null) }
    if (anyStarted) return null
    if (!opened) return StartReminder.NotOpened
    val open = openCount(items)
    return if (open > 0) StartReminder.Open(open) else null
}

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun formatTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(millis).atZone(zone).format(TIME)
