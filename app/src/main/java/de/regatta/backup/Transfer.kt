package de.regatta.backup

import de.regatta.boats.cleanName
import de.regatta.boats.nameKey
import de.regatta.data.Boat
import de.regatta.data.BoatClass
import de.regatta.data.BriefingItem
import de.regatta.data.FinishStamp
import de.regatta.data.Member
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.Deflater
import java.util.zip.Inflater

/*
 * Weitergabe (v0.20): eine Regatta, die Mitgliederliste oder die Bootsliste eines Jahres von
 * Handy zu Handy, per QR-Code oder als Datei (WhatsApp, Mail). Es gibt kein Haupt-Handy.
 * Anders als "Sicherung einlesen" wird nichts ersetzt, sondern ZUSAMMENGEFÜHRT:
 * - Regatta: Abgleich über die IDs (UUIDs); gleiche ID -> der neuere Stand (updatedAt) gewinnt.
 *   Gelöschte Einträge reisen mit (Löschen ist nur Markierung).
 * - Mitglieder und Bootsliste: Abgleich über den Namen, weil jedes Handy eigene IDs anlegt.
 */

const val TRANSFER_FORMAT = "vereinsregatta-weitergabe"

enum class TransferKind(val key: String, val label: String) {
    REGATTA("regatta", "Regatta"),
    MEMBERS("members", "Mitgliederliste"),
    CLASSES("classes", "Bootsliste");

    companion object {
        fun of(key: String?): TransferKind? = entries.firstOrNull { it.key == key }
    }
}

class Transfer(val kind: TransferKind, val title: String, val year: Int?, val data: BackupData)

private fun emptyData(appVersion: String, createdAt: Long) = BackupData(
    DB_VERSION, appVersion, createdAt, emptyList(), emptyList(), emptyList(), emptyList(),
    emptyList(), emptyList(), emptyList(), null
)

/** Alle Zeilen einer Regatta aus dem Gesamtbestand (auch gelöschte), ohne Logo und Vereinsdaten. */
fun regattaTransfer(all: BackupData, regattaId: String, appVersion: String, now: Long): Transfer {
    val reg = all.regattas.first { it.id == regattaId }
    val races = all.races.filter { it.regattaId == regattaId }
    val raceIds = races.map { it.id }.toSet()
    val d = BackupData(
        DB_VERSION, appVersion, now,
        regattas = listOf(reg),
        boats = all.boats.filter { it.regattaId == regattaId },
        races = races,
        results = all.results.filter { it.raceId in raceIds },
        stamps = all.stamps.filter { it.raceId in raceIds && !it.deleted },
        championshipSettings = emptyList(), boatClasses = emptyList(), logoPng = null,
        briefingItems = all.briefingItems.filter { it.regattaId == regattaId }
    )
    return Transfer(TransferKind.REGATTA, reg.name, reg.date.take(4).toIntOrNull(), d)
}

fun membersTransfer(members: List<Member>, appVersion: String, now: Long): Transfer {
    val base = emptyData(appVersion, now)
    val d = BackupData(
        base.dbVersion, appVersion, now, emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), emptyList(), emptyList(), null, members = members.filter { !it.deleted }
    )
    return Transfer(TransferKind.MEMBERS, "Mitgliederliste", null, d)
}

fun classesTransfer(classes: List<BoatClass>, year: Int, appVersion: String, now: Long): Transfer {
    val d = BackupData(
        DB_VERSION, appVersion, now, emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), emptyList(), classes.filter { !it.deleted && it.year == year }, null
    )
    return Transfer(TransferKind.CLASSES, "Bootsliste $year", year, d)
}

fun encodeTransfer(t: Transfer): String =
    encodeData(TRANSFER_FORMAT, t.data, linkedMapOf("kind" to t.kind.key, "title" to t.title, "year" to t.year))

