package de.regatta.backup

import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** So viele automatische Sicherungen bleiben im Ordner, ältere werden gelöscht. */
const val AUTO_BACKUP_KEEP = 10

/** Uhrzeit der Mail-Erinnerung am Regattatag. */
val REMINDER_TIME: LocalTime = LocalTime.of(20, 0)

/**
 * Fingerabdruck des Datenstands (ohne Erstellungszeit): gleich = seit der letzten Sicherung
 * nichts geändert, dann wird nicht erneut gesichert bzw. nicht erinnert.
 */
fun backupFingerprint(d: BackupData): String {
    val neutral = BackupData(
        d.dbVersion, "", 0L, d.regattas, d.boats, d.races, d.results, d.stamps,
        d.championshipSettings, d.boatClasses, d.logoPng, d.members,
        d.briefingTemplate, d.briefingItems
    )
    val bytes = MessageDigest.getInstance("SHA-256").digest(encodeBackup(neutral).toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}

/** Ist das eine von der App erstellte Sicherungsdatei? */
fun isBackupFileName(name: String): Boolean =
    name.startsWith("Vereinsregatta_Sicherung_") && name.endsWith(".json")

/**
 * Welche Dateien im Ordner gelöscht werden dürfen: nur Sicherungsdateien der App, die neuesten
 * [keep] bleiben (der Name enthält Datum und Uhrzeit, sortiert also zeitlich). Andere Dateien
 * im Ordner werden nie angefasst.
 */
fun backupsToDelete(names: List<String>, keep: Int = AUTO_BACKUP_KEEP): List<String> =
    names.filter { isBackupFileName(it) }.sortedDescending().drop(keep)

/** Zeitpunkt der Erinnerung für einen Regattatag ("2026-06-14" -> 14.06.2026 20:00), null = kein Datum. */
fun reminderTimeFor(date: String): LocalDateTime? =
    runCatching { LocalDate.parse(date.trim()).atTime(REMINDER_TIME) }.getOrNull()

/**
 * Fällige Erinnerung: der späteste Regattatag, dessen 20-Uhr-Zeitpunkt schon vorbei ist und
 * nach dem noch keine Mail-Sicherung verschickt wurde. Am Regattatag ab 20 Uhr, sonst beim
 * nächsten Öffnen (z. B. am Folgetag). null = nichts fällig.
 * (Ob sich seit der letzten Mail überhaupt etwas geändert hat, prüft der Aufrufer.)
 */
fun pendingReminder(regattaDates: List<String>, now: LocalDateTime, lastMailAt: LocalDateTime?): LocalDateTime? =
    regattaDates.mapNotNull { reminderTimeFor(it) }
        .filter { !it.isAfter(now) }
        .maxOrNull()
        ?.takeIf { lastMailAt == null || lastMailAt.isBefore(it) }

/** Nächster Erinnerungszeitpunkt in der Zukunft (für die Benachrichtigung), null = keiner. */
fun nextReminder(regattaDates: List<String>, now: LocalDateTime): LocalDateTime? =
    regattaDates.mapNotNull { reminderTimeFor(it) }
        .filter { it.isAfter(now) }
        .minOrNull()

/** Einfache Prüfung der Empfängeradresse (leer ist erlaubt = keine feste Adresse). */
fun isValidMailAddress(s: String): Boolean {
    val t = s.trim()
    if (t.isEmpty()) return true
    return Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(t)
}
