package de.regatta.update

import de.regatta.backup.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdatesTest {

    private val text = """
        # Änderungen

        ## 0.18.2
        - Update-Prüfung
          mit zweiter Zeile
        - Changelog

        ## 0.18.1
        - Hauptschalter

        ## 0.18
        - Besprechung

        ## 0.17
        - Mitglieder
    """.trimIndent()

    @Test
    fun parse() {
        val e = parseChangelog(text)
        assertEquals(listOf("0.18.2", "0.18.1", "0.18", "0.17"), e.map { it.version })
        assertEquals(listOf("Update-Prüfung mit zweiter Zeile", "Changelog"), e[0].items)
        assertEquals(listOf("Mitglieder"), e[3].items)
    }

    @Test
    fun versions() {
        assertTrue(isNewer("v0.18.2", "0.18.1"))
        assertTrue(isNewer("0.19", "0.18.9"))
        assertTrue(isNewer("1.0", "0.99"))
        assertTrue(isNewer("0.18.10", "0.18.9"))   // Zahlen, nicht Text
        assertFalse(isNewer("0.18", "0.18.0"))
        assertFalse(isNewer("v0.18.1", "0.18.1"))
        assertFalse(isNewer("0.17", "0.18"))
        assertEquals(0, compareVersions("0.18", "0.18.0"))
    }

    @Test
    fun changelogAfterUpdate() {
        val e = parseChangelog(text)
        // von 0.18 auf 0.18.2: beide neuen Versionen, neueste zuerst
        assertEquals(listOf("0.18.2", "0.18.1"), changelogToShow(e, "0.18", "0.18.2").map { it.version })
        // noch nie gesehen: nur die aktuelle
        assertEquals(listOf("0.18.2"), changelogToShow(e, null, "0.18.2").map { it.version })
        // schon gesehen: nichts
        assertTrue(changelogToShow(e, "0.18.2", "0.18.2").isEmpty())
        // Einträge neuer als die installierte Version werden nie gezeigt
        assertEquals(listOf("0.18.1"), changelogToShow(e, "0.18", "0.18.1").map { it.version })
    }

    @Test
    fun githubAnswer() {
        val json = Json.parse("""{"tag_name":"v0.19","name":"Vereinsregatta 0.19","draft":false,"prerelease":false,"body":"- Neu\n- Besser"}""")
        assertEquals(LatestRelease("0.19", "- Neu\n- Besser"), latestFromGitHub(json))
        assertNull(latestFromGitHub(Json.parse("""{"message":"Not Found"}""")))
        assertNull(latestFromGitHub(Json.parse("""{"tag_name":"v0.20","prerelease":true}""")))
        assertNull(latestFromGitHub(null))
    }

    @Test
    fun oncePerDay() {
        val h = 60 * 60 * 1000L
        assertTrue(updateCheckDue(0L, 100 * h))
        assertFalse(updateCheckDue(100 * h, 110 * h))
        assertTrue(updateCheckDue(100 * h, 120 * h))
        assertTrue(updateCheckDue(100 * h, 90 * h))   // Uhr zurückgestellt
    }

    @Test
    fun bundledChangelogStartsWithCurrentVersion() {
        val f = java.io.File("src/main/assets/CHANGELOG.md").takeIf { it.exists() }
            ?: java.io.File("app/src/main/assets/CHANGELOG.md")
        val e = parseChangelog(f.readText())
        val gradle = (java.io.File("app/build.gradle.kts").takeIf { it.exists() } ?: java.io.File("build.gradle.kts")).readText()
        val versionName = Regex("versionName = \"([^\"]+)\"").find(gradle)!!.groupValues[1]
        assertEquals(versionName, e.first().version, "CHANGELOG.md braucht einen Abschnitt für die neue Version")
        assertTrue(e.all { it.items.isNotEmpty() })
    }
}
