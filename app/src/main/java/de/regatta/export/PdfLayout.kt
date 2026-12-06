package de.regatta.export

/*
 * Seitenaufbau für das PDF, ohne Android: erzeugt Zeichenbefehle (Ops) in Punkt (1/72 Zoll).
 * Gezeichnet wird auf Android mit PdfDocument (AndroidExport.kt). Textbreiten liefert TextMeasure.
 */

fun interface TextMeasure {
    fun width(text: String, size: Float, bold: Boolean): Float
}

sealed interface Op
/** Text, x/y = linke Grundlinie. color = ARGB. */
data class TextOp(val x: Float, val y: Float, val text: String, val size: Float, val bold: Boolean, val color: Long) : Op
data class LineOp(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val width: Float, val color: Long) : Op
data class RectOp(val x: Float, val y: Float, val w: Float, val h: Float, val fill: Long) : Op
/** Logo-Feld: Bild wird mit Seitenverhältnis in das Feld eingepasst. */
data class LogoOp(val x: Float, val y: Float, val w: Float, val h: Float) : Op

data class PdfPage(val width: Float, val height: Float, val ops: List<Op>)

object PdfStyle {
    const val A4_W = 595f
    const val A4_H = 842f
    const val MARGIN = 36f
    const val LOGO = 64f
    const val ROW_H = 16f
    const val HEAD_H = 18f
    const val BODY = 9f
    const val SMALL = 8f
    const val BLACK = 0xFF1A1A1AL
    const val GREY = 0xFF8A8A8AL
    const val ACCENT = 0xFF0B4F9CL     // Blau wie im App-Symbol
    const val HEAD_FILL = 0xFFE3ECF7L
    const val ZEBRA = 0xFFF5F7FAL
    const val RULE = 0xFFB8C4D4L
}

/** Text auf Breite kürzen (mit "…"). */
fun fit(text: String, maxW: Float, size: Float, bold: Boolean, m: TextMeasure): String {
    if (m.width(text, size, bold) <= maxW) return text
    var lo = 0
    var hi = text.length
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (m.width(text.take(mid) + "…", size, bold) <= maxW) lo = mid else hi = mid - 1
    }
    return text.take(lo).trimEnd() + "…"
}

/** Zeilenumbruch nach Wörtern. */
fun wrap(text: String, maxW: Float, size: Float, m: TextMeasure): List<String> {
    val out = mutableListOf<String>()
    var line = ""
    for (word in text.split(" ")) {
        val cand = if (line.isEmpty()) word else "$line $word"
        if (m.width(cand, size, false) <= maxW || line.isEmpty()) line = cand
        else { out += line; line = word }
    }
    if (line.isNotEmpty()) out += line
    return out
}

/**
 * Seiten für einen Bericht. Kopf auf jeder Seite (Logo-Feld links oben, falls vorhanden,
 * Titel, Datum, Wettfahrtsleitung). Tabellen laufen über Seiten weiter, der Spaltenkopf
 * wird wiederholt. footerLeft z. B. "Erstellt mit Vereinsregatta ...". Seitenzahlen "Seite x von y".
 */
