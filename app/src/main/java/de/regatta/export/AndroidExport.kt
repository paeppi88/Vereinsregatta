package de.regatta.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import de.regatta.APP_VERSION
import de.regatta.AppPrefs
import de.regatta.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Vereinslogo: wird als PNG (max. 512 px) im App-Speicher abgelegt. */
object LogoStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "logo.png")

    fun exists(ctx: Context): Boolean = file(ctx).exists()

    fun load(ctx: Context): Bitmap? = file(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    /** Bild vom Gerät übernehmen. true = erfolgreich. */
    fun save(ctx: Context, uri: Uri): Boolean {
        return runCatching { saveInternal(ctx, uri) }.getOrDefault(false)
    }

    private fun saveInternal(ctx: Context, uri: Uri): Boolean {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return false
        val scale = minOf(1f, 512f / maxOf(raw.width, raw.height))
        val bmp = if (scale < 1f) {
            Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
        } else raw
        file(ctx).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return true
    }

    fun delete(ctx: Context) {
        file(ctx).delete()
    }

    /** Logo als PNG-Bytes (für die Sicherung), null = kein Logo. */
    fun bytes(ctx: Context): ByteArray? = file(ctx).takeIf { it.exists() }?.readBytes()

    /** Logo aus der Sicherung übernehmen (null = Logo entfernen). */
    fun writeBytes(ctx: Context, png: ByteArray?) {
        if (png == null) file(ctx).delete() else file(ctx).writeBytes(png)
    }
}

enum class ExportFormat(val ext: String, val mime: String, val label: String) {
    PDF("pdf", "application/pdf", "PDF"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel")
}

private fun paint(size: Float, bold: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    textSize = size
}

/** Zeichnet den Bericht als PDF (A4, Einheiten in Punkt). */
/**
 * App-Symbol als Bild (Vorder- auf Hintergrund, sichtbarer Bereich wie auf dem Startbildschirm,
 * abgerundet). Ersetzt im PDF-Kopf das Vereinslogo, solange keins hinterlegt ist.
 */
fun appIconBitmap(ctx: Context, size: Int = 384): Bitmap? = runCatching {
    val opts = BitmapFactory.Options().apply { inScaled = false }
    val bg = BitmapFactory.decodeResource(ctx.resources, R.mipmap.ic_launcher_background, opts)
    val fg = BitmapFactory.decodeResource(ctx.resources, R.mipmap.ic_launcher_foreground, opts)
    // ganzes Symbol (108 Einheiten) zeichnen, dann den sichtbaren Teil (mittlere 72) ausschneiden
    val full = Bitmap.createBitmap(size * 3 / 2, size * 3 / 2, Bitmap.Config.ARGB_8888)
    Canvas(full).apply {
        val dst = Rect(0, 0, full.width, full.height)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        drawBitmap(bg, null, dst, p)
        drawBitmap(fg, null, dst, p)
    }
    val inner = Bitmap.createBitmap(full, size / 4, size / 4, size, size)
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    Canvas(out).drawRoundRect(
        RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.22f, size * 0.22f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(inner, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    )
    out
}.getOrNull()

fun writePdf(ctx: Context, report: Report, out: File) {
    // Vereinslogo, sonst das App-Symbol als Markenzeichen (nie beide)
    val logo = LogoStore.load(ctx) ?: appIconBitmap(ctx)
    val measure = TextMeasure { s, size, bold -> paint(size, bold).measureText(s) }
    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    val pages = layoutReport(
        report.withOrientation(AppPrefs.pdfOrientation(ctx)), measure, logo != null,
        "Erstellt mit Vereinsregatta v$APP_VERSION am $stamp"
    )

    val doc = PdfDocument()
    try {
        pages.forEachIndexed { i, p ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(p.width.toInt(), p.height.toInt(), i + 1).create())
            val c = page.canvas
            for (op in p.ops) {
                when (op) {
                    is RectOp -> c.drawRect(op.x, op.y, op.x + op.w, op.y + op.h, Paint().apply {
                        color = op.fill.toInt(); style = Paint.Style.FILL
                    })
                    is LineOp -> c.drawLine(op.x1, op.y1, op.x2, op.y2, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = op.color.toInt(); strokeWidth = op.width
                    })
                    is TextOp -> c.drawText(op.text, op.x, op.y, paint(op.size, op.bold).apply { color = op.color.toInt() })
                    is LogoOp -> if (logo != null) {
                        val s = minOf(op.w / logo.width, op.h / logo.height)
                        val w = logo.width * s
                        val h = logo.height * s
                        val dst = RectF(op.x + (op.w - w) / 2, op.y + (op.h - h) / 2, op.x + (op.w + w) / 2, op.y + (op.h + h) / 2)
                        c.drawBitmap(logo, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                    }
                }
            }
            doc.finishPage(page)
        }
        out.outputStream().use { doc.writeTo(it) }
    } finally {
        doc.close()
    }
}

/**
 * Erzeugt die Datei im Cache und öffnet das Teilen-Menü (Mail, Messenger, Drive, Dateien ...).
 * Gibt eine Fehlermeldung zurück oder null bei Erfolg.
 */
suspend fun exportAndShare(ctx: Context, report: Report, format: ExportFormat): String? {
    val file = runCatching {
        withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "export").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }   // alte Exporte aufräumen
            val f = File(dir, "${report.fileBase}.${format.ext}")
            when (format) {
                ExportFormat.PDF -> writePdf(ctx, report, f)
                ExportFormat.XLSX -> f.outputStream().use { writeXlsx(report, it) }
            }
            f
        }
    }.getOrElse { return "Export fehlgeschlagen: ${it.message}" }

    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = format.mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, report.title)
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, "${format.label} teilen").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    return null
}
