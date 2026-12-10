package de.regatta.backup

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import de.regatta.APP_VERSION
import de.regatta.data.AppDb
import de.regatta.export.LogoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Sicherungsdatei auf dem Gerät: erstellen (teilen oder speichern), einlesen (ersetzt alles),
 * und vor jedem Einlesen automatisch den bisherigen Stand aufheben (zum Rückgängigmachen).
 */
object BackupStore {
    private const val PREFS = "backup"
    private const val KEY_LAST = "lastBackupAt"
    private const val MAX_BYTES = 50L * 1024 * 1024

    private fun undoFile(ctx: Context) = File(File(ctx.filesDir, "backups"), "vor_dem_Einlesen.json")

    /** Wann zuletzt eine Sicherung erstellt wurde (teilen oder speichern), null = noch nie. */
    fun lastBackupAt(ctx: Context): Long? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST, 0L).takeIf { it > 0L }

    internal fun markBackup(ctx: Context, at: Long) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_LAST, at).apply()
    }

    /** Kompletter aktueller Stand: alle Tabellen inkl. gelöschter Einträge und Logo. */
    suspend fun snapshot(ctx: Context): BackupData = withContext(Dispatchers.IO) {
        val dao = AppDb.get(ctx).dao()
        BackupData(
            dbVersion = DB_VERSION,
            appVersion = APP_VERSION,
            createdAt = System.currentTimeMillis(),
            regattas = dao.dumpRegattas(),
            boats = dao.dumpBoats(),
            races = dao.dumpRaces(),
            results = dao.dumpResults(),
            stamps = dao.dumpStamps(),
            championshipSettings = dao.dumpChampionshipSettings(),
            boatClasses = dao.dumpBoatClasses(),
            logoPng = LogoStore.bytes(ctx),
            members = dao.dumpMembers(),
            briefingTemplate = dao.dumpBriefingTemplate(),
            briefingItems = dao.dumpBriefingItems()
        )
    }

    /** Sicherung erstellen und das Teilen-Menü öffnen (Drive, Mail, Messenger ...). Fehlertext oder null. */
    suspend fun share(ctx: Context): String? {
        val file = runCatching {
            val data = snapshot(ctx)
            withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "export").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                File(dir, backupFileName(data.createdAt)).also { it.writeText(encodeBackup(data)) }
            }.also { markBackup(ctx, data.createdAt) }
        }.getOrElse { return "Sicherung fehlgeschlagen: ${it.message}" }

        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension.replace('_', ' '))
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Sicherung teilen").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return null
    }

    /** Vorschlag für den Dateinamen beim Speichern. */
    fun suggestedName(): String = backupFileName(System.currentTimeMillis())

    /** Sicherung in eine vom Benutzer gewählte Datei schreiben. Fehlertext oder null. */
    suspend fun saveTo(ctx: Context, uri: Uri): String? = runCatching {
        val data = snapshot(ctx)
        withContext(Dispatchers.IO) {
            val out = ctx.contentResolver.openOutputStream(uri, "w") ?: error("Datei kann nicht geschrieben werden")
            out.use { it.write(encodeBackup(data).toByteArray(Charsets.UTF_8)) }
        }
        markBackup(ctx, data.createdAt)
        null
    }.getOrElse { "Speichern fehlgeschlagen: ${it.message}" }

    /** Sicherungsdatei lesen und prüfen. Wirft BackupException mit verständlicher Meldung. */
    suspend fun read(ctx: Context, uri: Uri): BackupData = withContext(Dispatchers.IO) {
        val bytes = try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > MAX_BYTES) throw BackupException("Die Datei ist zu groß für eine Sicherungsdatei.")
                }
                buf.toByteArray()
            } ?: throw BackupException("Die Datei konnte nicht geöffnet werden.")
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException("Die Datei konnte nicht gelesen werden (${e.message}).")
        }
        decodeBackup(String(bytes, Charsets.UTF_8))
    }

    /**
     * Ersetzt alle Daten durch die Sicherung (in einer Transaktion: ganz oder gar nicht).
     * Vorher wird der bisherige Stand als "vor dem Einlesen" aufgehoben.
     */
    suspend fun restore(ctx: Context, data: BackupData) = withContext(Dispatchers.IO) {
        saveUndo(ctx)

        val db = AppDb.get(ctx)
        val dao = db.dao()
        db.withTransaction {
            dao.clearResults(); dao.clearStamps(); dao.clearRaces(); dao.clearBoats()
            dao.clearRegattas(); dao.clearChampionshipSettings(); dao.clearBoatClasses()
            dao.clearMembers(); dao.clearBriefingTemplate(); dao.clearBriefingItems()
            dao.insertRegattas(data.regattas)
            dao.insertBoats(data.boats)
            dao.insertRaces(data.races)
            dao.insertResults(data.results)
            dao.insertStamps(data.stamps)
            dao.insertChampionshipSettings(data.championshipSettings)
            dao.upsertBoatClasses(data.boatClasses)
            dao.insertMembers(data.members)
            dao.upsertBriefingTemplateItems(data.briefingTemplate)
            dao.upsertBriefingItems(data.briefingItems)
        }
        LogoStore.writeBytes(ctx, data.logoPng)
    }

    /** Hebt den jetzigen Stand auf (Rückgängig nach Einlesen oder Übernehmen einer Weitergabe). */
    internal suspend fun saveUndo(ctx: Context) = withContext(Dispatchers.IO) {
        undoFile(ctx).apply { parentFile?.mkdirs() }.writeText(encodeBackup(snapshot(ctx)))
    }

    /** Zeitpunkt des Stands vor dem letzten Einlesen, null = nichts zum Rückgängigmachen. */
    fun undoAvailableSince(ctx: Context): Long? = undoFile(ctx).takeIf { it.exists() }?.lastModified()

    /** Stand vor dem letzten Einlesen lesen (zum Wiederherstellen). */
    suspend fun readUndo(ctx: Context): BackupData = withContext(Dispatchers.IO) {
        decodeBackup(undoFile(ctx).readText())
    }
}
