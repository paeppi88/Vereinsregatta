package de.regatta.backup

import de.regatta.data.Boat
import de.regatta.data.BoatClass
import de.regatta.data.ChampionshipSettings
import de.regatta.data.FinishStamp
import de.regatta.data.BriefingItem
import de.regatta.data.BriefingTemplateItem
import de.regatta.data.Member
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64

/** Datenbank-Version. Wird auch in Database.kt (@Database) verwendet: nur hier erhöhen. */
const val DB_VERSION = 15

const val BACKUP_FORMAT = "vereinsregatta-sicherung"
const val BACKUP_FORMAT_VERSION = 1

/**
 * Inhalt einer Sicherungsdatei: alle Tabellen vollständig, auch als gelöscht markierte
 * Einträge (für späteren Sync), dazu das Vereinslogo (PNG).
 */
class BackupData(
    val dbVersion: Int,
    val appVersion: String,
    val createdAt: Long,
    val regattas: List<Regatta>,
    val boats: List<Boat>,
    val races: List<Race>,
    val results: List<RaceResult>,
    val stamps: List<FinishStamp>,
    val championshipSettings: List<ChampionshipSettings>,
    val boatClasses: List<BoatClass>,
    val logoPng: ByteArray?,
    val members: List<Member> = emptyList(),
    val briefingTemplate: List<BriefingTemplateItem> = emptyList(),
    val briefingItems: List<BriefingItem> = emptyList()
)

/** Kurzübersicht für die Rückfrage vor dem Einlesen. */
data class BackupSummary(
    val createdAt: Long,
    val appVersion: String,
    val regattas: Int,
    val years: List<Int>,
    val boats: Int,
    val races: Int,
    val hasLogo: Boolean,
    val members: Int = 0
) {
    /** z. B. "5 Regatten (2025-2026), 62 Meldungen, 14 Läufe, mit Logo" */
    fun text(): String = buildString {
        append("$regattas ${if (regattas == 1) "Regatta" else "Regatten"}")
        if (years.isNotEmpty()) {
            append(" (")
            append(if (years.size == 1) "${years[0]}" else "${years.first()}-${years.last()}")
            append(")")
        }
        append(", $boats ${if (boats == 1) "Meldung" else "Meldungen"}")
        append(", $races ${if (races == 1) "Lauf" else "Läufe"}")
        if (members > 0) append(", $members ${if (members == 1) "Mitglied" else "Mitglieder"}")
        append(if (hasLogo) ", mit Logo" else ", ohne Logo")
    }
}

class BackupException(msg: String) : Exception(msg)

fun BackupData.summary(): BackupSummary {
    val regs = regattas.filter { !it.deleted }
    val regIds = regs.map { it.id }.toSet()
    return BackupSummary(
        createdAt = createdAt,
        appVersion = appVersion,
        regattas = regs.size,
        years = regs.mapNotNull { it.date.trim().take(4).toIntOrNull() }.distinct().sorted(),
        boats = boats.count { !it.deleted && it.regattaId in regIds },
        races = races.count { !it.deleted && it.regattaId in regIds },
        hasLogo = logoPng != null,
        members = members.count { !it.deleted }
    )
}

