package de.regatta.backup

import de.regatta.data.Boat
import de.regatta.data.BoatClass
import de.regatta.data.BriefingItem
import de.regatta.data.FinishStamp
import de.regatta.data.Member
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TransferTest {

    private fun data(
        regattas: List<Regatta> = emptyList(), boats: List<Boat> = emptyList(), races: List<Race> = emptyList(),
        results: List<RaceResult> = emptyList(), stamps: List<FinishStamp> = emptyList(),
        classes: List<BoatClass> = emptyList(), members: List<Member> = emptyList(),
        briefing: List<BriefingItem> = emptyList()
    ) = BackupData(
        DB_VERSION, "0.20", 1_765_400_000_000L, regattas, boats, races, results, stamps,
        emptyList(), classes, byteArrayOf(9, 9), members = members, briefingItems = briefing
    )

    /** Dienstag auf Handy 2: Regatta mit 2 Booten, 1 Lauf, Ergebnisse. Dazu eine andere Regatta. */
    private fun phone2(): BackupData = data(
        regattas = listOf(
            Regatta("tue", "Dienstagsregatta", "2026-06-16", staggeredStart = true, updatedAt = 10),
            Regatta("other", "Andere", "2026-06-01", updatedAt = 5)
        ),
        boats = listOf(
            Boat("b1", "tue", "Anna Meyer", "", "Snipe", 110.0, updatedAt = 11),
            Boat("b2", "tue", "Paul Schmidt", "", "Finn", 110.0, startEarlier = 1, updatedAt = 12),
            Boat("bx", "tue", "Gelöscht", "", "Finn", 110.0, deleted = true, updatedAt = 13),
            Boat("o1", "other", "Fremd", "", "Finn", 110.0, updatedAt = 5)
        ),
        races = listOf(Race("r1", "tue", 1, pressedAtElapsed = 1, pressedAtWall = 2, closedAt = 3, updatedAt = 14)),
        results = listOf(
            RaceResult("r1:b1", "r1", "b1", "FINISHED", 1_800_000, updatedAt = 15),
            RaceResult("r1:b2", "r1", "b2", "FINISHED", 1_790_000, updatedAt = 16)
        ),
        briefing = listOf(BriefingItem("p1", "tue", 1, "Kurs", checked = true, updatedAt = 17)),
        members = listOf(Member("m1", "Anna Meyer", "Snipe"))
    )

    @Test
    fun regattaTransferContainsOnlyThatRegatta() {
        val t = regattaTransfer(phone2(), "tue", "0.20", 99)
        assertEquals(TransferKind.REGATTA, t.kind)
        assertEquals(listOf("tue"), t.data.regattas.map { it.id })
        assertEquals(setOf("b1", "b2", "bx"), t.data.boats.map { it.id }.toSet())   // gelöschte reisen mit
        assertEquals(2, t.data.results.size)
        assertTrue(t.data.members.isEmpty())
        assertEquals(null, t.data.logoPng)

        val back = decodeTransfer(encodeTransfer(t))
        assertEquals(TransferKind.REGATTA, back.kind)
        assertEquals("Dienstagsregatta", back.title)
        assertEquals(2026, back.year)
        assertEquals(t.data.boats, back.data.boats)
        assertEquals(t.data.races, back.data.races)
        assertEquals(t.data.results, back.data.results)
        assertEquals(t.data.briefingItems, back.data.briefingItems)
    }

    @Test
    fun backupIsNotATransfer() {
        val msg = try { decodeTransfer(encodeBackup(phone2())); "" } catch (e: BackupException) { e.message ?: "" }
        assertTrue(msg.contains("Sicherung"), msg)
        val msg2 = try { decodeBackup(encodeTransfer(regattaTransfer(phone2(), "tue", "0.20", 1))); "" } catch (e: BackupException) { e.message ?: "" }
        assertTrue(msg2.contains("keine Sicherungsdatei"), msg2)
    }

    @Test
    fun newRegattaIsImportedCompletely() {
        val t = regattaTransfer(phone2(), "tue", "0.20", 99)
        val mine = data(regattas = listOf(Regatta("mon", "Montag", "2026-06-15")))
        val plan = planRegattaImport(t, mine)
        assertTrue(plan.isNew)
        assertEquals(3, plan.boats.write.size)
        assertEquals(1, plan.races.write.size)
        assertEquals(2, plan.results.write.size)
        assertTrue(plan.summary().startsWith("Neue Regatta: Dienstagsregatta (2026-06-16)\n2 Meldungen, 1 Lauf (1 abgeschlossen)"), plan.summary())
    }

    @Test
    fun sameRegattaAgainChangesNothing() {
        val p2 = phone2()
        val t = regattaTransfer(p2, "tue", "0.20", 99)
        val plan = planRegattaImport(t, p2)
        assertFalse(plan.isNew)
        assertTrue(plan.nothingToDo)
        assertTrue(plan.summary().contains("neuesten Stand"))
    }

    @Test
    fun newerWinsOlderStays() {
        val p2 = phone2()
        // Auf meinem Handy: Ergebnis b1 später korrigiert (neuer), Ergebnis b2 älter als bei Person 2
        val mine = data(
            regattas = p2.regattas, boats = p2.boats, races = p2.races,
            results = listOf(
                RaceResult("r1:b1", "r1", "b1", "FINISHED", 1_805_000, 5_000, "Zuschlag", updatedAt = 50),
                RaceResult("r1:b2", "r1", "b2", "FINISHED", 1_700_000, updatedAt = 1)
            ),
            briefing = p2.briefingItems
        )
        val plan = planRegattaImport(regattaTransfer(p2, "tue", "0.20", 99), mine)
        assertEquals(listOf("r1:b2"), plan.results.write.map { it.id })
        assertEquals(1_790_000L, plan.results.write.single().finishMillis)
        assertEquals(1, plan.results.updated)
        assertTrue(plan.summary().contains("1 Ergebnis"), plan.summary())
    }

    @Test
    fun sameRaceNumberOnBothPhonesIsRenumbered() {
        val p2 = phone2().let {
            data(regattas = it.regattas, boats = it.boats,
                races = it.races + Race("r2other", "tue", 2, updatedAt = 30))
        }
        // Ich habe in derselben Regatta unabhängig auch einen Lauf 2 angelegt
        val mine = data(regattas = p2.regattas, boats = p2.boats, races = p2.races.take(1) + Race("r2mine", "tue", 2, updatedAt = 31))
        val plan = planRegattaImport(regattaTransfer(p2, "tue", "0.20", 99), mine)
        val r = plan.races.write.single()
        assertEquals("r2other", r.id)
        assertEquals(3, r.number)
        assertEquals(listOf(2 to 3), plan.renumbered)
        assertTrue(plan.summary().contains("Lauf 2 gibt es hier schon: wird als Lauf 3 übernommen."))
    }

    @Test
    fun deletedRegattaIsRestored() {
        val p2 = phone2()
        val mine = data(regattas = listOf(p2.regattas[0].copy(deleted = true, updatedAt = 500)))
        val plan = planRegattaImport(regattaTransfer(p2, "tue", "0.20", 99), mine)
        assertTrue(plan.isNew)
        assertEquals(false, plan.regattaRow!!.deleted)
        assertEquals(501L, plan.regattaRow!!.updatedAt)
    }

    @Test
    fun membersByName() {
        val incoming = listOf(
            Member("x1", "  anna  meyer ", "Snipe"), Member("x2", "Paul Schmidt", "Finn"),
            Member("x3", "Neu Mitglied", ""), Member("x4", "Gelöscht", "", deleted = true),
            Member("x5", "neu mitglied", "Finn")
        )
        val mine = listOf(Member("m1", "Anna Meyer", "Snipe"), Member("m2", "Paul Schmidt", "Fighter"))
        var n = 0
        val plan = planMemberImport(incoming, mine, 7) { "id${++n}" }
        assertEquals(listOf("Neu Mitglied"), plan.new.map { it.name })
        assertEquals("id1", plan.new.single().id)
        assertEquals(listOf("m2" to "Finn"), plan.changed.map { it.first.id to it.second })
        assertEquals(1, plan.unchanged)
        val t = decodeTransfer(encodeTransfer(membersTransfer(incoming, "0.20", 1)))
        assertEquals(TransferKind.MEMBERS, t.kind)
        assertEquals(4, t.data.members.size)
    }

    @Test
    fun classesByNameForOneYear() {
        val incoming = listOf(BoatClass("a", 2026, "Snipe", 110.0), BoatClass("b", 2026, "Finn", 112.0), BoatClass("c", 2026, "Pirat", 113.0))
        val mine = listOf(BoatClass("k1", 2026, "snipe", 110.0), BoatClass("k2", 2026, "Finn", 110.0), BoatClass("k3", 2025, "Pirat", 113.0))
        val plan = planClassImport(incoming, mine, 2026, 1) { "new" }
        assertEquals(listOf("Pirat"), plan.new.map { it.name })
        assertEquals(2026, plan.new.single().year)
        assertEquals(listOf("k2" to 112.0), plan.changed.map { it.first.id to it.second })
        assertTrue(plan.summary().contains("Finn 110 → 112"), plan.summary())
        val t = classesTransfer(incoming + BoatClass("d", 2025, "Alt", 100.0), 2026, "0.20", 1)
        assertEquals(3, decodeTransfer(encodeTransfer(t)).data.boatClasses.size)
    }

    @Test
    fun base45RoundTrip() {
        assertEquals("BB8", Base45.encode("AB".toByteArray()))          // Beispiel aus RFC 9285
        assertEquals("%69 VD92EX0", Base45.encode("Hello!!".toByteArray()))
        val rnd = Random(3)
        repeat(50) {
            val b = ByteArray(rnd.nextInt(0, 300)).also { rnd.nextBytes(it) }
            assertTrue(b.contentEquals(Base45.decode(Base45.encode(b))))
        }
    }

    @Test
    fun qrPartsInAnyOrder() {
        val text = encodeTransfer(regattaTransfer(bigRegatta(30, 5), "big", "0.20", 1))
        val bytes = packForQr(text)
        val parts = QrParts.split(bytes, "AB12", 700)
        assertTrue(parts.size >= 2, "Teile: ${parts.size}")
        assertTrue(parts.all { p -> p.all { it in "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:" } })
        val c = QrCollector()
        assertTrue(c.add("irgendwas") is QrCollector.Invalid)
        parts.reversed().dropLast(1).forEach { c.add(it); c.add(it) }   // doppelt gescannt schadet nicht
        val p = c.state as QrCollector.Progress
        assertEquals(parts.size - 1, p.have)
        assertEquals(listOf(1), c.missing())
        val done = c.add(parts.first()) as QrCollector.Complete
        val back = decodeTransfer(unpackFromQr(done.bytes))
        val orig = decodeTransfer(text)
        assertEquals(TransferKind.REGATTA, back.kind)
        assertEquals(orig.data.boats, back.data.boats)
        assertEquals(orig.data.races, back.data.races)
        assertEquals(orig.data.results, back.data.results)
        assertEquals(orig.data.briefingItems, back.data.briefingItems)
        assertEquals(orig.data.regattas, back.data.regattas)
    }

    @Test
    fun otherSessionStartsOver() {
        val c = QrCollector()
        c.add(QrParts.split(ByteArray(10) { 1 }, "AAAA", 5)[0])
        assertEquals(QrCollector.Progress(1, 2), c.state)
        c.add(QrParts.split(ByteArray(15) { 2 }, "BBBB", 5)[1])
        assertEquals(QrCollector.Progress(1, 3), c.state)
    }

    @Test
    fun typicalSizesFitInFewCodes() {
        fun codes(nb: Int, nr: Int): Int {
            val text = encodeTransfer(regattaTransfer(bigRegatta(nb, nr), "big", "0.20", 1))
            val packed = packForQr(text)
            println("$nb Boote/$nr Läufe: Datei ${text.length} B, komprimiert ${compress(text).size} B, gepackt ${packed.size} B")
            return QrParts.partCount(packed)
        }
        val small = codes(12, 3)
        val large = codes(30, 5)
        println("QR-Codes: 12 Boote/3 Läufe = $small, 30 Boote/5 Läufe = $large")
        assertTrue(small <= 3, "12 Boote: $small")
        assertTrue(large <= QrParts.MAX_PARTS, "30 Boote: $large")
    }

    private fun bigRegatta(nb: Int, nr: Int): BackupData {
        val rnd = Random(nb * 100 + nr)
        val first = listOf("Paul", "Anna", "Bernd", "Petra", "Michael", "Karl-Heinz", "Sabine", "Thomas", "Julia", "Stefan")
        val last = listOf("Schmidt", "Meyer", "Huber", "Wagner", "Lang", "Obermüller", "Koch", "Becker", "Hoffmann", "Wolf")
        val types = listOf("Snipe", "Finn", "Aquila Kiel", "Fighter", "Laser Vago", "Condor55 alt")
        fun nm() = first[rnd.nextInt(first.size)] + " " + last[rnd.nextInt(last.size)]
        fun uid() = UUID(rnd.nextLong(), rnd.nextLong()).toString()
        val boats = (1..nb).map { Boat(uid(), "big", nm(), nm(), types[rnd.nextInt(types.size)], 110.0, updatedAt = 1_765_400_000_000L + rnd.nextInt(100000)) }
        val races = (1..nr).map { Race(uid(), "big", it, 1, 1_765_400_000_000L, closedAt = 1_765_400_900_000L, updatedAt = 1_765_400_000_000L + it) }
        val results = races.flatMap { r -> boats.map { b -> RaceResult("${r.id}:${b.id}", r.id, b.id, "FINISHED", 1_500_000L + rnd.nextInt(2_000_000), updatedAt = 1_765_400_000_000L + rnd.nextInt(100000)) } }
        val briefing = (1..11).map { BriefingItem(uid(), "big", it, "Punkt $it der Besprechung", "Hinweis für Anfänger $it", checked = true, updatedAt = 1_765_400_000_000L) }
        return data(regattas = listOf(Regatta("big", "Herbstpokal", "2026-09-19", raceOfficer = "Mike")), boats = boats, races = races, results = results, briefing = briefing)
    }
}
