package de.regatta.update

/*
 * Changelog und Update-Prüfung: reine Logik, ohne Android, getestet.
 * Das Changelog liegt als assets/CHANGELOG.md in der App ("## <Version>", darunter "- Punkt").
 */

data class ChangelogEntry(val version: String, val items: List<String>)

/** Liest das Changelog: Abschnitte "## 0.18", Punkte "- ...", Folgezeilen gehören zum Punkt davor. */
fun parseChangelog(text: String): List<ChangelogEntry> {
    val out = mutableListOf<ChangelogEntry>()
    var version: String? = null
    val items = mutableListOf<String>()
    fun flush() {
        version?.let { out += ChangelogEntry(it, items.toList()) }
        items.clear()
    }
    for (raw in text.lines()) {
        val line = raw.trim()
        when {
            line.startsWith("## ") -> { flush(); version = line.removePrefix("## ").trim() }
            version == null || line.isEmpty() || line.startsWith("# ") -> Unit
            line.startsWith("- ") -> items += line.removePrefix("- ").trim()
            items.isNotEmpty() -> items[items.size - 1] = items.last() + " " + line
            else -> items += line
        }
    }
    flush()
    return out
}

/** "v0.18.2" oder "0.18.2" -> [0, 18, 2]; Unlesbares zählt als 0. */
private fun parts(v: String): List<Int> =
    v.trim().removePrefix("v").removePrefix("V").split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

/** < 0: a ist älter, 0: gleich, > 0: a ist neuer. 0.18 == 0.18.0. */
fun compareVersions(a: String, b: String): Int {
    val x = parts(a); val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
        if (c != 0) return c
    }
    return 0
}

fun isNewer(candidate: String, current: String): Boolean = compareVersions(candidate, current) > 0

/**
 * Was nach einem Update gezeigt wird: alle Versionen nach der zuletzt gesehenen bis zur aktuellen
 * (neueste zuerst). Noch nie gesehen (Neuinstallation oder erstes Update mit dieser Funktion):
 * nur die aktuelle Version. Gleiche Version: nichts.
 */
fun changelogToShow(entries: List<ChangelogEntry>, lastSeen: String?, current: String): List<ChangelogEntry> {
    val upToCurrent = entries.filter { compareVersions(it.version, current) <= 0 }
    val shown = if (lastSeen == null) upToCurrent.filter { compareVersions(it.version, current) == 0 }
    else upToCurrent.filter { isNewer(it.version, lastSeen) }
    return shown.sortedWith { a, b -> compareVersions(b.version, a.version) }
}

/** Ergebnis der Abfrage bei GitHub (neueste Veröffentlichung). */
data class LatestRelease(val version: String, val notes: String)

/** Liest die Antwort von api.github.com/repos/.../releases/latest (schon als Map geparst). */
fun latestFromGitHub(json: Any?): LatestRelease? {
    val m = json as? Map<*, *> ?: return null
    val tag = (m["tag_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (m["draft"] == true || m["prerelease"] == true) return null
    return LatestRelease(tag.removePrefix("v"), (m["body"] as? String)?.trim() ?: "")
}

/** Höchstens einmal am Tag automatisch nachsehen (Uhr zurückgestellt: neu prüfen). */
fun updateCheckDue(lastCheck: Long, now: Long, intervalMs: Long = 20 * 60 * 60 * 1000L): Boolean =
    lastCheck <= 0L || now < lastCheck || now - lastCheck >= intervalMs
