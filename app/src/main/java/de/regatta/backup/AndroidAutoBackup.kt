package de.regatta.backup

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import de.regatta.MainActivity
import de.regatta.data.AppDb
import de.regatta.export.writePdf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Automatische Sicherung in einen gewählten Ordner (bei Änderungen, beim Verlassen der App und
 * nach jedem abgeschlossenen Lauf) und Erinnerung, am Regattatag um 20 Uhr eine Sicherung per
 * E-Mail zu schicken (Benachrichtigung + Rückfrage in der App).
 */
object AutoBackupStore {
    private const val PREFS = "autobackup"
    private const val K_FOLDER = "folderUri"
    private const val K_AUTO_AT = "lastAutoAt"
    private const val K_AUTO_HASH = "lastAutoHash"
    private const val K_AUTO_ERROR = "lastAutoError"
    private const val K_MAIL_TO = "mailTo"
    private const val K_REMINDER = "reminderOn"
    private const val K_MAIL_AT = "lastMailAt"
    private const val K_MAIL_HASH = "lastMailHash"
    private const val CHANNEL = "backup"
    private const val NOTIFY_ID = 1

    /** Läuft unabhängig vom Bildschirm weiter (Sicherung beim Verlassen der App). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    /** "Später" gedrückt: bis zum nächsten Start der App nicht mehr fragen. */
    @Volatile var snoozedUntilRestart = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------- Ordner ----------

    fun folder(ctx: Context): Uri? = prefs(ctx).getString(K_FOLDER, null)?.let { Uri.parse(it) }

