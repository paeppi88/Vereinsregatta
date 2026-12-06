package de.regatta.boats

import de.regatta.data.Boat
import de.regatta.data.BoatClass
import java.util.Locale

/**
 * Startliste beim allerersten Programmstart (leere Datenbank).
 * Quelle: DSV-Yardstickzahlen 2025 (https://www.dsv.org/segeln/seeregatten/yardstickzahlen/).
 * Varianten laut DSV: Finn = Carbonmast, Ixylon = Touren, Aquila Kiel = Hubkiel/Kiel,
 * Condor55 alt/neu = Condor 5.5 bis/ab Bj. 81, Kielzugvogel = Zugvogel Kiel bis 1978.
 * Danach pflegt der Verein seine Liste je Jahr in der App (Revier-/Vereinsliste hat laut DSV
 * Vorrang); neue Jahre kopieren das Vorjahr, diese Liste wird dann nicht mehr verwendet.
 */
val DEFAULT_BOAT_CLASSES: List<Pair<String, Double>> = listOf(
    "Snipe" to 110.0,
    "Finn" to 110.0,
    "Ixylon" to 114.0,
    "Aquila Kiel" to 111.0,
    "Aquila Schwert" to 107.0,
    "Windy" to 102.0,
    "Fighter" to 108.0,
    "Fam" to 121.0,
    "Condor55 alt (bis Bj 81)" to 118.0,
    "Condor55 neu (ab Bj 81)" to 116.0,
    "Kielzugvogel" to 108.0,
    "Astron Jolle" to 130.0,
    "Laser Pico" to 136.0,
    "Laser Vago" to 106.0
)

/** Vergleichsschlüssel für Namen: ohne Groß-/Kleinschreibung und doppelte Leerzeichen. */
fun nameKey(s: String): String = s.trim().replace(Regex("\\s+"), " ").lowercase(Locale.GERMAN)

/** Name aufräumen: Leerzeichen am Rand weg, mehrere Leerzeichen zu einem. */
fun cleanName(s: String): String = s.trim().replace(Regex("\\s+"), " ")

// ---------- Bootsklassen je Jahr ----------

/**
 * Aus welchem Jahr die Liste kopiert wird, wenn ein Jahr noch keine hat:
 * das letzte Jahr davor, sonst das erste danach, sonst keines (Standardliste).
 */
fun templateYear(year: Int, existingYears: Collection<Int>): Int? =
    existingYears.filter { it < year }.maxOrNull() ?: existingYears.filter { it > year }.minOrNull()

fun findClass(classes: List<BoatClass>, name: String): BoatClass? {
    val k = nameKey(name)
    if (k.isEmpty()) return null
    return classes.firstOrNull { nameKey(it.name) == k }
}

/** Klassen passend zur Eingabe: leer = alle; sonst Treffer am Anfang zuerst, dann enthaltene. */
fun matchingClasses(classes: List<BoatClass>, text: String): List<BoatClass> {
    val k = nameKey(text)
    val sorted = classes.sortedBy { nameKey(it.name) }
    if (k.isEmpty()) return sorted
    val starts = sorted.filter { nameKey(it.name).startsWith(k) }
    val contains = sorted.filter { !nameKey(it.name).startsWith(k) && nameKey(it.name).contains(k) }
    return starts + contains
}

/**
 * Meldungen eines Jahres, die nach dem Ändern/Anlegen einer Klasse angepasst werden müssen:
 * Bootstyp gleich altem oder neuem Klassennamen, und Name oder Yardstick weicht ab.
 * Gibt die geänderten Meldungen zurück (noch nicht gespeichert).
 */
fun boatsToUpdate(boatsOfYear: List<Boat>, oldName: String?, newName: String, yardstick: Double): List<Boat> {
    val keys = setOfNotNull(oldName?.let(::nameKey), nameKey(newName))
    return boatsOfYear
        .filter { nameKey(it.boatType) in keys }
        .filter { it.boatType != newName || it.yardstick != yardstick }
        .map { it.copy(boatType = newName, yardstick = yardstick) }
}

