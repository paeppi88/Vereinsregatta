package de.regatta

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.regatta.data.AppDb
import de.regatta.boats.DEFAULT_BOAT_CLASSES
import de.regatta.boats.PastBoat
import de.regatta.boats.boatsToUpdate
import de.regatta.boats.cleanName
import de.regatta.boats.templateYear
import de.regatta.data.Boat
import de.regatta.data.BoatClass
import de.regatta.data.ChampionshipSettings
import de.regatta.data.FinishStamp
import de.regatta.data.BriefingItem
import de.regatta.data.BriefingTemplateItem
import de.regatta.data.Member
import de.regatta.briefing.briefingFromTemplate
import de.regatta.briefing.defaultTemplate
import de.regatta.briefing.moveTemplateItem
import de.regatta.briefing.nextPosition
import de.regatta.briefing.toggleChecked
import de.regatta.data.Race
import de.regatta.data.RaceResult
import de.regatta.data.Regatta
import de.regatta.scoring.Status
import de.regatta.timer.StartSequence
import de.regatta.timer.Stagger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.UUID

class RegattaViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = AppDb.get(app).dao()

    val regattas: Flow<List<Regatta>> = dao.regattas()

    fun boats(regattaId: String): Flow<List<Boat>> = dao.boats(regattaId)

    fun addRegatta(name: String, date: String, officer: String = "") = viewModelScope.launch {
        dao.upsertRegatta(Regatta(UUID.randomUUID().toString(), name, date, raceOfficer = officer))
        yearOf(date)?.let { ensureBoatClasses(it) }
    }

    fun updateRegatta(r: Regatta) = viewModelScope.launch {
        dao.upsertRegatta(r.copy(updatedAt = System.currentTimeMillis()))
        yearOf(r.date)?.let { ensureBoatClasses(it) }
    }

    private fun yearOf(date: String): Int? = date.trim().take(4).toIntOrNull()

    fun deleteRegatta(id: String) = viewModelScope.launch {
        dao.deleteRegatta(id, System.currentTimeMillis())
    }

    fun saveBoat(boat: Boat) = viewModelScope.launch {
        dao.upsertBoat(boat.copy(updatedAt = System.currentTimeMillis()))
    }

    fun deleteBoat(id: String) = viewModelScope.launch {
        dao.deleteBoat(id, System.currentTimeMillis())
    }

    fun races(regattaId: String): Flow<List<Race>> = dao.races(regattaId)

    fun race(id: String): Flow<Race?> = dao.race(id)

    fun addRace(regattaId: String) = viewModelScope.launch {
        val next = dao.maxRaceNumber(regattaId) + 1
        val prep = dao.lastPrepSeconds(regattaId) ?: StartSequence.DEFAULT_PREP_SECONDS
        // Wurde der vorige Lauf nachgetragen, wird auch der neue nachgetragen.
        val manual = (dao.lastRaceManual(regattaId) ?: 0) != 0
        dao.upsertRace(Race(UUID.randomUUID().toString(), regattaId, next, prepSeconds = prep, manual = manual))
    }

    /**
     * Nachtragen ein- oder ausschalten (nur vor dem Start). Beim Ausschalten werden
     * bereits eingetragene Ergebnisse verworfen, damit danach normal gestartet werden kann.
     */
    fun setManual(race: Race, manual: Boolean) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        if (!manual) {
            dao.deleteResultsOfRace(race.id, now)
            dao.deleteStampsOfRace(race.id, now)
        }
        dao.upsertRace(race.copy(manual = manual, demo = false, closedAt = null, updatedAt = now))
    }

    /** Löscht ein Ergebnis ohne Zeitmarke (beim Nachtragen). */
    fun deleteResult(result: RaceResult) = viewModelScope.launch {
        dao.deleteResult(result.id, System.currentTimeMillis())
    }

    /** Uhrstart vor dem Start: 5:00 bis 15:00 (siehe StartSequence). */
    fun setPrepSeconds(race: Race, seconds: Int) = viewModelScope.launch {
        val s = seconds.coerceIn(StartSequence.MIN_PREP_SECONDS, StartSequence.MAX_PREP_SECONDS)
        dao.upsertRace(race.copy(prepSeconds = s, updatedAt = System.currentTimeMillis()))
    }

    /** Demo-Countdown: 5 Minuten werden zu 50 Sekunden. Nur vor dem Start änderbar. */
    fun setDemo(race: Race, demo: Boolean) = viewModelScope.launch {
        dao.upsertRace(race.copy(demo = demo, updatedAt = System.currentTimeMillis()))
    }

    fun deleteRace(id: String) = viewModelScope.launch {
        dao.deleteRace(id, System.currentTimeMillis())
    }

    /**
     * Zeitstempel werden sofort beim Tippen genommen, nicht erst nach dem Speichern.
     * Beim versetzten Start wird die Einteilung festgehalten (spätere Änderungen an den
     * Meldungen ändern diesen Lauf nicht mehr).
     */
    fun startRace(race: Race, plan: Stagger.Plan) {
        val elapsed = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        viewModelScope.launch {
            dao.upsertRace(
                race.copy(
                    pressedAtElapsed = elapsed, pressedAtWall = wall,
                    startGroups = if (plan.staggered) Stagger.encode(plan.earlier) else race.startGroups,
                    startCount = plan.count,
                    updatedAt = wall
                )
            )
        }
    }

    // ---------- Versetzter Start ----------

    fun setStaggered(r: Regatta, on: Boolean) = updateRegatta(r.copy(staggeredStart = on))

    /** Festlegung der Meldung (gilt für alle Läufe, die noch nicht gestartet sind). */
    fun setBoatEarlier(boat: Boat, earlier: Int) =
        saveBoat(boat.copy(startEarlier = earlier.coerceIn(0, Stagger.MAX_EARLIER)))

    /**
     * Startgruppe eines Boots nur für diesen Lauf. Vor dem Start ist das eine Festlegung für den
     * Lauf. Nach dem Start (nur innerhalb der vorhandenen Starts) wird eine schon genommene Zeit
     * auf den neuen Start umgerechnet; liegt sie vor dem neuen Start, passiert nichts.
     */
    fun setRaceEarlier(race: Race, plan: Stagger.Plan, boatId: String, earlier: Int, result: RaceResult?) =
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (race.pressedAtElapsed == null) {
                val map = Stagger.decode(race.startGroups) + (boatId to earlier.coerceIn(0, Stagger.MAX_EARLIER))
                dao.upsertRace(race.copy(startGroups = Stagger.encode(map), updatedAt = now))
                return@launch
            }
            val e = earlier.coerceIn(0, plan.count - 1)
            val t = result?.finishMillis
            if (result != null && t != null && result.status == Status.FINISHED.name && !race.manual) {
                val oldOff = plan.offsetMs(boatId, race.demo)
                val newOff = Stagger.startIndex(e, plan.count) * Stagger.intervalMs(race.demo)
                val moved = Stagger.moveSailed(t, oldOff, newOff) ?: return@launch
                dao.upsertResult(result.copy(finishMillis = moved, updatedAt = now))
            }
            dao.upsertRace(race.copy(startGroups = Stagger.encode(plan.earlier + (boatId to e)), updatedAt = now))
        }

    /** Setzt die Startuhr zurück und verwirft dabei alle Zeiten dieses Laufs. */
    fun resetRace(race: Race) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        dao.deleteResultsOfRace(race.id, now)
        dao.deleteStampsOfRace(race.id, now)
        dao.upsertRace(race.copy(pressedAtElapsed = null, pressedAtWall = null, closedAt = null, updatedAt = now))
    }

    /**
     * Schließt den Lauf ab. Boote ohne Ergebnis bekommen den gewählten Status
     * (DNF = war am Start, kam nicht ins Ziel; DNC = war nicht am Start).
     */
    fun closeRace(race: Race, openBoatIds: List<String>, statusForOpen: Status) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        openBoatIds.forEach { boatId ->
            dao.upsertResult(RaceResult("${race.id}:$boatId", race.id, boatId, statusForOpen.name, null))
        }
        dao.upsertRace(race.copy(closedAt = now, updatedAt = now))
        // nach jedem abgeschlossenen Lauf automatisch sichern (falls ein Ordner gewählt ist)
        de.regatta.backup.AutoBackupStore.trigger(getApplication())
    }

    fun reopenRace(race: Race) = viewModelScope.launch {
        dao.upsertRace(race.copy(closedAt = null, updatedAt = System.currentTimeMillis()))
    }

    fun results(raceId: String): Flow<List<RaceResult>> = dao.results(raceId)

    fun regattaResults(regattaId: String): Flow<List<RaceResult>> = dao.regattaResults(regattaId)

    /** Speichert ein Ergebnis. Eine vorhandene Zeitkorrektur (Zuschlag/Abzug + Grund) bleibt erhalten. */
    fun saveResult(raceId: String, boatId: String, status: Status, finishMillis: Long?, keep: RaceResult? = null) =
        viewModelScope.launch {
            val adj = if (status == Status.FINISHED) keep?.adjustMillis ?: 0L else 0L
            val note = if (status == Status.FINISHED) keep?.note ?: "" else ""
            dao.upsertResult(RaceResult("$raceId:$boatId", raceId, boatId, status.name, finishMillis, adj, note))
        }

    /**
     * Macht ein Ergebnis rückgängig. Bei einem Zieleinlauf bleibt die Zeit als
     * Zeitmarke erhalten und kann einem anderen Boot zugeordnet werden.
     */
    fun undoResult(result: RaceResult, offsetMs: Long = 0L) = viewModelScope.launch {
        val t = result.finishMillis
        if (result.status == Status.FINISHED.name && t != null) {
            // Ergebnis = gesegelte Zeit; die Zeitmarke zählt wieder ab dem ersten Start
            dao.upsertStamp(FinishStamp(UUID.randomUUID().toString(), result.raceId, t + offsetMs))
        }
        dao.deleteResult(result.id, System.currentTimeMillis())
    }

    /** Zuschlag/Abzug auf die gesegelte Zeit (z. B. nach Einigung bei Regelverstoß). */
    fun adjustResult(result: RaceResult, adjustMillis: Long, note: String) = viewModelScope.launch {
        dao.upsertResult(
            result.copy(adjustMillis = adjustMillis, note = note, updatedAt = System.currentTimeMillis())
        )
    }

    fun stamps(raceId: String): Flow<List<FinishStamp>> = dao.stamps(raceId)

    /** Die Zeit wird beim Tippen berechnet und hier nur noch gespeichert. */
    fun addStamp(raceId: String, finishMillis: Long) = viewModelScope.launch {
        dao.upsertStamp(FinishStamp(UUID.randomUUID().toString(), raceId, finishMillis))
    }

    /** offsetMs = Versatz des Starts dieses Boots (versetzter Start); gespeichert wird die gesegelte Zeit. */
    fun assignStamp(stamp: FinishStamp, boatId: String, offsetMs: Long = 0L) = viewModelScope.launch {
        val sailed = Stagger.sailedMillis(stamp.finishMillis, offsetMs) ?: return@launch
        dao.upsertResult(
            RaceResult("${stamp.raceId}:$boatId", stamp.raceId, boatId, Status.FINISHED.name, sailed)
        )
        dao.deleteStamp(stamp.id, System.currentTimeMillis())
    }

    fun discardStamp(id: String) = viewModelScope.launch {
        dao.deleteStamp(id, System.currentTimeMillis())
    }

    // ---------- Vereinsmeisterschaft ----------

    val allBoats: Flow<List<Boat>> = dao.allBoats()
    val allRaces: Flow<List<Race>> = dao.allRaces()
    val allResults: Flow<List<RaceResult>> = dao.allResults()

    fun championshipSettings(year: Int): Flow<ChampionshipSettings?> = dao.championshipSettings(year)

    private val settingsLock = Mutex()

    /**
     * Ändert die Meisterschafts-Einstellungen eines Jahres. Gibt es noch keinen
     * Eintrag, wird einer angelegt. Der Lock verhindert doppelte Einträge bei schnellem Tippen.
     */
    fun updateChampionshipSettings(year: Int, change: (ChampionshipSettings) -> ChampionshipSettings) =
        viewModelScope.launch {
            settingsLock.withLock {
                val current = dao.championshipSettingsNow(year)
                    ?: ChampionshipSettings(UUID.randomUUID().toString(), year)
                dao.upsertChampionshipSettings(change(current).copy(year = year, updatedAt = System.currentTimeMillis()))
            }
        }

    /** Steuermann einer Saison als Gast markieren (zählt nicht zur Meisterschaft) oder zurück. */
    fun setGuest(year: Int, helmKey: String, guest: Boolean) =
        updateChampionshipSettings(year) { it.copy(guestKeys = de.regatta.eval.setGuest(it.guestKeys, helmKey, guest)) }

    fun setInChampionship(r: Regatta, value: Boolean) =
        updateRegatta(r.copy(inChampionship = value))

    // ---------- Bootsklassen / Yardstick ----------

    fun boatClasses(year: Int): Flow<List<BoatClass>> = dao.boatClasses(year)

    val boatClassYears: Flow<List<Int>> = dao.boatClassYears()

    /** Alle früheren Meldungen (nicht gelöschter Regatten) mit Regattadatum, für Vorschläge. */
    val history: Flow<List<PastBoat>> = combine(dao.allBoats(), dao.regattas()) { boats, regs ->
        val dateById = regs.associate { it.id to it.date }
        boats.mapNotNull { b -> dateById[b.regattaId]?.let { PastBoat(b, it) } }
    }

    private val classLock = Mutex()

    /**
     * Sorgt dafür, dass das Jahr eine eigene Bootsliste hat: beim allerersten Mal die
     * Standardliste, sonst eine Kopie des Vorjahres (bzw. des nächstliegenden Jahres).
     */
    suspend fun ensureBoatClasses(year: Int) = classLock.withLock {
        if (dao.boatClassesNow(year).isNotEmpty()) return@withLock
        val now = System.currentTimeMillis()
        val list = if (dao.boatClassRowCount() == 0) {
            DEFAULT_BOAT_CLASSES.map { (n, ys) -> BoatClass(UUID.randomUUID().toString(), year, n, ys, updatedAt = now) }
        } else {
            val from = templateYear(year, dao.boatClassYearsNow()) ?: return@withLock
            dao.boatClassesNow(from).map { it.copy(id = UUID.randomUUID().toString(), year = year, updatedAt = now) }
        }
        dao.upsertBoatClasses(list)
    }

    /** Wie viele Meldungen des Jahres eine Klassenänderung umstellen würde (für die Rückfrage). */
    suspend fun affectedBoats(year: Int, oldName: String?, newName: String, yardstick: Double): Int =
        boatsToUpdate(dao.boatsOfYear(year.toString()), oldName, cleanName(newName), yardstick).size

    /**
     * Speichert eine Bootsklasse für ein Jahr und stellt alle Meldungen dieses Jahres
     * mit diesem Bootstyp auf Name und Yardstick um. Andere Jahre bleiben unverändert.
     */
    fun saveBoatClass(year: Int, old: BoatClass?, name: String, yardstick: Double) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val clean = cleanName(name)
        val cls = old?.copy(name = clean, yardstick = yardstick, updatedAt = now)
            ?: BoatClass(UUID.randomUUID().toString(), year, clean, yardstick, updatedAt = now)
        dao.upsertBoatClasses(listOf(cls))
        val changed = boatsToUpdate(dao.boatsOfYear(year.toString()), old?.name, clean, yardstick)
        if (changed.isNotEmpty()) dao.upsertBoats(changed.map { it.copy(updatedAt = now) })
    }

    fun deleteBoatClass(c: BoatClass) = viewModelScope.launch {
        dao.deleteBoatClass(c.id, System.currentTimeMillis())
    }

    // ---------- Mitglieder ----------

    val members: Flow<List<Member>> = dao.members()

    /**
     * Mitglied speichern. Ändert NUR die Mitgliederliste: bestehende Meldungen (mit ihrer
     * eigenen Bootsklasse und Yardstick-Zahl) bleiben unverändert, auch bei einem Bootswechsel.
     */
    fun saveMember(old: Member?, name: String, boatType: String) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val m = old?.copy(name = cleanName(name), boatType = cleanName(boatType), updatedAt = now)
            ?: Member(UUID.randomUUID().toString(), cleanName(name), cleanName(boatType), updatedAt = now)
        dao.upsertMember(m)
    }

    fun deleteMember(m: Member) = viewModelScope.launch {
        dao.deleteMember(m.id, System.currentTimeMillis())
    }

    fun importMembers(list: List<Member>) = viewModelScope.launch {
        if (list.isNotEmpty()) dao.upsertMembers(list)
    }

    // ---------- Steuerleutebesprechung ----------

    private val briefingLock = Mutex()

    val briefingTemplate: Flow<List<BriefingTemplateItem>> = dao.briefingTemplate()

    /** Legt beim allerersten Mal die Startvorlage an (danach nie wieder, auch wenn alles gelöscht wurde). */
    suspend fun ensureBriefingTemplate() = briefingLock.withLock { ensureTemplateLocked() }

    private suspend fun ensureTemplateLocked() {
        if (dao.briefingTemplateRowCount() == 0) {
            dao.upsertBriefingTemplateItems(defaultTemplate(System.currentTimeMillis()) { UUID.randomUUID().toString() })
        }
    }

    fun saveTemplateItem(old: BriefingTemplateItem?, title: String, hint: String, withValue: Boolean) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val item = old?.copy(title = title.trim(), hint = hint.trim(), withValue = withValue, updatedAt = now)
            ?: BriefingTemplateItem(
                UUID.randomUUID().toString(),
                nextPosition(dao.briefingTemplateNow().map { it.position }),
                title.trim(), hint.trim(), withValue, updatedAt = now
            )
        dao.upsertBriefingTemplateItems(listOf(item))
    }

    fun deleteTemplateItem(item: BriefingTemplateItem) = viewModelScope.launch {
        dao.upsertBriefingTemplateItems(listOf(item.copy(deleted = true, updatedAt = System.currentTimeMillis())))
    }

    fun moveTemplate(item: BriefingTemplateItem, delta: Int) = viewModelScope.launch {
        val changed = moveTemplateItem(dao.briefingTemplateNow(), item.id, delta, System.currentTimeMillis())
        if (changed.isNotEmpty()) dao.upsertBriefingTemplateItems(changed)
    }

    fun briefing(regattaId: String): Flow<List<BriefingItem>> = dao.briefing(regattaId)

    /** Anzahl aller Zeilen (auch gelöschte): 0 = Besprechung dieser Regatta nie geöffnet. */
    fun briefingRows(regattaId: String): Flow<Int> = dao.briefingRowCountFlow(regattaId)

    /** Beim ersten Öffnen: Kopie der Vereinsvorlage für diese Regatta. */
    suspend fun ensureBriefing(regattaId: String) = briefingLock.withLock {
        if (dao.briefingRowCount(regattaId) > 0) return@withLock
        ensureTemplateLocked()
        val items = briefingFromTemplate(dao.briefingTemplateNow(), regattaId, System.currentTimeMillis()) {
            UUID.randomUUID().toString()
        }
        dao.upsertBriefingItems(items)
    }

    fun toggleBriefing(item: BriefingItem) = viewModelScope.launch {
        dao.upsertBriefingItems(listOf(toggleChecked(item, System.currentTimeMillis())))
    }

    fun setBriefingValue(item: BriefingItem, value: String) = viewModelScope.launch {
        dao.upsertBriefingItems(listOf(item.copy(value = value, updatedAt = System.currentTimeMillis())))
    }

    /** Eigener Punkt nur für diese Regatta (oder Punkt der Regatta bearbeiten). */
    fun saveBriefingItem(regattaId: String, old: BriefingItem?, title: String, hint: String, withValue: Boolean) =
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val item = old?.copy(title = title.trim(), hint = hint.trim(), withValue = withValue, updatedAt = now)
                ?: BriefingItem(
                    UUID.randomUUID().toString(), regattaId,
                    nextPosition(dao.briefingNow(regattaId).map { it.position }),
                    title.trim(), hint.trim(), withValue, updatedAt = now
                )
            dao.upsertBriefingItems(listOf(item))
        }

    fun deleteBriefingItem(item: BriefingItem) = viewModelScope.launch {
        dao.upsertBriefingItems(listOf(item.copy(deleted = true, updatedAt = System.currentTimeMillis())))
    }

    // Muss am Ende der Klasse stehen: init-Blöcke laufen in Code-Reihenfolge,
    // ensureBoatClasses braucht classLock und dao, die vorher angelegt sein müssen.
    init {
        // Beim ersten Start die Standard-Bootsliste für das laufende Jahr anlegen
        viewModelScope.launch { ensureBoatClasses(LocalDate.now().year) }
    }
}