/** Dateiname, z. B. "Vereinsregatta_Sicherung_2026-11-28_2041.json". */
fun backupFileName(createdAt: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    "Vereinsregatta_Sicherung_" +
        DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm").withZone(zone).format(Instant.ofEpochMilli(createdAt)) + ".json"

/** Datum/Uhrzeit für die Anzeige, z. B. "28.11.2026 20:41". */
fun formatBackupTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(zone).format(Instant.ofEpochMilli(millis))

// ---------- Schreiben ----------

fun encodeBackup(d: BackupData): String = encodeData(BACKUP_FORMAT, d)

/** Gemeinsames Format für Sicherung und Weitergabe (backup/Transfer.kt); extra = zusätzliche Kopffelder. */
internal fun encodeData(format: String, d: BackupData, extra: Map<String, Any?> = emptyMap()): String = Json.write(
    linkedMapOf<String, Any?>(
        "format" to format,
        "formatVersion" to BACKUP_FORMAT_VERSION,
        "dbVersion" to d.dbVersion,
        "appVersion" to d.appVersion,
        "createdAt" to d.createdAt
    ).apply { putAll(extra) }.apply { put("tables", linkedMapOf(
            "Regatta" to d.regattas.map { it.toMap() },
            "Boat" to d.boats.map { it.toMap() },
            "Race" to d.races.map { it.toMap() },
            "RaceResult" to d.results.map { it.toMap() },
            "FinishStamp" to d.stamps.map { it.toMap() },
            "ChampionshipSettings" to d.championshipSettings.map { it.toMap() },
            "BoatClass" to d.boatClasses.map { it.toMap() },
            "Member" to d.members.map { it.toMap() },
            "BriefingTemplateItem" to d.briefingTemplate.map { it.toMap() },
            "BriefingItem" to d.briefingItems.map { it.toMap() }
        ))
        put("logoPng", d.logoPng?.let { Base64.getEncoder().encodeToString(it) })
    }
)

private fun Regatta.toMap() = linkedMapOf(
    "id" to id, "name" to name, "date" to date,
    "discardEnabled" to discardEnabled, "discardMinRaces" to discardMinRaces, "discardCount" to discardCount,
    "inChampionship" to inChampionship, "raceOfficer" to raceOfficer,
    "staggeredStart" to staggeredStart,
    "deleted" to deleted, "updatedAt" to updatedAt
)

private fun Boat.toMap() = linkedMapOf(
    "id" to id, "regattaId" to regattaId, "helmName" to helmName, "crewName" to crewName,
    "boatType" to boatType, "yardstick" to yardstick, "startEarlier" to startEarlier,
    "deleted" to deleted, "updatedAt" to updatedAt
)

private fun Race.toMap() = linkedMapOf(
    "id" to id, "regattaId" to regattaId, "number" to number,
    "pressedAtElapsed" to pressedAtElapsed, "pressedAtWall" to pressedAtWall,
    "prepSeconds" to prepSeconds, "closedAt" to closedAt, "demo" to demo, "manual" to manual,
    "startGroups" to startGroups, "startCount" to startCount,
    "deleted" to deleted, "updatedAt" to updatedAt
)

private fun RaceResult.toMap() = linkedMapOf(
    "id" to id, "raceId" to raceId, "boatId" to boatId, "status" to status,
    "finishMillis" to finishMillis, "adjustMillis" to adjustMillis, "note" to note,
    "deleted" to deleted, "updatedAt" to updatedAt
)

private fun FinishStamp.toMap() = linkedMapOf(
    "id" to id, "raceId" to raceId, "finishMillis" to finishMillis,
    "deleted" to deleted, "updatedAt" to updatedAt
)

private fun ChampionshipSettings.toMap() = linkedMapOf(
    "id" to id, "year" to year, "discardEnabled" to discardEnabled,
    "discardMinRegattas" to discardMinRegattas, "discardCount" to discardCount, "guestKeys" to guestKeys,
    "deleted" to deleted, "updatedAt" to updatedAt
)

private fun BoatClass.toMap() = linkedMapOf(
    "id" to id, "year" to year, "name" to name, "yardstick" to yardstick,
    "deleted" to deleted, "updatedAt" to updatedAt
)

private fun Member.toMap() = linkedMapOf(
    "id" to id, "name" to name, "boatType" to boatType,
    "deleted" to deleted, "updatedAt" to updatedAt
)

private fun BriefingTemplateItem.toMap() = linkedMapOf(
    "id" to id, "position" to position, "title" to title, "hint" to hint,
    "withValue" to withValue, "deleted" to deleted, "updatedAt" to updatedAt
)

private fun BriefingItem.toMap() = linkedMapOf(
    "id" to id, "regattaId" to regattaId, "position" to position, "title" to title, "hint" to hint,
    "withValue" to withValue, "checked" to checked, "value" to value, "checkedAt" to checkedAt,
    "deleted" to deleted, "updatedAt" to updatedAt
)

// ---------- Lesen ----------

/**
 * Liest eine Sicherungsdatei. Fehlende Felder (Sicherung einer älteren Version) bekommen
 * die Standardwerte der Datenbank. Wirft BackupException mit verständlicher Meldung.
 */
fun decodeBackup(text: String): BackupData =
    decodeData(text, BACKUP_FORMAT, "Sicherungsdatei", "Sicherung").first

/**
 * Liest Sicherung oder Weitergabe. kind = "Sicherungsdatei" bzw. "Weitergabe" (für Meldungen).
 * Ergebnis: Daten und der Kopf (für zusätzliche Felder).
 */
internal fun decodeData(text: String, format: String, kind: String, label: String): Pair<BackupData, Map<*, *>> {
    val parsed: Any? = try {
        Json.parse(text.removePrefix("\ufeff"))
    } catch (e: Json.ParseException) {
        throw BackupException("Die Datei ist keine gültige $kind (${e.message}).")
    }
    val root = parsed as? Map<*, *> ?: throw BackupException("Die Datei ist keine $kind von Vereinsregatta.")

    if (root["format"] != format) throw BackupException("Die Datei ist keine $kind von Vereinsregatta.")
    val o = Obj(root, label)
    val formatVersion = o.int("formatVersion", 1)
    val dbVersion = o.int("dbVersion", 1)
    if (formatVersion > BACKUP_FORMAT_VERSION || dbVersion > DB_VERSION) {
        throw BackupException(
            "Die $label stammt von einer neueren App-Version (v${o.str("appVersion", "?")}). " +
                "Bitte zuerst die App aktualisieren."
        )
    }
    val tables = root["tables"] as? Map<*, *> ?: throw BackupException("Die $label enthält keine Daten.")
    fun rows(name: String): List<Obj> {
        val l = tables[name] ?: return emptyList()
        if (l !is List<*>) throw BackupException("Tabelle $name ist beschädigt.")
        return l.mapIndexed { i, r -> Obj(r as? Map<*, *> ?: throw BackupException("Tabelle $name, Eintrag ${i + 1} ist beschädigt."), "$name ${i + 1}") }
    }

    val now = System.currentTimeMillis()
    val logo = (root["logoPng"] as? String)?.let {
        try { Base64.getDecoder().decode(it) } catch (e: IllegalArgumentException) { throw BackupException("Das Logo in der Sicherung ist beschädigt.") }
    }
    return Pair(BackupData(
        dbVersion = dbVersion,
        appVersion = o.str("appVersion", "?"),
        createdAt = o.long("createdAt", 0L),
        regattas = rows("Regatta").map {
            Regatta(
                it.id(), it.str("name", ""), it.str("date", ""),
                discardEnabled = it.bool("discardEnabled", false),
                discardMinRaces = it.int("discardMinRaces", 4),
                discardCount = it.int("discardCount", 1),
                inChampionship = it.bool("inChampionship", true),
                raceOfficer = it.str("raceOfficer", ""),
                staggeredStart = it.bool("staggeredStart", false),
                deleted = it.bool("deleted", false),
                updatedAt = it.long("updatedAt", now)
            )
        },
        boats = rows("Boat").map {
            Boat(
                it.id(), it.req("regattaId"), it.str("helmName", ""), it.str("crewName", ""),
                it.str("boatType", ""), it.double("yardstick", 100.0),
                startEarlier = it.int("startEarlier", 0),
                deleted = it.bool("deleted", false), updatedAt = it.long("updatedAt", now)
            )
        },
        races = rows("Race").map {
            Race(
                it.id(), it.req("regattaId"), it.int("number", 1),
                pressedAtElapsed = it.longOrNull("pressedAtElapsed"),
                pressedAtWall = it.longOrNull("pressedAtWall"),
                prepSeconds = it.int("prepSeconds", 360),
                closedAt = it.longOrNull("closedAt"),
                demo = it.bool("demo", false),
                manual = it.bool("manual", false),
                startGroups = it.str("startGroups", ""),
                startCount = it.int("startCount", 1),
                deleted = it.bool("deleted", false),
                updatedAt = it.long("updatedAt", now)
            )
        },
        results = rows("RaceResult").map {
            RaceResult(
                it.id(), it.req("raceId"), it.req("boatId"), it.str("status", "DNC"),
                finishMillis = it.longOrNull("finishMillis"),
                adjustMillis = it.long("adjustMillis", 0L),
                note = it.str("note", ""),
                deleted = it.bool("deleted", false),
                updatedAt = it.long("updatedAt", now)
            )
        },
        stamps = rows("FinishStamp").map {
            FinishStamp(
                it.id(), it.req("raceId"), it.long("finishMillis", 0L),
                deleted = it.bool("deleted", false), updatedAt = it.long("updatedAt", now)
            )
        },
        championshipSettings = rows("ChampionshipSettings").map {
            ChampionshipSettings(
                it.id(), it.int("year", 0),
                discardEnabled = it.bool("discardEnabled", false),
                discardMinRegattas = it.int("discardMinRegattas", 4),
                discardCount = it.int("discardCount", 1),
                guestKeys = it.str("guestKeys", ""),
                deleted = it.bool("deleted", false),
                updatedAt = it.long("updatedAt", now)
            )
        },
        boatClasses = rows("BoatClass").map {
            BoatClass(
                it.id(), it.int("year", 0), it.str("name", ""), it.double("yardstick", 100.0),
                deleted = it.bool("deleted", false), updatedAt = it.long("updatedAt", now)
            )
        },
        logoPng = logo,
        members = rows("Member").map {
            Member(
                it.id(), it.str("name", ""), it.str("boatType", ""),
                deleted = it.bool("deleted", false), updatedAt = it.long("updatedAt", now)
            )
        },
        briefingTemplate = rows("BriefingTemplateItem").map {
            BriefingTemplateItem(
                it.id(), it.int("position", 0), it.str("title", ""), it.str("hint", ""),
                withValue = it.bool("withValue", false),
                deleted = it.bool("deleted", false), updatedAt = it.long("updatedAt", now)
            )
        },
        briefingItems = rows("BriefingItem").map {
            BriefingItem(
                it.id(), it.req("regattaId"), it.int("position", 0), it.str("title", ""), it.str("hint", ""),
                withValue = it.bool("withValue", false), checked = it.bool("checked", false),
                value = it.str("value", ""), checkedAt = it.longOrNull("checkedAt"),
                deleted = it.bool("deleted", false), updatedAt = it.long("updatedAt", now)
            )
        }
    ), root)
}

/** Feldzugriff mit Standardwerten und klaren Fehlermeldungen. */
private class Obj(val m: Map<*, *>, val where: String) {
    private fun bad(k: String): Nothing = throw BackupException("$where: Feld \"$k\" ist ungültig.")

    fun req(k: String): String = (m[k] as? String)?.takeIf { it.isNotEmpty() }
        ?: throw BackupException("$where: Feld \"$k\" fehlt.")
    fun id(): String = req("id")

    fun str(k: String, def: String): String = when (val v = m[k]) {
        null -> def
        is String -> v
        else -> bad(k)
    }
    fun longOrNull(k: String): Long? = when (val v = m[k]) {
        null -> null
        is Long -> v
        is Double -> if (v % 1.0 == 0.0) v.toLong() else bad(k)
        else -> bad(k)
    }
    fun long(k: String, def: Long): Long = longOrNull(k) ?: def
    fun int(k: String, def: Int): Int = longOrNull(k)?.let {
        if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else bad(k)
    } ?: def
    fun double(k: String, def: Double): Double = when (val v = m[k]) {
        null -> def
        is Long -> v.toDouble()
        is Double -> v
        else -> bad(k)
    }
    fun bool(k: String, def: Boolean): Boolean = when (val v = m[k]) {
        null -> def
        is Boolean -> v
        else -> bad(k)
    }
}
