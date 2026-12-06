package de.regatta.boats

import de.regatta.data.Member

/*
 * Mitgliederliste: liefert nur Vorschläge beim Melden.
 * Ein Mitglied speichert bewusst KEINEN Yardstick, nur den Namen der Bootsklasse. Der Yardstick
 * kommt beim Melden aus der Liste des Regattajahres und wird in der Meldung gespeichert.
 * Wechselt ein Mitglied das Boot, betrifft das nur künftige Meldungen; frühere Meldungen,
 * Wertungen und die Meisterschaft bleiben unverändert.
 */

/** Sortierschlüssel: Nachname (letztes Wort) zuerst, dann der ganze Name. */
fun memberSortKey(name: String): String {
    val k = nameKey(name)
    return k.substringAfterLast(' ') + " " + k
}

fun sortMembers(members: List<Member>): List<Member> =
    members.filter { !it.deleted }.sortedBy { memberSortKey(it.name) }

/** Mitglied mit genau diesem Namen (ohne Groß-/Kleinschreibung und doppelte Leerzeichen). */
fun findMember(members: List<Member>, name: String): Member? {
    val k = nameKey(name)
    if (k.isEmpty()) return null
    return members.firstOrNull { !it.deleted && nameKey(it.name) == k }
}

/** Bootsklasse eines Mitglieds als Vorschlag, null = keins hinterlegt. */
fun memberBoat(members: List<Member>, name: String): String? =
    findMember(members, name)?.boatType?.let(::cleanName)?.takeIf { it.isNotEmpty() }

/**
 * Namen passend zur Eingabe (Reihenfolge bleibt): Wortanfang zuerst, dann enthalten.
 * Exakter Treffer und ausgeschlossene Namen (Schlüssel) werden nicht vorgeschlagen.
 */
fun matchingNames(names: List<String>, text: String, exclude: Set<String> = emptySet()): List<String> {
    val k = nameKey(text)
    if (k.isEmpty()) return emptyList()
    val all = names.map(::cleanName).filter { it.isNotEmpty() && nameKey(it) != k && nameKey(it) !in exclude }
        .distinctBy(::nameKey)
    val words = all.filter { n -> nameKey(n).split(" ").any { it.startsWith(k) } }
    val contains = all.filter { it !in words && nameKey(it).contains(k) }
    return words + contains
}

/** Steuermann beim Tippen: passende Mitglieder zuerst, dann frühere Steuerleute. */
fun helmSuggestions(
    members: List<Member>, history: List<PastBoat>, text: String, exclude: Set<String> = emptySet()
): List<String> =
    (matchingNames(sortMembers(members).map { it.name }, text, exclude) + matchingHelms(history, text, exclude))
        .distinctBy(::nameKey)

/**
 * Steuermann noch leer: Mitglieder mit dieser Bootsklasse, dann wer sie bisher gesegelt ist.
 * Ohne Bootsklasse: alle Mitglieder mit eigenem Boot.
 */
fun helmsWithoutInput(
    members: List<Member>, history: List<PastBoat>, type: String, exclude: Set<String> = emptySet()
): List<String> {
    val t = nameKey(type)
    val own = sortMembers(members)
        .filter { nameKey(it.name) !in exclude }
        .filter { if (t.isEmpty()) it.boatType.isNotBlank() else nameKey(it.boatType) == t }
        .map { cleanName(it.name) }
    return (own + helmsForType(history, type, exclude)).distinctBy(::nameKey)
}

/** Vorschoter beim Tippen: passende Mitglieder, dann frühere Vorschoter; nie der Steuermann selbst. */
fun crewSuggestions(members: List<Member>, history: List<PastBoat>, text: String, helm: String): List<String> {
    val exclude = setOfNotNull(nameKey(helm).takeIf { it.isNotEmpty() })
    val pastCrews = newestPerKey(history) { nameKey(it.boat.crewName) }.map { it.boat.crewName }
    return (matchingNames(sortMembers(members).map { it.name }, text, exclude) +
        matchingNames(pastCrews, text, exclude)).distinctBy(::nameKey)
}

/** Vorschlag für die Übernahme aus früheren Meldungen. */
data class MemberImport(val helms: List<Member>, val crews: List<Member>)

/**
 * Steuerleute (mit ihrer zuletzt gesegelten Bootsklasse) und Vorschoter (ohne Boot) aus früheren
 * Meldungen, die noch nicht in der Liste stehen. Schreibweise = die neueste Meldung.
 */
fun membersFromHistory(
    history: List<PastBoat>, existing: List<Member>, now: Long, newId: () -> String
): MemberImport {
    val known = existing.filter { !it.deleted }.map { nameKey(it.name) }.toSet()
    val helms = newestPerKey(history) { nameKey(it.boat.helmName) }
        .filter { nameKey(it.boat.helmName) !in known }
        .map { Member(newId(), cleanName(it.boat.helmName), cleanName(it.boat.boatType), updatedAt = now) }
    val helmKeys = helms.map { nameKey(it.name) }.toSet()
    val crews = newestPerKey(history) { nameKey(it.boat.crewName) }
        .filter { nameKey(it.boat.crewName) !in known && nameKey(it.boat.crewName) !in helmKeys }
        .map { Member(newId(), cleanName(it.boat.crewName), "", updatedAt = now) }
    return MemberImport(sortMembers(helms), sortMembers(crews))
}