fun layoutReport(report: Report, m: TextMeasure, hasLogo: Boolean, footerLeft: String): List<PdfPage> {
    val S = PdfStyle
    val pages = mutableListOf<Pair<Pair<Float, Float>, MutableList<Op>>>()
    var ops = mutableListOf<Op>()
    var pw = S.A4_W
    var ph = S.A4_H
    var y = 0f

    fun header() {
        val x0 = S.MARGIN
        var tx = x0
        if (hasLogo) {
            ops += LogoOp(x0, S.MARGIN, S.LOGO, S.LOGO)
            tx = x0 + S.LOGO + 14f
        }
        val maxW = pw - S.MARGIN - tx
        ops += TextOp(tx, S.MARGIN + 20f, fit(report.title, maxW, 18f, true, m), 18f, true, S.ACCENT)
        ops += TextOp(tx, S.MARGIN + 38f, fit(report.date, maxW, 11f, false, m), 11f, false, S.BLACK)
        if (report.officer.isNotBlank()) {
            ops += TextOp(tx, S.MARGIN + 54f, fit("Regattaleitung: ${report.officer}", maxW, 11f, false, m), 11f, false, S.BLACK)
        }
        val lineY = S.MARGIN + maxOf(if (hasLogo) S.LOGO else 0f, if (report.officer.isNotBlank()) 58f else 42f) + 8f
        ops += LineOp(S.MARGIN, lineY, pw - S.MARGIN, lineY, 1.2f, S.ACCENT)
        y = lineY + 22f
    }

    fun newPage(landscape: Boolean) {
        pw = if (landscape) S.A4_H else S.A4_W
        ph = if (landscape) S.A4_W else S.A4_H
        ops = mutableListOf()
        pages += (pw to ph) to ops
        header()
    }

    val bottom: () -> Float = { ph - S.MARGIN - 18f }   // Platz für die Fußzeile

    var currentLandscape: Boolean? = null
    for (t in report.tables) {
        val needNew = currentLandscape == null || t.newPage || t.landscape != currentLandscape ||
            y + 20f + S.HEAD_H + 2 * S.ROW_H > bottom()
        if (needNew) newPage(t.landscape) else y += 14f
        currentLandscape = t.landscape

        val tableW = pw - 2 * S.MARGIN
        val widths = columnWidths(t, tableW, m)
        val xs = widths.runningFold(S.MARGIN) { acc, w -> acc + w }

        fun title(cont: Boolean) {
            ops += TextOp(S.MARGIN, y, t.title + if (cont) " (Fortsetzung)" else "", 13f, true, S.ACCENT)
            y += 8f
        }

        fun headRow() {
            ops += RectOp(S.MARGIN, y, tableW, S.HEAD_H, S.HEAD_FILL)
            t.columns.forEachIndexed { i, c -> cellText(ops, c.header, c.align, xs[i], widths[i], y + 12.5f, S.BODY, true, S.BLACK, m) }
            ops += LineOp(S.MARGIN, y + S.HEAD_H, S.MARGIN + tableW, y + S.HEAD_H, 0.8f, S.RULE)
            y += S.HEAD_H
        }

        title(false)
        headRow()
        if (t.rows.isEmpty()) {
            ops += TextOp(S.MARGIN + 4f, y + 12f, "Keine Einträge.", S.BODY, false, S.GREY)
            y += S.ROW_H
        }
        t.rows.forEachIndexed { r, row ->
            if (y + S.ROW_H > bottom()) {
                newPage(t.landscape)
                title(true)
                headRow()
            }
            if (r % 2 == 1) ops += RectOp(S.MARGIN, y, tableW, S.ROW_H, S.ZEBRA)
            row.forEachIndexed { i, cell ->
                if (i < t.columns.size) {
                    cellText(
                        ops, cell.text, t.columns[i].align, xs[i], widths[i], y + 11.5f, S.BODY, cell.bold,
                        if (cell.muted) S.GREY else S.BLACK, m
                    )
                }
            }
            y += S.ROW_H
        }
        ops += LineOp(S.MARGIN, y, S.MARGIN + tableW, y, 0.8f, S.RULE)
        y += 6f

        for (note in t.notes) {
            for (line in wrap(note, tableW, S.SMALL, m)) {
                if (y + 11f > bottom()) newPage(t.landscape)
                y += 11f
                ops += TextOp(S.MARGIN, y, line, S.SMALL, false, S.GREY)
            }
        }
        y += 6f
    }
    if (pages.isEmpty()) newPage(false)

    // Fußzeile mit Seitenzahlen
    val total = pages.size
    return pages.mapIndexed { i, (size, list) ->
        val (w, h) = size
        val fy = h - S.MARGIN + 4f
        list += LineOp(S.MARGIN, fy - 11f, w - S.MARGIN, fy - 11f, 0.5f, S.RULE)
        list += TextOp(S.MARGIN, fy, fit(footerLeft, w * 0.6f, S.SMALL, false, m), S.SMALL, false, S.GREY)
        val pg = "Seite ${i + 1} von $total"
        list += TextOp(w - S.MARGIN - m.width(pg, S.SMALL, false), fy, pg, S.SMALL, false, S.GREY)
        PdfPage(w, h, list)
    }
}

