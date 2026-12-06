package de.regatta.backup

import de.regatta.data.Regatta
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoBackupTest {

    private fun data(regattas: List<Regatta>, createdAt: Long = 1L, app: String = "0.15") = BackupData(
        DB_VERSION, app, createdAt, regattas, emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), emptyList(), null
    )

    @Test
    fun fingerprintIgnoresTimeButSeesChanges() {
        val a = data(listOf(Regatta("r1", "Pokal", "2026-06-14", updatedAt = 1L)), createdAt = 100L)
        val sameLater = data(listOf(Regatta("r1", "Pokal", "2026-06-14", updatedAt = 1L)), createdAt = 999L, app = "0.16")
        val changed = data(listOf(Regatta("r1", "Pokal 2", "2026-06-14", updatedAt = 1L)), createdAt = 100L)
        assertEquals(backupFingerprint(a), backupFingerprint(sameLater))
        assertTrue(backupFingerprint(a) != backupFingerprint(changed))
        assertEquals(64, backupFingerprint(a).length)
    }

    @Test
    fun keepsNewestTenAndNeverTouchesOtherFiles() {
        val backups = (1..12).map { "Vereinsregatta_Sicherung_2026-06-%02d_2000.json".format(it) }
        val names = backups.shuffled() + listOf("Urlaub.jpg", "Vereinsregatta_Sicherung_alt.txt", "meine.json")
        val del = backupsToDelete(names)
        assertEquals(listOf("Vereinsregatta_Sicherung_2026-06-02_2000.json", "Vereinsregatta_Sicherung_2026-06-01_2000.json"), del)
        assertTrue(backupsToDelete(backups.take(5)).isEmpty())
    }

    private fun t(s: String) = LocalDateTime.parse(s)

    @Test
    fun reminderOnRegattaDayAt20() {
        val dates = listOf("2026-06-14", "2026-05-10", "2026-09-20")
        // Sonntag 19:59: noch nichts fällig, nächste Erinnerung heute 20:00
        assertNull(pendingReminder(listOf("2026-06-14"), t("2026-06-14T19:59"), null))
        assertEquals(t("2026-06-14T20:00"), nextReminder(dates, t("2026-06-14T19:59")))
        // ab 20:00 fällig
        assertEquals(t("2026-06-14T20:00"), pendingReminder(dates, t("2026-06-14T20:00"), t("2026-05-10T21:00")))
        // App erst am Montag geöffnet: immer noch fällig
        assertEquals(t("2026-06-14T20:00"), pendingReminder(dates, t("2026-06-15T08:30"), t("2026-05-10T21:00")))
        // nach dem Senden erledigt
        assertNull(pendingReminder(dates, t("2026-06-15T08:30"), t("2026-06-14T20:05")))
        // nächste geplante Regatta
        assertEquals(t("2026-09-20T20:00"), nextReminder(dates, t("2026-06-14T20:00")))
    }

    @Test
    fun reminderForEarlierEnteredRegattaWhenNeverMailed() {
        // nachgetragene Saison: noch nie per Mail gesichert -> fällig
        assertEquals(t("2025-09-19T20:00"), pendingReminder(listOf("2025-06-01", "2025-09-19", "kaputt"), t("2026-11-28T23:00"), null))
        assertNull(pendingReminder(emptyList(), t("2026-11-28T23:00"), null))
        assertNull(nextReminder(listOf("2025-06-01"), t("2026-11-28T23:00")))
    }

    @Test
    fun mailAddressCheck() {
        assertTrue(isValidMailAddress(""))
        assertTrue(isValidMailAddress(" vorstand@segelclub-beispiel.de "))
        assertTrue(!isValidMailAddress("vorstand@"))
        assertTrue(!isValidMailAddress("vorstand segelclub.de"))
        assertTrue(!isValidMailAddress("a@b"))
    }
}
