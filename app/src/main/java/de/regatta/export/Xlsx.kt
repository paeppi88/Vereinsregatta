package de.regatta.export

import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/*
 * Minimaler .xlsx-Schreiber (Office Open XML), ohne Zusatzbibliothek.
 * Ein Blatt je Tabelle: Titel, Datum/Wettfahrtsleitung, Spaltenkopf (fixiert), Zeilen, Hinweise.
 */

private const val HEAD_ROW = 4   // Zeile des Spaltenkopfs (1-basiert)

/** Blattnamen: max. 31 Zeichen, ohne []:*?/\, eindeutig. */
fun sheetNames(tables: List<Table>): List<String> {
    val used = mutableSetOf<String>()
    return tables.map { t ->
        val base = t.sheetName.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim().take(31).ifEmpty { "Blatt" }
        var name = base
        var k = 2
        while (name.lowercase() in used) {
            val suffix = " ($k)"
            name = base.take(31 - suffix.length) + suffix
            k++
        }
        used += name.lowercase()
        name
    }
}

/** Spaltenbuchstaben: 0 -> A, 25 -> Z, 26 -> AA. */
fun colName(index: Int): String {
    var i = index
    val sb = StringBuilder()
    do {
        sb.insert(0, ('A' + i % 26))
        i = i / 26 - 1
    } while (i >= 0)
    return sb.toString()
}

private fun esc(s: String): String = buildString {
    for (ch in s) {
        when {
            ch == '&' -> append("&amp;")
            ch == '<' -> append("&lt;")
            ch == '>' -> append("&gt;")
            ch == '"' -> append("&quot;")
            ch == '\t' || ch == '\n' || ch == '\r' -> append(ch)
            ch < ' ' -> {}                       // in XML nicht erlaubt
            else -> append(ch)
        }
    }
}

private fun numStr(d: Double): String =
    if (d % 1.0 == 0.0 && kotlin.math.abs(d) < 1e15) d.toLong().toString() else String.format(Locale.ROOT, "%s", d)

// Formatvorlagen (Index in cellXfs): 0 normal, 1 fett, 2 Kopf, 3 grau, 4 Titel
private const val ST_NORMAL = 0
private const val ST_BOLD = 1
private const val ST_HEAD = 2
private const val ST_MUTED = 3
private const val ST_TITLE = 4

private fun sheetXml(report: Report, t: Table): String {
    val sb = StringBuilder()
    sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
    sb.append("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
    sb.append("""<sheetViews><sheetView workbookViewId="0">""")
    sb.append("""<pane ySplit="$HEAD_ROW" topLeftCell="A${HEAD_ROW + 1}" activePane="bottomLeft" state="frozen"/>""")
    sb.append("</sheetView></sheetViews>")
    sb.append("<cols>")
    t.columns.forEachIndexed { i, c ->
        sb.append("""<col min="${i + 1}" max="${i + 1}" width="${c.excelWidth}" customWidth="1"/>""")
    }
    sb.append("</cols><sheetData>")

    fun str(ref: String, s: String, style: Int) =
        """<c r="$ref" t="inlineStr" s="$style"><is><t xml:space="preserve">${esc(s)}</t></is></c>"""

    fun row(r: Int, cells: List<String>) {
        sb.append("""<row r="$r">""")
        cells.forEach { sb.append(it) }
        sb.append("</row>")
    }

    row(1, listOf(str("A1", "${report.title} - ${t.title}", ST_TITLE)))
    val info = report.date + if (report.officer.isNotBlank()) "   |   Regattaleitung: ${report.officer}" else ""
    row(2, listOf(str("A2", info, ST_NORMAL)))
    row(HEAD_ROW, t.columns.mapIndexed { i, c -> str("${colName(i)}$HEAD_ROW", c.header, ST_HEAD) })

    var r = HEAD_ROW + 1
    for (cells in t.rows) {
        row(r, cells.take(t.columns.size).mapIndexed { i, c ->
            val ref = "${colName(i)}$r"
            val style = when {
                c.muted -> ST_MUTED
                c.bold -> ST_BOLD
                else -> ST_NORMAL
            }
            val n = c.number
            if (n != null && n.isFinite()) """<c r="$ref" s="$style"><v>${numStr(n)}</v></c>"""
            else str(ref, c.text, style)
        })
        r++
    }
    if (t.notes.isNotEmpty()) {
        r++
        for (note in t.notes) {
            row(r, listOf(str("A$r", note, ST_MUTED)))
            r++
        }
    }
    sb.append("</sheetData>")
    sb.append("""<pageMargins left="0.5" right="0.5" top="0.6" bottom="0.6" header="0.3" footer="0.3"/>""")
    sb.append("""<pageSetup paperSize="9" orientation="${if (t.landscape) "landscape" else "portrait"}" fitToWidth="1" fitToHeight="0"/>""")
    sb.append("</worksheet>")
    return sb.toString()
}

private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="4">
<font><sz val="11"/><name val="Calibri"/><family val="2"/></font>
<font><b/><sz val="11"/><name val="Calibri"/><family val="2"/></font>
<font><sz val="11"/><color rgb="FF8A8A8A"/><name val="Calibri"/><family val="2"/></font>
<font><b/><sz val="14"/><color rgb="FF0B4F9C"/><name val="Calibri"/><family val="2"/></font>
</fonts>
<fills count="3">
<fill><patternFill patternType="none"/></fill>
<fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFE3ECF7"/><bgColor indexed="64"/></patternFill></fill>
</fills>
<borders count="2">
<border><left/><right/><top/><bottom/><diagonal/></border>
<border><left/><right/><top/><bottom style="thin"><color rgb="FF0B4F9C"/></bottom><diagonal/></border>
</borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="5">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1"/>
</cellXfs>
<cellStyles count="1"><cellStyle name="Standard" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

/** Schreibt den Bericht als .xlsx in den Stream (Stream wird geschlossen). */
fun writeXlsx(report: Report, out: OutputStream) {
    val names = sheetNames(report.tables)
    ZipOutputStream(out).use { zip ->
        fun put(path: String, content: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put(
            "[Content_Types].xml",
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
                """<Default Extension="xml" ContentType="application/xml"/>""" +
                """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
                """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
                names.indices.joinToString("") {
                    """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
                } +
                "</Types>"
        )
        put(
            "_rels/.rels",
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
                "</Relationships>"
        )
        put(
            "xl/workbook.xml",
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""" +
                names.mapIndexed { i, n -> """<sheet name="${esc(n)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") +
                "</sheets></workbook>"
        )
        put(
            "xl/_rels/workbook.xml.rels",
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                names.indices.joinToString("") {
                    """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>"""
                } +
                """<Relationship Id="rId${names.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""" +
                "</Relationships>"
        )
        put("xl/styles.xml", STYLES)
        report.tables.forEachIndexed { i, t -> put("xl/worksheets/sheet${i + 1}.xml", sheetXml(report, t)) }
    }
}