    /** Lesbarer Ordnername, z. B. "Documents/Vereinsregatta". */
    fun folderName(ctx: Context): String? = folder(ctx)?.let { uri ->
        runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfter(':') }.getOrNull()
            ?.ifEmpty { "Hauptspeicher" } ?: uri.lastPathSegment
    }

    /** Ordner übernehmen (dauerhafte Schreibrechte) oder mit null die automatische Sicherung ausschalten. */
    fun setFolder(ctx: Context, uri: Uri?) {
        val cr = ctx.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        folder(ctx)?.let { old -> if (old != uri) runCatching { cr.releasePersistableUriPermission(old, flags) } }
        if (uri != null) cr.takePersistableUriPermission(uri, flags)
        prefs(ctx).edit()
            .putString(K_FOLDER, uri?.toString())
            .remove(K_AUTO_HASH)          // im neuen Ordner gleich beim nächsten Mal sichern
            .remove(K_AUTO_ERROR)
            .apply()
    }

    fun lastAutoAt(ctx: Context): Long? = prefs(ctx).getLong(K_AUTO_AT, 0L).takeIf { it > 0L }
    fun lastAutoError(ctx: Context): String? = prefs(ctx).getString(K_AUTO_ERROR, null)

    /** Im Hintergrund sichern (wenn sich etwas geändert hat) und die Erinnerung neu planen. */
    fun trigger(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            runCatching { runAuto(app, force = false) }
            runCatching { scheduleReminder(app) }
        }
    }

    /**
     * Sichert in den Ordner. Ohne force nur, wenn sich seit der letzten automatischen Sicherung
     * etwas geändert hat. Gibt eine Meldung zurück (für "Jetzt sichern").
     */
    suspend fun runAuto(ctx: Context, force: Boolean): String = lock.withLock {
        val tree = folder(ctx) ?: return "Kein Ordner gewählt."
        val data = BackupStore.snapshot(ctx)
        val hash = backupFingerprint(data)
        if (!force && hash == prefs(ctx).getString(K_AUTO_HASH, null)) return "Keine Änderungen seit der letzten Sicherung."
        try {
            withContext(Dispatchers.IO) {
                val cr = ctx.contentResolver
                val treeId = DocumentsContract.getTreeDocumentId(tree)
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
                val doc = DocumentsContract.createDocument(cr, parent, "application/json", backupFileName(data.createdAt))
                    ?: error("Datei kann nicht angelegt werden")
                (cr.openOutputStream(doc, "w") ?: error("Datei kann nicht geschrieben werden"))
                    .use { it.write(encodeBackup(data).toByteArray(Charsets.UTF_8)) }
                cleanup(ctx, tree, treeId)
            }
            prefs(ctx).edit()
                .putLong(K_AUTO_AT, data.createdAt)
                .putString(K_AUTO_HASH, hash)
                .remove(K_AUTO_ERROR)
                .apply()
            "Gesichert: ${backupFileName(data.createdAt)}"
        } catch (e: Exception) {
            val msg = "Automatische Sicherung fehlgeschlagen (${e.message ?: e.javaClass.simpleName}). " +
                "Bitte den Ordner neu wählen."
            prefs(ctx).edit().putString(K_AUTO_ERROR, msg).apply()
            msg
        }
    }

    /** Ältere Sicherungsdateien löschen, die neuesten [AUTO_BACKUP_KEEP] bleiben. */
    private fun cleanup(ctx: Context, tree: Uri, treeId: String) {
        val cr = ctx.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val files = mutableListOf<Pair<String, String>>()   // (Name, Dokument-ID)
        cr.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) files += (c.getString(1) ?: "") to (c.getString(0) ?: continue)
        }
        val ids = files.toMap()
        backupsToDelete(files.map { it.first }).forEach { name ->
            ids[name]?.let { id -> runCatching { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, id)) } }
        }
    }

    // ---------- E-Mail ----------

    fun mailTo(ctx: Context): String = prefs(ctx).getString(K_MAIL_TO, "") ?: ""
    fun setMailTo(ctx: Context, address: String) { prefs(ctx).edit().putString(K_MAIL_TO, address.trim()).apply() }

    fun reminderOn(ctx: Context): Boolean = prefs(ctx).getBoolean(K_REMINDER, true)
    fun setReminderOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(K_REMINDER, on).apply()
        trigger(ctx)
    }

    fun lastMailAt(ctx: Context): Long? = prefs(ctx).getLong(K_MAIL_AT, 0L).takeIf { it > 0L }

    private fun toLocal(millis: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())

    private suspend fun regattaDates(ctx: Context): List<String> = withContext(Dispatchers.IO) {
        AppDb.get(ctx).dao().dumpRegattas().filter { !it.deleted }.map { it.date }
    }

    /** Ist eine Mail-Erinnerung fällig (Regattatag ab 20 Uhr vorbei, seitdem keine Mail, Daten geändert)? */
    suspend fun reminderDue(ctx: Context): Boolean = pendingReminderDay(ctx) != null

    /** Der Regattatag, an den erinnert werden soll, oder null (nichts fällig). */
    suspend fun pendingReminderDay(ctx: Context): LocalDate? {
        if (!reminderOn(ctx)) return null
        val pending = pendingReminder(regattaDates(ctx), LocalDateTime.now(), lastMailAt(ctx)?.let { toLocal(it) })
            ?: return null
        val hash = backupFingerprint(BackupStore.snapshot(ctx))
        // Nichts geändert seit der letzten Mail: als erledigt merken, nicht fragen
        if (hash == prefs(ctx).getString(K_MAIL_HASH, null)) {
            prefs(ctx).edit().putLong(K_MAIL_AT, System.currentTimeMillis()).apply()
            return null
        }
        return pending.toLocalDate()
    }

    /** "Nicht nötig": bis zum nächsten Regattatag nicht mehr erinnern. */
    fun dismissReminder(ctx: Context) {
        prefs(ctx).edit().putLong(K_MAIL_AT, System.currentTimeMillis()).apply()
        NotificationManagerCompat.from(ctx).cancel(NOTIFY_ID)
    }

    /**
     * Öffnet das Mailprogramm mit Empfänger (falls hinterlegt), Betreff, Text und Anhängen:
     * immer die Sicherung, dazu das Ergebnis-PDF jeder Regatta von [day] mit abgeschlossenem Lauf.
     * Ob die Mail dann wirklich gesendet wird, entscheidet der Benutzer im Mailprogramm.
     * Gibt eine Fehlermeldung zurück oder null.
     */
    suspend fun sendMail(activity: Context, day: LocalDate = LocalDate.now()): String? {
        val ctx = activity.applicationContext
        val data = BackupStore.snapshot(ctx)
        val regs = mailRegattas(data, day, de.regatta.AppPrefs.briefingInPdf(ctx))
        val files = runCatching {
            withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "export").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val list = mutableListOf(File(dir, backupFileName(data.createdAt)).also { it.writeText(encodeBackup(data)) })
                regs.forEach { r ->
                    val pdf = File(dir, "${r.report.fileBase}.pdf")
                    writePdf(ctx, r.report, pdf)
                    list += pdf
                }
                list
            }
        }.getOrElse { return "Sicherung fehlgeschlagen: ${it.message}" }

        val uris = files.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", it) }
        val to = mailTo(ctx)
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = if (uris.size == 1) "application/json" else "*/*"
            if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, mailSubject(day, regs, data.createdAt))
            putExtra(Intent.EXTRA_TEXT, mailText(data, regs))
            if (uris.size == 1) {
                putExtra(Intent.EXTRA_STREAM, uris[0])
            } else {
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            val clip = ClipData.newRawUri(files[0].name, uris[0])
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val ok = withContext(Dispatchers.Main) {
            // Nur Mail-Apps anbieten; falls das ein Gerät nicht kann, das normale Teilen-Menü
            val mailOnly = Intent(send).apply { selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")) }
            try {
                activity.startActivity(mailOnly)
                true
            } catch (e: ActivityNotFoundException) {
                runCatching {
                    activity.startActivity(Intent.createChooser(send, "Sicherung senden").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }.isSuccess
            }
        }
        if (!ok) return "Kein Mailprogramm gefunden."
        prefs(ctx).edit()
            .putLong(K_MAIL_AT, data.createdAt)
            .putString(K_MAIL_HASH, backupFingerprint(data))
            .apply()
        BackupStore.markBackup(ctx, data.createdAt)
        NotificationManagerCompat.from(ctx).cancel(NOTIFY_ID)
        return null
    }

    // ---------- Benachrichtigung um 20 Uhr ----------

    fun notificationsAllowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun alarmIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 0, Intent(ctx, ReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Weckt die App am nächsten Regattatag um 20 Uhr (ungefähr, Android darf etwas verschieben). */
    suspend fun scheduleReminder(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val next = if (reminderOn(ctx)) nextReminder(regattaDates(ctx), LocalDateTime.now()) else null
        if (next == null) {
            am.cancel(alarmIntent(ctx))
            return
        }
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.set(AlarmManager.RTC_WAKEUP, at, alarmIntent(ctx))
    }

    internal suspend fun onAlarm(ctx: Context) {
        if (reminderDue(ctx)) notifyReminder(ctx)
        scheduleReminder(ctx)
    }

    @SuppressLint("MissingPermission")   // wird in notificationsAllowed() geprüft
    private fun notifyReminder(ctx: Context) {
        if (!notificationsAllowed(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Datensicherung", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Erinnerung, nach einem Regattatag eine Sicherung per E-Mail zu schicken"
            }
        )
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Regattatag vorbei")
            .setContentText("Jetzt die Sicherung per E-Mail schicken? Antippen öffnet die App.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFY_ID, n) }
    }
}

/** Wird vom Wecker (AlarmManager) um 20 Uhr am Regattatag aufgerufen. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AutoBackupStore.onAlarm(app)
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
