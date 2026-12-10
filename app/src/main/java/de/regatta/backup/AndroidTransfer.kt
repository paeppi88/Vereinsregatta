package de.regatta.backup

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import de.regatta.APP_VERSION
import de.regatta.data.AppDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Was beim Übernehmen passieren würde (für die Rückfrage). */
sealed interface ImportPlan {
    val text: String
    /** Gibt es Abweichungen, die nur auf Wunsch übernommen werden (Mitglieder, Bootsliste)? */
    val optionalChanges: Int
    val nothingToDo: Boolean

    class RegattaPlan(val plan: RegattaImport) : ImportPlan {
        override val text get() = plan.summary()
        override val optionalChanges get() = 0
        override val nothingToDo get() = plan.nothingToDo
    }
    class MemberPlan(val plan: MemberImport) : ImportPlan {
        override val text get() = plan.summary()
        override val optionalChanges get() = plan.changed.size
        override val nothingToDo get() = plan.new.isEmpty() && plan.changed.isEmpty()
    }
    class ClassPlan(val plan: ClassImport) : ImportPlan {
        override val text get() = plan.summary()
        override val optionalChanges get() = plan.changed.size
        override val nothingToDo get() = plan.new.isEmpty() && plan.changed.isEmpty()
    }
}

/** Weitergabe auf dem Gerät: erstellen, als Datei teilen, lesen, übernehmen. */
object TransferStore {
    private const val MAX_BYTES = 20L * 1024 * 1024

    suspend fun regatta(ctx: Context, regattaId: String): Transfer =
        regattaTransfer(BackupStore.snapshot(ctx), regattaId, APP_VERSION, System.currentTimeMillis())

    suspend fun members(ctx: Context): Transfer = withContext(Dispatchers.IO) {
        membersTransfer(AppDb.get(ctx).dao().dumpMembers(), APP_VERSION, System.currentTimeMillis())
    }

    suspend fun classes(ctx: Context, year: Int): Transfer = withContext(Dispatchers.IO) {
        classesTransfer(AppDb.get(ctx).dao().dumpBoatClasses(), year, APP_VERSION, System.currentTimeMillis())
    }

    /** QR-Teile, oder null, wenn es zu viele würden (dann als Datei schicken). */
    suspend fun qrParts(t: Transfer): List<String>? = withContext(Dispatchers.Default) {
        val packed = packForQr(encodeTransfer(t))
        if (QrParts.partCount(packed) > QrParts.MAX_PARTS) null else QrParts.split(packed, QrParts.session())
    }

    /** Als Datei über das Teilen-Menü (WhatsApp, Mail ...). Fehlertext oder null. */
    suspend fun share(ctx: Context, t: Transfer): String? {
        val file = runCatching {
            withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "export").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                File(dir, transferFileName(t)).also { it.writeText(encodeTransfer(t)) }
            }
        }.getOrElse { return "Weitergabe fehlgeschlagen: ${it.message}" }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Vereinsregatta: ${t.title}")
            putExtra(
                Intent.EXTRA_TEXT,
                "${t.kind.label} \"${t.title}\" aus der App Vereinsregatta. Zum Übernehmen in der App: " +
                    "☰ > Empfangen > Aus Datei übernehmen."
            )
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "${t.kind.label} weitergeben").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return null
    }

    suspend fun readFile(ctx: Context, uri: Uri): Transfer = withContext(Dispatchers.IO) {
        val text = try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > MAX_BYTES) throw BackupException("Die Datei ist zu groß.")
                }
                String(buf.toByteArray(), Charsets.UTF_8)
            } ?: throw BackupException("Die Datei konnte nicht geöffnet werden.")
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException("Die Datei konnte nicht gelesen werden (${e.message}).")
        }
        decodeTransfer(text)
    }

    fun fromQr(bytes: ByteArray): Transfer = decodeTransfer(unpackFromQr(bytes))

    suspend fun plan(ctx: Context, t: Transfer): ImportPlan {
        val now = System.currentTimeMillis()
        val newId = { UUID.randomUUID().toString() }
        return when (t.kind) {
            TransferKind.REGATTA -> ImportPlan.RegattaPlan(planRegattaImport(t, BackupStore.snapshot(ctx)))
            TransferKind.MEMBERS -> withContext(Dispatchers.IO) {
                ImportPlan.MemberPlan(planMemberImport(t.data.members, AppDb.get(ctx).dao().dumpMembers(), now, newId))
            }
            TransferKind.CLASSES -> withContext(Dispatchers.IO) {
                val year = t.year ?: t.data.boatClasses.firstOrNull()?.year ?: throw BackupException("Die Bootsliste hat kein Jahr.")
                ImportPlan.ClassPlan(planClassImport(t.data.boatClasses, AppDb.get(ctx).dao().dumpBoatClasses(), year, now, newId))
            }
        }
    }

    /**
     * Übernimmt in einer Transaktion. Vorher wird der Stand aufgehoben ("Rückgängig" unter
     * Einstellungen & Datensicherung). withChanges = auch abweichende Bootsklassen bzw. YS übernehmen.
     */
    suspend fun apply(ctx: Context, p: ImportPlan, withChanges: Boolean) = withContext(Dispatchers.IO) {
        BackupStore.saveUndo(ctx)
        val db = AppDb.get(ctx)
        val dao = db.dao()
        val now = System.currentTimeMillis()
        db.withTransaction {
            when (p) {
                is ImportPlan.RegattaPlan -> {
                    val r = p.plan
                    r.regattaRow?.let { dao.insertRegattas(listOf(it)) }
                    dao.insertBoats(r.boats.write)
                    dao.insertRaces(r.races.write)
                    dao.insertResults(r.results.write)
                    dao.insertStamps(r.stamps.write)
                    dao.upsertBriefingItems(r.briefing.write)
                }
                is ImportPlan.MemberPlan -> {
                    dao.upsertMembers(p.plan.new)
                    if (withChanges) dao.upsertMembers(p.plan.changed.map { (m, t) -> m.copy(boatType = t, updatedAt = now) })
                }
                is ImportPlan.ClassPlan -> {
                    // Nur die Liste; vorhandene Meldungen behalten ihre gespeicherte Yardstick-Zahl
                    dao.upsertBoatClasses(p.plan.new)
                    if (withChanges) dao.upsertBoatClasses(p.plan.changed.map { (c, ys) -> c.copy(yardstick = ys, updatedAt = now) })
                }
            }
        }
        AutoBackupStore.trigger(ctx)
    }
}