fun decodeTransfer(text: String): Transfer {
    val (d, root) = try {
        decodeData(text, TRANSFER_FORMAT, "Weitergabe", "Weitergabe")
    } catch (e: BackupException) {
        // Häufiger Irrtum: eine Sicherung statt einer Weitergabe gewählt
        if (text.contains("\"$BACKUP_FORMAT\"")) {
            throw BackupException("Das ist eine Sicherung, keine Weitergabe. Sicherungen über ☰ > Einstellungen & Datensicherung einlesen (ersetzt alle Daten).")
        }
        throw e
    }
    val kind = TransferKind.of(root["kind"] as? String) ?: throw BackupException("Unbekannter Inhalt der Weitergabe.")
    val year = (root["year"] as? Long)?.toInt()
    if (kind == TransferKind.REGATTA && d.regattas.size != 1) throw BackupException("Die Weitergabe enthält keine Regatta.")
    return Transfer(kind, (root["title"] as? String) ?: kind.label, year, d)
}

/** z. B. "Vereinsregatta_Regatta_Herbstpokal_2026-12-10.json" */
fun transferFileName(t: Transfer, zone: ZoneId = ZoneId.systemDefault()): String {
    val day = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone).format(Instant.ofEpochMilli(t.data.createdAt))
    val title = t.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().replace(Regex("\\s+"), "_").take(40)
    return "Vereinsregatta_${t.kind.label}_${title.ifEmpty { "Daten" }}_$day.json".replace("__", "_")
}

// ---------- Verpacken für QR-Codes ----------

/*
 * Für QR-Codes wird die Weitergabe platzsparend umgeschrieben: jede Tabelle als Spaltenliste +
 * Zeilen (statt Feldnamen in jeder Zeile), ohne Leerzeichen, dann komprimiert.
 * unpackFromQr macht daraus wieder genau das Dateiformat (decodeTransfer liest beides gleich).
 */
fun packForQr(transferText: String): ByteArray {
    val root = (Json.parse(transferText) as Map<*, *>).toMutableMap()
    val tables = root["tables"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
    root["tables"] = tables.mapValues { (name, rows) ->
        var list = (rows as? List<*>)?.filterIsInstance<Map<*, *>>() ?: emptyList()
        // Ergebnis-ID ist immer "laufId:bootId" und wird beim Entpacken wieder gebildet
        if (name == "RaceResult" && list.all { it["id"] == "${it["raceId"]}:${it["boatId"]}" }) list = list.map { it - "id" }
        val cols = list.flatMap { it.keys }.distinct().map { it.toString() }
        mapOf("c" to cols, "r" to list.map { r -> cols.map { r[it] } })
    }.filterValues { (it["r"] as List<*>).isNotEmpty() }.mapKeys { it.key.toString() }
    root["packed"] = 1L
    return compress(Json.writeCompact(root))
}

fun unpackFromQr(bytes: ByteArray): String {
    val text = decompress(bytes)
    val root = (try { Json.parse(text) } catch (e: Json.ParseException) { null }) as? Map<*, *>
        ?: throw BackupException("Die QR-Daten sind beschädigt.")
    if (root["packed"] == null) return text
    val tables = (root["tables"] as? Map<*, *> ?: emptyMap<Any?, Any?>()).mapValues { (_, t) ->
        val m = t as? Map<*, *> ?: throw BackupException("Die QR-Daten sind beschädigt.")
        val cols = (m["c"] as? List<*>)?.map { it.toString() } ?: emptyList()
        (m["r"] as? List<*> ?: emptyList<Any?>()).map { row ->
            val vals = row as? List<*> ?: throw BackupException("Die QR-Daten sind beschädigt.")
            LinkedHashMap<String, Any?>().apply {
                cols.forEachIndexed { i, c -> put(c, vals.getOrNull(i)) }
                if (!containsKey("id") && containsKey("raceId") && containsKey("boatId")) put("id", "${get("raceId")}:${get("boatId")}")
            }
        }
    }.mapKeys { it.key.toString() }
    val out = LinkedHashMap<String, Any?>()
    root.forEach { (k, v) -> if (k != "packed") out[k.toString()] = if (k == "tables") tables else v }
    return Json.write(out)
}

fun compress(text: String): ByteArray {
    val d = Deflater(Deflater.BEST_COMPRESSION, true)
    d.setInput(text.toByteArray(Charsets.UTF_8))
    d.finish()
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (!d.finished()) out.write(buf, 0, d.deflate(buf))
    d.end()
    return out.toByteArray()
}

fun decompress(bytes: ByteArray, maxBytes: Int = 20_000_000): String {
    val inf = Inflater(true)
    inf.setInput(bytes)
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    try {
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(buf, 0, n)
            if (out.size() > maxBytes) throw BackupException("Die Daten sind zu groß.")
        }
    } catch (e: java.util.zip.DataFormatException) {
        throw BackupException("Die QR-Daten sind beschädigt.")
    } finally {
        inf.end()
    }
    return out.toString(Charsets.UTF_8.name())
}