/**
 * Spaltenbreiten nach Inhalt: Zahlen- und Kurzspalten (nicht linksbündig) bekommen genau ihre
 * nötige Breite, der Rest geht an die Textspalten (Steuermann, Vorschoter, Boot ...), bei Platz-
 * überschuss anteilig nach Gewicht, bei Platzmangel so, dass keine mehr bekommt als nötig und
 * nur die längsten gekürzt werden. Querformat gibt damit vor allem den Namen mehr Platz.
 */
fun columnWidths(t: Table, tableW: Float, m: TextMeasure): List<Float> {
    val S = PdfStyle
    val n = t.columns.size
    if (n == 0) return emptyList()
    val pad = 12f   // 2 x 5 Innenabstand + etwas Luft
    val natural = t.columns.mapIndexed { i, c ->
        val cells = t.rows.mapNotNull { it.getOrNull(i) }.map { m.width(it.text, S.BODY, it.bold) }
        maxOf(m.width(c.header, S.BODY, true), cells.maxOrNull() ?: 0f) + pad
    }
    val byWeight = run {
        val total = t.columns.sumOf { it.weight.toDouble() }.toFloat()
        t.columns.map { it.weight / total * tableW }
    }
    val text = (0 until n).filter { t.columns[it].align == Align.LEFT }
    val fixed = (0 until n).filter { it !in text }
    // Zahlenspalten mit etwas Luft, mindestens 30 pt (sonst kleben z. B. L1 und L2 aneinander)
    val fixedNat = natural.map { maxOf(it + 6f, 30f) }
    val fixedW = fixed.sumOf { fixedNat[it].toDouble() }.toFloat()
    // keine Textspalten oder Zahlen allein schon zu breit: alte Aufteilung nach Gewicht
    if (text.isEmpty() || fixedW > tableW * 0.75f) return byWeight

    val w = FloatArray(n)
    fixed.forEach { w[it] = fixedNat[it] }
    var rest = tableW - fixedW
    val textNatural = text.sumOf { natural[it].toDouble() }.toFloat()
    if (textNatural <= rest) {
        val extra = rest - textNatural
        val tw = text.sumOf { t.columns[it].weight.toDouble() }.toFloat()
        text.forEach { w[it] = natural[it] + extra * t.columns[it].weight / tw }
    } else {
        // Wasserstand: nach Gewicht verteilen, aber höchstens die nötige Breite; Überschuss weiterreichen
        var open = text.toMutableList()
        while (open.isNotEmpty()) {
            val tw = open.sumOf { t.columns[it].weight.toDouble() }.toFloat()
            val capped = open.filter { natural[it] <= rest * t.columns[it].weight / tw }
            if (capped.isEmpty()) {
                open.forEach { w[it] = rest * t.columns[it].weight / tw }
                break
            }
            capped.forEach { w[it] = natural[it]; rest -= natural[it] }
            open = open.filter { it !in capped }.toMutableList()
        }
    }
    return w.toList()
}

private fun cellText(
    ops: MutableList<Op>, text: String, align: Align, x: Float, w: Float, baseY: Float,
    size: Float, bold: Boolean, color: Long, m: TextMeasure
) {
    if (text.isEmpty()) return
    val pad = 5f
    val s = fit(text, w - 2 * pad, size, bold, m)
    val tw = m.width(s, size, bold)
    val tx = when (align) {
        Align.LEFT -> x + pad
        Align.RIGHT -> x + w - pad - tw
        Align.CENTER -> x + (w - tw) / 2
    }
    ops += TextOp(tx, baseY, s, size, bold, color)
}