// ---------- Vorschläge aus früheren Meldungen ----------

/** Eine frühere Meldung mit dem Datum ihrer Regatta (zum Sortieren: Neueste zuerst). */
data class PastBoat(val boat: Boat, val regattaDate: String)

internal val newestFirst = compareByDescending<PastBoat> { it.regattaDate }.thenByDescending { it.boat.updatedAt }

/** Gruppiert nach Schlüssel, nimmt je Gruppe den neuesten Eintrag, Neueste zuerst. */
internal fun newestPerKey(history: List<PastBoat>, key: (PastBoat) -> String): List<PastBoat> =
    history.filter { key(it).isNotEmpty() }
        .sortedWith(newestFirst)
        .distinctBy(key)

/** Wer ist diese Bootsklasse schon gesegelt? Neueste zuerst; exclude = Namensschlüssel. */
fun helmsForType(history: List<PastBoat>, type: String, exclude: Set<String> = emptySet()): List<String> {
    val t = nameKey(type)
    if (t.isEmpty()) return emptyList()
    return newestPerKey(history.filter { nameKey(it.boat.boatType) == t }) { nameKey(it.boat.helmName) }
        .filter { nameKey(it.boat.helmName) !in exclude }
        .map { cleanName(it.boat.helmName) }
}

/** Welche Bootsklassen ist dieser Steuermann schon gesegelt? Neueste zuerst. */
fun typesForHelm(history: List<PastBoat>, helm: String): List<String> {
    val h = nameKey(helm)
    if (h.isEmpty()) return emptyList()
    return newestPerKey(history.filter { nameKey(it.boat.helmName) == h }) { nameKey(it.boat.boatType) }
        .map { cleanName(it.boat.boatType) }
}

/** Frühere Vorschoter dieses Steuermanns (bevorzugt auf dieser Bootsklasse), Neueste zuerst. */
fun crewsForHelm(history: List<PastBoat>, helm: String, type: String = ""): List<String> {
    val h = nameKey(helm)
    if (h.isEmpty()) return emptyList()
    val t = nameKey(type)
    val own = history.filter { nameKey(it.boat.helmName) == h }
    val sameType = own.filter { t.isNotEmpty() && nameKey(it.boat.boatType) == t }
    return (newestPerKey(sameType) { nameKey(it.boat.crewName) } + newestPerKey(own) { nameKey(it.boat.crewName) })
        .distinctBy { nameKey(it.boat.crewName) }
        .map { cleanName(it.boat.crewName) }
}

/**
 * Steuerleute passend zur Eingabe (mind. 1 Zeichen): Namensanfang oder Wortanfang zuerst,
 * dann enthalten; innerhalb Neueste zuerst. Exakter Treffer wird nicht vorgeschlagen.
 */
fun matchingHelms(history: List<PastBoat>, text: String, exclude: Set<String> = emptySet()): List<String> {
    val k = nameKey(text)
    if (k.isEmpty()) return emptyList()
    val all = newestPerKey(history) { nameKey(it.boat.helmName) }
        .map { cleanName(it.boat.helmName) }
        .filter { nameKey(it) != k && nameKey(it) !in exclude }
    val words = all.filter { n -> nameKey(n).split(" ").any { it.startsWith(k) } }
    val contains = all.filter { it !in words && nameKey(it).contains(k) }
    return words + contains
}

/** Yardstick der neuesten früheren Meldung dieser Bootsklasse (falls nicht in der Liste). */
fun lastYardstick(history: List<PastBoat>, type: String): Double? {
    val t = nameKey(type)
    return history.filter { nameKey(it.boat.boatType) == t }.sortedWith(newestFirst).firstOrNull()?.boat?.yardstick
}

/** true, wenn der Name genau einem früheren Steuermann entspricht. */
fun isKnownHelm(history: List<PastBoat>, name: String): Boolean {
    val k = nameKey(name)
    return k.isNotEmpty() && history.any { nameKey(it.boat.helmName) == k }
}