/**
 * Base45 (RFC 9285): nur Zeichen, die ein QR-Code im platzsparenden Alphanumerik-Modus kann.
 */
object Base45 {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    fun encode(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 3 / 2 + 2)
        var i = 0
        while (i + 1 < bytes.size) {
            var n = (bytes[i].toInt() and 0xFF) * 256 + (bytes[i + 1].toInt() and 0xFF)
            sb.append(ALPHABET[n % 45]); n /= 45
            sb.append(ALPHABET[n % 45]); n /= 45
            sb.append(ALPHABET[n])
            i += 2
        }
        if (i < bytes.size) {
            val n = bytes[i].toInt() and 0xFF
            sb.append(ALPHABET[n % 45]).append(ALPHABET[n / 45])
        }
        return sb.toString()
    }

    fun decode(text: String): ByteArray {
        val v = text.map { c -> ALPHABET.indexOf(c).also { if (it < 0) throw BackupException("Ungültiges Zeichen im QR-Code.") } }
        if (v.size % 3 == 1) throw BackupException("QR-Code unvollständig.")
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < v.size) {
            if (i + 2 < v.size) {
                val n = v[i] + v[i + 1] * 45 + v[i + 2] * 2025
                if (n > 0xFFFF) throw BackupException("QR-Code beschädigt.")
                out.write(n shr 8); out.write(n and 0xFF)
                i += 3
            } else {
                val n = v[i] + v[i + 1] * 45
                if (n > 0xFF) throw BackupException("QR-Code beschädigt.")
                out.write(n)
                i += 2
            }
        }
        return out.toByteArray()
    }
}

/**
 * Ein Teil: "VR1:<Sitzung>:<Nr>/<Anzahl>:<Base45>". Die Sitzung unterscheidet zwei Weitergaben,
 * damit sich Teile verschiedener Sender nicht mischen.
 */
object QrParts {
    const val PREFIX = "VR1:"
    const val CHUNK_BYTES = 1100
    /** Mehr Codes werden unhandlich: dann lieber als Datei schicken. */
    const val MAX_PARTS = 8

    fun split(bytes: ByteArray, session: String, chunk: Int = CHUNK_BYTES): List<String> {
        val chunks = if (bytes.isEmpty()) listOf(bytes) else bytes.toList().chunked(chunk).map { it.toByteArray() }
        return chunks.mapIndexed { i, c -> "$PREFIX$session:${i + 1}/${chunks.size}:${Base45.encode(c)}" }
    }

    fun partCount(bytes: ByteArray, chunk: Int = CHUNK_BYTES): Int = maxOf(1, (bytes.size + chunk - 1) / chunk)

    /** Zufällige Sitzungskennung aus 4 Zeichen (A-Z, 0-9). */
    fun session(random: kotlin.random.Random = kotlin.random.Random.Default): String =
        (1..4).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[random.nextInt(32)] }.joinToString("")
}

