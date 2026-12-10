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
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupTest {

    private fun sample(
        logo: ByteArray? = byteArrayOf(1, 2, 3, -1),
        members: List<Member> = emptyList(),
        briefingTemplate: List<BriefingTemplateItem> = emptyList(),
        briefingItems: List<BriefingItem> = emptyList()
    ) = BackupData(
        dbVersion = DB_VERSION,
        appVersion = "0.13",
        createdAt = 1_764_358_860_000L,
        regattas = listOf(
            Regatta("r1", "Herbstpokal \"Süd\"", "2025-09-19", discardEnabled = true, raceOfficer = "Mike / Werner", staggeredStart = true, updatedAt = 5L),
            Regatta("r2", "Gelöschte", "2026-05-01", deleted = true, updatedAt = 6L)
        ),
        boats = listOf(
            Boat("b1", "r1", "Anna Meyer", "Jonas\nMeyer", "Snipe", 110.0, startEarlier = 2, updatedAt = 7L),
            Boat("b2", "r1", "Bernd Huber", "", "Aquila Kiel", 111.5, deleted = true, updatedAt = 8L),
            Boat("b3", "r2", "Carla", "", "Finn", 110.0, updatedAt = 9L)
        ),
        races = listOf(
            Race("ra1", "r1", 1, pressedAtElapsed = 123L, pressedAtWall = 456L, closedAt = 789L, startGroups = "b1=2;b2=0", startCount = 3, updatedAt = 10L),
            Race("ra2", "r1", 2, manual = true, closedAt = 1L, prepSeconds = 310, updatedAt = 11L)
        ),
        results = listOf(
            RaceResult("ra1:b1", "ra1", "b1", "FINISHED", 2_592_300L, 120_000L, "Frühstart \\ Einigung", updatedAt = 12L),
            RaceResult("ra1:b2", "ra1", "b2", "DNF", null, updatedAt = 13L)
        ),
        stamps = listOf(FinishStamp("s1", "ra1", 3_000_100L, deleted = true, updatedAt = 14L)),
        championshipSettings = listOf(ChampionshipSettings("c1", 2025, true, 3, 1, "gast eins\ngast zwei", updatedAt = 15L)),
        boatClasses = listOf(BoatClass("k1", 2025, "Snipe", 110.0, updatedAt = 16L)),
        logoPng = logo,
        members = members,
        briefingTemplate = briefingTemplate,
        briefingItems = briefingItems
    )

    @Test
    fun roundTripKeepsEverythingIncludingDeleted() {
        val d = sample()
        val back = decodeBackup(encodeBackup(d))
        assertEquals(d.regattas, back.regattas)
        assertEquals(d.boats, back.boats)
        assertEquals(d.races, back.races)
        assertEquals(d.results, back.results)
        assertEquals(d.stamps, back.stamps)
        assertEquals(d.championshipSettings, back.championshipSettings)
        assertEquals(d.boatClasses, back.boatClasses)
        assertEquals(d.logoPng!!.toList(), back.logoPng!!.toList())
        assertEquals("0.13", back.appVersion)
        assertEquals(d.createdAt, back.createdAt)
    }

    @Test
    fun membersRoundTripAndSummary() {
        val m = listOf(
            Member("m1", "Anna Meyer", "Snipe", updatedAt = 20L),
            Member("m2", "Jonas \"Jo\" Meyer", "", updatedAt = 21L),
            Member("m3", "Ausgetreten", "Finn", deleted = true, updatedAt = 22L)
        )
        val back = decodeBackup(encodeBackup(sample(members = m)))
        assertEquals(m, back.members)
        assertEquals("1 Regatta (2025), 1 Meldung, 2 Läufe, 2 Mitglieder, mit Logo", back.summary().text())
    }

    @Test
    fun briefingRoundTrip() {
        val tpl = listOf(BriefingTemplateItem("t1", 0, "Kurs / Bahn", "Hinweis \"mit\" Zeichen\nund Zeile", withValue = true, updatedAt = 30L))
        val items = listOf(
            BriefingItem("b1", "r1", 0, "Kurs / Bahn", "H", true, true, "Dreieck, 2 Runden", 1234L, updatedAt = 31L),
            BriefingItem("b2", "r1", 1, "Schwimmwesten", "", false, false, "", null, deleted = true, updatedAt = 32L)
        )
        val back = decodeBackup(encodeBackup(sample(briefingTemplate = tpl, briefingItems = items)))
        assertEquals(tpl, back.briefingTemplate)
        assertEquals(items, back.briefingItems)
        val a = sample(briefingItems = items)
        val b = sample(briefingItems = listOf(items[0].copy(checked = false, checkedAt = null, updatedAt = 40L), items[1]))
        assertTrue(backupFingerprint(a) != backupFingerprint(b))
    }

    @Test
    fun memberChangeChangesFingerprint() {
        val a = sample(members = listOf(Member("m1", "Anna Meyer", "Snipe", updatedAt = 20L)))
        val b = sample(members = listOf(Member("m1", "Anna Meyer", "Finn", updatedAt = 30L)))
        assertTrue(backupFingerprint(a) != backupFingerprint(b))
    }

    @Test
    fun withoutLogo() {
        val back = decodeBackup(encodeBackup(sample(logo = null)))
        assertNull(back.logoPng)
        assertTrue(back.summary().text().endsWith("ohne Logo"))
    }

    @Test
    fun summaryCountsOnlyVisibleData() {
        val s = sample().summary()
        assertEquals(1, s.regattas)        // r2 gelöscht
        assertEquals(listOf(2025), s.years)
        assertEquals(1, s.boats)           // b2 gelöscht, b3 gehört zur gelöschten Regatta
        assertEquals(2, s.races)
        assertEquals("1 Regatta (2025), 1 Meldung, 2 Läufe, mit Logo", s.text())
    }

    @Test
    fun olderBackupGetsDefaults() {
        // Sicherung ohne neuere Felder (manual, guestKeys, raceOfficer ...)
        val text = """
            {"format": "vereinsregatta-sicherung", "formatVersion": 1, "dbVersion": 10, "appVersion": "0.10",
             "createdAt": 1,
             "tables": {
               "Regatta": [{"id": "r1", "name": "Alt", "date": "2025-06-01"}],
               "Race": [{"id": "ra1", "regattaId": "r1", "number": 1, "closedAt": 5}],
               "ChampionshipSettings": [{"id": "c1", "year": 2025}],
               "Boat": [{"id": "b1", "regattaId": "r1", "helmName": "Anna", "boatType": "Snipe", "yardstick": 110}]
             }}
        """.trimIndent()
        val d = decodeBackup(text)
        assertEquals("", d.regattas.single().raceOfficer)
        assertEquals(true, d.regattas.single().inChampionship)
        assertEquals(false, d.races.single().manual)
        assertEquals(false, d.regattas.single().staggeredStart)
        assertEquals(0, d.boats.single().startEarlier)
        assertEquals("", d.races.single().startGroups)
        assertEquals(1, d.races.single().startCount)
        assertEquals(360, d.races.single().prepSeconds)
        assertEquals("", d.championshipSettings.single().guestKeys)
        assertEquals(110.0, d.boats.single().yardstick)
        assertTrue(d.results.isEmpty())
        assertTrue(d.members.isEmpty())
        assertTrue(d.briefingItems.isEmpty())
        assertNull(d.logoPng)
    }

    private fun error(text: String): String =
        try { decodeBackup(text); "kein Fehler" } catch (e: BackupException) { e.message ?: "" }

    @Test
    fun clearErrors() {
        assertTrue(error("hallo").startsWith("Die Datei ist keine gültige Sicherungsdatei"))
        assertEquals("Die Datei ist keine Sicherungsdatei von Vereinsregatta.", error("""{"a": 1}"""))
        assertEquals("Die Datei ist keine Sicherungsdatei von Vereinsregatta.", error("[1, 2]"))
        assertTrue(error("""{"format": "vereinsregatta-sicherung", "dbVersion": 999, "appVersion": "2.0", "tables": {}}""")
            .contains("neueren App-Version (v2.0)"))
        assertEquals(
            "Regatta 1: Feld \"id\" fehlt.",
            error("""{"format": "vereinsregatta-sicherung", "tables": {"Regatta": [{"name": "x"}]}}""")
        )
        assertEquals(
            "Boat 1: Feld \"yardstick\" ist ungültig.",
            error("""{"format": "vereinsregatta-sicherung", "tables": {"Boat": [{"id": "b", "regattaId": "r", "yardstick": "110"}]}}""")
        )
    }

    @Test
    fun fileNameAndTime() {
        val zone = ZoneId.of("Europe/Berlin")
        assertEquals("Vereinsregatta_Sicherung_2025-11-28_2041.json", backupFileName(1_764_358_860_000L, zone))
        assertEquals("28.11.2025 20:41", formatBackupTime(1_764_358_860_000L, zone))
    }

    @Test
    fun jsonBasics() {
        val v = Json.parse("""{"a": [1, -2.5, true, null, "x\"y\\zä\n"], "b": {}, "c": []}""") as Map<*, *>
        assertEquals(listOf(1L, -2.5, true, null, "x\"y\\zä\n"), v["a"])
        assertEquals(emptyMap<String, Any?>(), v["b"])
        assertEquals(emptyList<Any?>(), v["c"])
        val written = Json.write(mapOf("t" to "Tab\tund \u0001", "l" to listOf(1, 2), "n" to null))
        assertEquals(mapOf("t" to "Tab\tund \u0001", "l" to listOf(1L, 2L), "n" to null), Json.parse(written))
    }
}