/** Sammelt gescannte Teile in beliebiger Reihenfolge. */
class QrCollector {
    sealed interface State
    data object Waiting : State
    data class Progress(val have: Int, val total: Int) : State
    class Complete(val bytes: ByteArray) : State
    data class Invalid(val message: String) : State

    private var session: String? = null
    private var total = 0
    private val parts = HashMap<Int, ByteArray>()

    var state: State = Waiting
        private set

    /** Gibt den neuen Stand zurück. Fremde QR-Codes werden gemeldet, ändern aber nichts. */
    fun add(text: String): State {
        if (state is Complete) return state
        if (!text.startsWith(QrParts.PREFIX)) return Invalid("Das ist kein QR-Code von Vereinsregatta.").also { if (state !is Progress) state = it }
        val rest = text.removePrefix(QrParts.PREFIX)
        val bits = rest.split(':', limit = 3)
        val nm = bits.getOrNull(1)?.split('/')
        val idx = nm?.getOrNull(0)?.toIntOrNull()
        val cnt = nm?.getOrNull(1)?.toIntOrNull()
        if (bits.size < 3 || idx == null || cnt == null || cnt < 1 || idx !in 1..cnt) {
            return Invalid("QR-Code nicht lesbar.").also { if (state !is Progress) state = it }
        }
        val data = try { Base45.decode(bits[2]) } catch (e: BackupException) {
            return Invalid(e.message ?: "QR-Code beschädigt.").also { if (state !is Progress) state = it }
        }
        if (bits[0] != session || cnt != total) {
            // andere Weitergabe: neu anfangen
            session = bits[0]; total = cnt; parts.clear()
        }
        parts[idx] = data
        state = if (parts.size == total) {
            val out = ByteArrayOutputStream()
            (1..total).forEach { out.write(parts.getValue(it)) }
            Complete(out.toByteArray())
        } else Progress(parts.size, total)
        return state
    }

    fun missing(): List<Int> = (1..total).filter { it !in parts }
}

// ---------- Zusammenführen ----------

class MergeResult<T>(val write: List<T>, val new: Int, val updated: Int, val unchanged: Int) {
    val changed: Int get() = new + updated
}

/** Gleiche ID -> der neuere Stand gewinnt (bei Gleichstand bleibt der vorhandene). */
fun <T> mergeById(incoming: List<T>, existing: List<T>, id: (T) -> String, updatedAt: (T) -> Long): MergeResult<T> {
    val have = existing.associateBy(id)
    val write = mutableListOf<T>()
    var new = 0; var upd = 0; var same = 0
    for (row in incoming) {
        val old = have[id(row)]
        when {
            old == null -> { write += row; new++ }
            updatedAt(row) > updatedAt(old) && row != old -> { write += row; upd++ }
            else -> same++
        }
    }
    return MergeResult(write, new, upd, same)
}

class RegattaImport(
    val regatta: Regatta,
    val isNew: Boolean,
    val regattaRow: Regatta?,
    val boats: MergeResult<Boat>,
    val races: MergeResult<Race>,
    val results: MergeResult<RaceResult>,
    val stamps: MergeResult<FinishStamp>,
    val briefing: MergeResult<BriefingItem>,
    val renumbered: List<Pair<Int, Int>>
) {
    val nothingToDo: Boolean
        get() = regattaRow == null && boats.write.isEmpty() && races.write.isEmpty() && results.write.isEmpty() &&
            stamps.write.isEmpty() && briefing.write.isEmpty()

    /** Text für die Rückfrage vor dem Übernehmen. */
    fun summary(): String = buildString {
        val boatsNow = boats.write.count { !it.deleted }
        val racesNow = races.write.count { !it.deleted }
        if (isNew) {
            append("Neue Regatta: ${regatta.name} (${regatta.date})\n")
            append("$boatsNow ${if (boatsNow == 1) "Meldung" else "Meldungen"}, $racesNow ${if (racesNow == 1) "Lauf" else "Läufe"}")
            val closed = races.write.count { !it.deleted && it.closedAt != null }
            if (racesNow > 0) append(" ($closed abgeschlossen)")
        } else if (nothingToDo) {
            append("${regatta.name} (${regatta.date}) ist schon auf dem neuesten Stand. Es gibt nichts zu übernehmen.")
        } else {
            append("${regatta.name} (${regatta.date}) ist schon vorhanden. Neuere Einträge werden übernommen:\n")
            val parts = listOfNotNull(
                if (regattaRow != null) "Regatta-Angaben" else null,
                boats.changed.takeIf { it > 0 }?.let { "$it ${if (it == 1) "Meldung" else "Meldungen"}" },
                races.changed.takeIf { it > 0 }?.let { "$it ${if (it == 1) "Lauf" else "Läufe"}" },
                results.changed.takeIf { it > 0 }?.let { "$it ${if (it == 1) "Ergebnis" else "Ergebnisse"}" },
                stamps.changed.takeIf { it > 0 }?.let { "$it ${if (it == 1) "Zeitmarke" else "Zeitmarken"}" },
                briefing.changed.takeIf { it > 0 }?.let { "$it Punkt(e) der Besprechung" }
            )
            append(parts.joinToString(", "))
            append("\nWas auf diesem Handy neuer ist, bleibt.")
        }
        renumbered.forEach { (from, to) -> append("\nLauf $from gibt es hier schon: wird als Lauf $to übernommen.") }
    }
}

/**
 * Plant das Übernehmen einer Regatta. existing = alle Zeilen dieses Handys (auch gelöschte).
 * Läufe, die auf beiden Handys unabhängig mit derselben Nummer angelegt wurden, bekommen die
 * nächste freie Nummer (sonst gäbe es "Lauf 3" doppelt).
 */
fun planRegattaImport(t: Transfer, existing: BackupData): RegattaImport {
    val d = t.data
    val reg = d.regattas.single()
    val oldReg = existing.regattas.firstOrNull { it.id == reg.id }
    // hier gelöscht, beim anderen nicht: wiederherstellen
    val restore = oldReg != null && oldReg.deleted && !reg.deleted
    val regRow = when {
        oldReg == null -> reg
        restore -> reg.copy(updatedAt = maxOf(reg.updatedAt, oldReg.updatedAt + 1))
        reg.updatedAt > oldReg.updatedAt && reg != oldReg -> reg
        else -> null
    }
    val existingRaces = existing.races.filter { it.regattaId == reg.id }
    val existingIds = existingRaces.map { it.id }.toSet()
    val raceMerge = mergeById(d.races, existingRaces, { it.id }, { it.updatedAt })
    val replaced = raceMerge.write.map { it.id }.toSet()
    // belegte Nummern: vorhandene Läufe, die bleiben, und bekannte Läufe mit neuerem Stand
    val occupied = existingRaces.filter { !it.deleted && it.id !in replaced }.map { it.number }.toMutableSet()
    raceMerge.write.filter { !it.deleted && it.id in existingIds }.forEach { occupied += it.number }
    val renumbered = mutableListOf<Pair<Int, Int>>()
    val races = raceMerge.write.sortedBy { it.number }.map { r ->
        if (r.deleted || r.id in existingIds || r.number !in occupied) {
            if (!r.deleted) occupied += r.number
            r
        } else {
            val n = (occupied.maxOrNull() ?: 0) + 1
            occupied += n
            renumbered += r.number to n
            r.copy(number = n)
        }
    }
    return RegattaImport(
        regatta = reg,
        isNew = oldReg == null || restore,
        regattaRow = regRow,
        boats = mergeById(d.boats, existing.boats, { it.id }, { it.updatedAt }),
        races = MergeResult(races, raceMerge.new, raceMerge.updated, raceMerge.unchanged),
        results = mergeById(d.results, existing.results, { it.id }, { it.updatedAt }),
        stamps = mergeById(d.stamps, existing.stamps, { it.id }, { it.updatedAt }),
        briefing = mergeById(d.briefingItems, existing.briefingItems, { it.id }, { it.updatedAt }),
        renumbered = renumbered
    )
}

/** Mitglieder: Abgleich über den Namen. changed = gleicher Name, andere Bootsklasse. */
class MemberImport(val new: List<Member>, val changed: List<Pair<Member, String>>, val unchanged: Int) {
    fun summary(): String = buildString {
        append(if (new.isEmpty()) "Keine neuen Mitglieder." else "${new.size} neue ${if (new.size == 1) "Mitglied" else "Mitglieder"}: " +
            new.take(8).joinToString(", ") { it.name } + if (new.size > 8) " …" else "")
        if (changed.isNotEmpty()) append("\n${changed.size} mit anderer Bootsklasse: " +
            changed.take(5).joinToString(", ") { (m, t) -> "${m.name} (${m.boatType.ifEmpty { "ohne" }} → ${t.ifEmpty { "ohne" }})" } +
            if (changed.size > 5) " …" else "")
        if (unchanged > 0) append("\n$unchanged schon gleich vorhanden.")
    }
}

fun planMemberImport(incoming: List<Member>, existing: List<Member>, now: Long, newId: () -> String): MemberImport {
    val have = existing.filter { !it.deleted }.associateBy { nameKey(it.name) }
    val seen = HashSet<String>()
    val new = mutableListOf<Member>()
    val changed = mutableListOf<Pair<Member, String>>()
    var same = 0
    for (m in incoming.filter { !it.deleted && cleanName(it.name).isNotEmpty() }) {
        val key = nameKey(m.name)
        if (!seen.add(key)) continue
        val old = have[key]
        val type = cleanName(m.boatType)
        when {
            old == null -> new += Member(newId(), cleanName(m.name), type, updatedAt = now)
            nameKey(old.boatType) != nameKey(type) -> changed += old to type
            else -> same++
        }
    }
    return MemberImport(new, changed, same)
}

/** Bootsliste eines Jahres: Abgleich über den Klassennamen. changed = andere Yardstick-Zahl. */
class ClassImport(val year: Int, val new: List<BoatClass>, val changed: List<Pair<BoatClass, Double>>, val unchanged: Int) {
    fun summary(): String = buildString {
        append("Bootsliste $year: ")
        append(if (new.isEmpty()) "keine neuen Klassen." else "${new.size} neue: " +
            new.take(8).joinToString(", ") { it.name } + if (new.size > 8) " …" else "")
        if (changed.isNotEmpty()) append("\n${changed.size} mit anderer Yardstick-Zahl: " +
            changed.take(6).joinToString(", ") { (c, y) -> "${c.name} ${fmt(c.yardstick)} → ${fmt(y)}" } +
            if (changed.size > 6) " …" else "")
        if (unchanged > 0) append("\n$unchanged schon gleich vorhanden.")
    }
    private fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
}

fun planClassImport(incoming: List<BoatClass>, existing: List<BoatClass>, year: Int, now: Long, newId: () -> String): ClassImport {
    val have = existing.filter { !it.deleted && it.year == year }.associateBy { nameKey(it.name) }
    val seen = HashSet<String>()
    val new = mutableListOf<BoatClass>()
    val changed = mutableListOf<Pair<BoatClass, Double>>()
    var same = 0
    for (c in incoming.filter { !it.deleted && cleanName(it.name).isNotEmpty() }) {
        val key = nameKey(c.name)
        if (!seen.add(key)) continue
        val old = have[key]
        when {
            old == null -> new += BoatClass(newId(), year, cleanName(c.name), c.yardstick, updatedAt = now)
            old.yardstick != c.yardstick -> changed += old to c.yardstick
            else -> same++
        }
    }
    return ClassImport(year, new, changed, same)
}
