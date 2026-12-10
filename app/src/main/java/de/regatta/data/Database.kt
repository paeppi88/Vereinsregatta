package de.regatta.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import de.regatta.backup.DB_VERSION
import kotlinx.coroutines.flow.Flow

/** Eine Regatta. IDs sind UUIDs, gelöscht wird nur markiert (für späteren Sync). */
@Entity
data class Regatta(
    @PrimaryKey val id: String,
    val name: String,
    val date: String,
    val discardEnabled: Boolean = false,
    val discardMinRaces: Int = 4,
    val discardCount: Int = 1,
    val inChampionship: Boolean = true,
    val raceOfficer: String = "",
    /** Versetzter Start (v0.19): mehrere Startgruppen im 5-Minuten-Takt. */
    val staggeredStart: Boolean = false,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Einstellungen der Vereinsmeisterschaft einer Saison (Jahr aus Regatta.date).
 * Pro Jahr höchstens ein nicht gelöschter Eintrag; angelegt beim ersten Ändern.
 */
@Entity(indices = [Index("year")])
data class ChampionshipSettings(
    @PrimaryKey val id: String,
    val year: Int,
    val discardEnabled: Boolean = false,
    val discardMinRegattas: Int = 4,
    val discardCount: Int = 1,
    /** Gäste dieser Saison (Steuermann-Schlüssel, einer pro Zeile): zählen nicht zur Meisterschaft. */
    val guestKeys: String = "",
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Bootsklasse mit Yardstick-Zahl für ein Jahr. Jedes Jahr hat eine eigene Liste
 * (beim ersten Gebrauch aus dem Vorjahr kopiert), damit Änderungen alte Jahre nicht berühren.
 */
@Entity(indices = [Index("year")])
data class BoatClass(
    @PrimaryKey val id: String,
    val year: Int,
    val name: String,
    val yardstick: Double,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/** Meldung: ein Boot in einer Regatta. Der Steuermann ist die Referenz über die Saison. */
@Entity(indices = [Index("regattaId")])
data class Boat(
    @PrimaryKey val id: String,
    val regattaId: String,
    val helmName: String,
    val crewName: String = "",
    val boatType: String,
    val yardstick: Double,
    /** Versetzter Start: um wie viele Starts früher als der Hauptstart (0 = Hauptstart). */
    val startEarlier: Int = 0,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Ein Lauf (Wertungslauf) einer Regatta. Beim Druck auf START werden beide
 * Zeitstempel gespeichert: elapsedRealtime (exakt) und Wanduhrzeit (Absicherung).
 */
@Entity(indices = [Index("regattaId")])
data class Race(
    @PrimaryKey val id: String,
    val regattaId: String,
    val number: Int,
    val pressedAtElapsed: Long? = null,
    val pressedAtWall: Long? = null,
    val prepSeconds: Int = 360,
    val closedAt: Long? = null,
    val demo: Boolean = false,
    /** Nachgetragen: Zeiten von Hand eingegeben statt mit der Startuhr genommen. */
    val manual: Boolean = false,
    /**
     * Versetzter Start (timer/Stagger.kt): vor dem Start Festlegungen nur für diesen Lauf
     * ("bootId=früher;..."), ab dem Start der beim Start gültige Plan aller Boote.
     */
    val startGroups: String = "",
    /** Anzahl Starts, beim Start festgehalten (1 = ein gemeinsamer Start). */
    val startCount: Int = 1,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Ergebnis eines Bootes in einem Lauf. Die ID ist "laufId:bootId", pro Boot und Lauf
 * gibt es also höchstens ein Ergebnis. finishMillis = Zeit seit dem Startsignal (0:00).
 * status ist der Name von de.regatta.scoring.Status (FINISHED, DNF, DNS, DSQ, RET).
 */
@Entity(indices = [Index("raceId")])
data class RaceResult(
    @PrimaryKey val id: String,
    val raceId: String,
    val boatId: String,
    val status: String,
    val finishMillis: Long? = null,
    val adjustMillis: Long = 0L,
    val note: String = "",
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Zeitmarke: Zeit, die beim Durchgang durch das Ziel genommen wurde, noch ohne Boot.
 * Wird später einem Boot zugeordnet und dabei zum Ergebnis.
 */
@Entity(indices = [Index("raceId")])
data class FinishStamp(
    @PrimaryKey val id: String,
    val raceId: String,
    val finishMillis: Long,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Vereinsmitglied: Name (ein Feld, wie bei den Meldungen) und optional die Bootsklasse,
 * die es normalerweise segelt (leer = kein eigenes Boot, z. B. Vorschoter).
 * Die Liste liefert nur Vorschläge beim Melden. Jede Meldung speichert Klasse und Yardstick
 * selbst; ein Bootswechsel hier ändert deshalb keine früheren Meldungen.
 */
@Entity
data class Member(
    @PrimaryKey val id: String,
    val name: String,
    val boatType: String = "",
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/** Punkt der Vereinsvorlage für die Steuerleutebesprechung (☰ > Besprechung). */
@Entity
data class BriefingTemplateItem(
    @PrimaryKey val id: String,
    val position: Int,
    val title: String,
    val hint: String = "",
    val withValue: Boolean = false,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Punkt der Besprechung einer Regatta: Kopie der Vorlage beim ersten Öffnen, danach
 * unabhängig (Änderungen an der Vorlage ändern keine Regatta). checkedAt = Zeitpunkt des Abhakens.
 */
@Entity(indices = [Index("regattaId")])
data class BriefingItem(
    @PrimaryKey val id: String,
    val regattaId: String,
    val position: Int,
    val title: String,
    val hint: String = "",
    val withValue: Boolean = false,
    val checked: Boolean = false,
    val value: String = "",
    val checkedAt: Long? = null,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface RegattaDao {
    @Query("SELECT * FROM Regatta WHERE deleted = 0 ORDER BY date DESC, name")
    fun regattas(): Flow<List<Regatta>>

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegatta(r: Regatta)

    @Query("UPDATE Regatta SET deleted = 1, updatedAt = :t WHERE id = :id")
    suspend fun deleteRegatta(id: String, t: Long)

    @Query("SELECT * FROM Boat WHERE regattaId = :regattaId AND deleted = 0 ORDER BY helmName")
    fun boats(regattaId: String): Flow<List<Boat>>

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBoat(b: Boat)

    @Query("SELECT * FROM Race WHERE regattaId = :regattaId AND deleted = 0 ORDER BY number")
    fun races(regattaId: String): Flow<List<Race>>

    @Query("SELECT * FROM Race WHERE id = :id")
    fun race(id: String): Flow<Race?>

    @Query("SELECT COALESCE(MAX(number), 0) FROM Race WHERE regattaId = :regattaId AND deleted = 0")
    suspend fun maxRaceNumber(regattaId: String): Int

    @Query("SELECT prepSeconds FROM Race WHERE regattaId = :regattaId AND deleted = 0 ORDER BY number DESC LIMIT 1")
    suspend fun lastPrepSeconds(regattaId: String): Int?

    @Query("SELECT manual FROM Race WHERE regattaId = :regattaId AND deleted = 0 ORDER BY number DESC LIMIT 1")
    suspend fun lastRaceManual(regattaId: String): Int?

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRace(r: Race)

    @Query("UPDATE Race SET deleted = 1, updatedAt = :t WHERE id = :id")
    suspend fun deleteRace(id: String, t: Long)

    @Query(
        "SELECT RaceResult.* FROM RaceResult INNER JOIN Race ON Race.id = RaceResult.raceId " +
            "WHERE Race.regattaId = :regattaId AND Race.deleted = 0 AND RaceResult.deleted = 0"
    )
    fun regattaResults(regattaId: String): Flow<List<RaceResult>>

    @Query("SELECT * FROM RaceResult WHERE raceId = :raceId AND deleted = 0")
    fun results(raceId: String): Flow<List<RaceResult>>

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResult(r: RaceResult)

    @Query("UPDATE RaceResult SET deleted = 1, updatedAt = :t WHERE id = :id")
    suspend fun deleteResult(id: String, t: Long)

    @Query("UPDATE RaceResult SET deleted = 1, updatedAt = :t WHERE raceId = :raceId")
    suspend fun deleteResultsOfRace(raceId: String, t: Long)

    @Query("SELECT * FROM FinishStamp WHERE raceId = :raceId AND deleted = 0 ORDER BY finishMillis")
    fun stamps(raceId: String): Flow<List<FinishStamp>>

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStamp(s: FinishStamp)

    @Query("UPDATE FinishStamp SET deleted = 1, updatedAt = :t WHERE id = :id")
    suspend fun deleteStamp(id: String, t: Long)

    @Query("UPDATE FinishStamp SET deleted = 1, updatedAt = :t WHERE raceId = :raceId")
    suspend fun deleteStampsOfRace(raceId: String, t: Long)

    @Query("UPDATE Boat SET deleted = 1, updatedAt = :t WHERE id = :id")
    suspend fun deleteBoat(id: String, t: Long)

    // ---------- Vereinsmeisterschaft (über alle Regatten) ----------

    @Query("SELECT * FROM Boat WHERE deleted = 0")
    fun allBoats(): Flow<List<Boat>>

    @Query("SELECT * FROM Race WHERE deleted = 0")
    fun allRaces(): Flow<List<Race>>

    @Query(
        "SELECT RaceResult.* FROM RaceResult INNER JOIN Race ON Race.id = RaceResult.raceId " +
            "WHERE Race.deleted = 0 AND RaceResult.deleted = 0"
    )
    fun allResults(): Flow<List<RaceResult>>

    @Query("SELECT * FROM ChampionshipSettings WHERE year = :year AND deleted = 0 ORDER BY updatedAt DESC LIMIT 1")
    fun championshipSettings(year: Int): Flow<ChampionshipSettings?>

    @Query("SELECT * FROM ChampionshipSettings WHERE year = :year AND deleted = 0 ORDER BY updatedAt DESC LIMIT 1")
    suspend fun championshipSettingsNow(year: Int): ChampionshipSettings?

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChampionshipSettings(s: ChampionshipSettings)

    // ---------- Bootsklassen / Yardstick ----------

    @Query("SELECT * FROM BoatClass WHERE year = :year AND deleted = 0 ORDER BY name COLLATE NOCASE")
    fun boatClasses(year: Int): Flow<List<BoatClass>>

    @Query("SELECT * FROM BoatClass WHERE year = :year AND deleted = 0")
    suspend fun boatClassesNow(year: Int): List<BoatClass>

    @Query("SELECT DISTINCT year FROM BoatClass WHERE deleted = 0 ORDER BY year")
    fun boatClassYears(): Flow<List<Int>>

    @Query("SELECT DISTINCT year FROM BoatClass WHERE deleted = 0")
    suspend fun boatClassYearsNow(): List<Int>

    /** Zählt auch gelöschte Einträge: 0 heißt, die Standardliste wurde noch nie angelegt. */
    @Query("SELECT COUNT(*) FROM BoatClass")
    suspend fun boatClassRowCount(): Int

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBoatClasses(list: List<BoatClass>)

    // ---------- Mitglieder ----------

    @Query("SELECT * FROM Member WHERE deleted = 0 ORDER BY name COLLATE NOCASE")
    fun members(): Flow<List<Member>>

    @Query("SELECT * FROM Member WHERE deleted = 0")
    suspend fun membersNow(): List<Member>

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMember(m: Member)

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMembers(list: List<Member>)

    @Query("UPDATE Member SET deleted = 1, updatedAt = :t WHERE id = :id")
    suspend fun deleteMember(id: String, t: Long)

    // ---------- Besprechung ----------

    @Query("SELECT * FROM BriefingTemplateItem WHERE deleted = 0 ORDER BY position, title")
    fun briefingTemplate(): Flow<List<BriefingTemplateItem>>

    @Query("SELECT * FROM BriefingTemplateItem WHERE deleted = 0 ORDER BY position, title")
    suspend fun briefingTemplateNow(): List<BriefingTemplateItem>

    /** Alle Zeilen, auch gelöschte: 0 = Vorlage wurde noch nie angelegt. */
    @Query("SELECT COUNT(*) FROM BriefingTemplateItem")
    suspend fun briefingTemplateRowCount(): Int

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBriefingTemplateItems(list: List<BriefingTemplateItem>)

    @Query("SELECT * FROM BriefingItem WHERE regattaId = :regattaId AND deleted = 0 ORDER BY position, title")
    fun briefing(regattaId: String): Flow<List<BriefingItem>>

    /** Alle Zeilen der Regatta, auch gelöschte: 0 = Besprechung wurde noch nie geöffnet. */
    @Query("SELECT COUNT(*) FROM BriefingItem WHERE regattaId = :regattaId")
    suspend fun briefingRowCount(regattaId: String): Int

    @Query("SELECT COUNT(*) FROM BriefingItem WHERE regattaId = :regattaId")
    fun briefingRowCountFlow(regattaId: String): Flow<Int>

    @Query("SELECT * FROM BriefingItem WHERE regattaId = :regattaId AND deleted = 0 ORDER BY position, title")
    suspend fun briefingNow(regattaId: String): List<BriefingItem>

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBriefingItems(list: List<BriefingItem>)

    // ---------- Sicherung: alle Zeilen, auch gelöschte ----------

    @Query("SELECT * FROM Regatta") suspend fun dumpRegattas(): List<Regatta>
    @Query("SELECT * FROM Boat") suspend fun dumpBoats(): List<Boat>
    @Query("SELECT * FROM Race") suspend fun dumpRaces(): List<Race>
    @Query("SELECT * FROM RaceResult") suspend fun dumpResults(): List<RaceResult>
    @Query("SELECT * FROM FinishStamp") suspend fun dumpStamps(): List<FinishStamp>
    @Query("SELECT * FROM ChampionshipSettings") suspend fun dumpChampionshipSettings(): List<ChampionshipSettings>
    @Query("SELECT * FROM BoatClass") suspend fun dumpBoatClasses(): List<BoatClass>
    @Query("SELECT * FROM Member") suspend fun dumpMembers(): List<Member>
    @Query("SELECT * FROM BriefingTemplateItem") suspend fun dumpBriefingTemplate(): List<BriefingTemplateItem>
    @Query("SELECT * FROM BriefingItem") suspend fun dumpBriefingItems(): List<BriefingItem>

    @Query("DELETE FROM Regatta") suspend fun clearRegattas()
    @Query("DELETE FROM Boat") suspend fun clearBoats()
    @Query("DELETE FROM Race") suspend fun clearRaces()
    @Query("DELETE FROM RaceResult") suspend fun clearResults()
    @Query("DELETE FROM FinishStamp") suspend fun clearStamps()
    @Query("DELETE FROM ChampionshipSettings") suspend fun clearChampionshipSettings()
    @Query("DELETE FROM BoatClass") suspend fun clearBoatClasses()
    @Query("DELETE FROM Member") suspend fun clearMembers()
    @Query("DELETE FROM BriefingTemplateItem") suspend fun clearBriefingTemplate()
    @Query("DELETE FROM BriefingItem") suspend fun clearBriefingItems()

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertRegattas(l: List<Regatta>)
    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertBoats(l: List<Boat>)
    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertRaces(l: List<Race>)
    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertResults(l: List<RaceResult>)
    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertStamps(l: List<FinishStamp>)
    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertChampionshipSettings(l: List<ChampionshipSettings>)
    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMembers(l: List<Member>)

    @Query("UPDATE BoatClass SET deleted = 1, updatedAt = :t WHERE id = :id")
    suspend fun deleteBoatClass(id: String, t: Long)

    /** Alle Meldungen in Regatten eines Jahres (Jahr = erste 4 Zeichen des Datums). */
    @Query(
        "SELECT Boat.* FROM Boat INNER JOIN Regatta ON Regatta.id = Boat.regattaId " +
            "WHERE Boat.deleted = 0 AND Regatta.deleted = 0 AND substr(Regatta.date, 1, 4) = :year"
    )
    suspend fun boatsOfYear(year: String): List<Boat>

    @androidx.room.Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBoats(list: List<Boat>)
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `Race` (`id` TEXT NOT NULL, `regattaId` TEXT NOT NULL, " +
                "`number` INTEGER NOT NULL, `pressedAtElapsed` INTEGER, `pressedAtWall` INTEGER, " +
                "`deleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_Race_regattaId` ON `Race` (`regattaId`)")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `RaceResult` (`id` TEXT NOT NULL, `raceId` TEXT NOT NULL, " +
                "`boatId` TEXT NOT NULL, `status` TEXT NOT NULL, `finishMillis` INTEGER, " +
                "`deleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_RaceResult_raceId` ON `RaceResult` (`raceId`)")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Race` ADD COLUMN `prepSeconds` INTEGER NOT NULL DEFAULT 360")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Race` ADD COLUMN `closedAt` INTEGER")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `FinishStamp` (`id` TEXT NOT NULL, `raceId` TEXT NOT NULL, " +
                "`finishMillis` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_FinishStamp_raceId` ON `FinishStamp` (`raceId`)")
        db.execSQL("ALTER TABLE `RaceResult` ADD COLUMN `adjustMillis` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `RaceResult` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Race` ADD COLUMN `demo` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Regatta` ADD COLUMN `inChampionship` INTEGER NOT NULL DEFAULT 1")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ChampionshipSettings` (`id` TEXT NOT NULL, `year` INTEGER NOT NULL, " +
                "`discardEnabled` INTEGER NOT NULL, `discardMinRegattas` INTEGER NOT NULL, " +
                "`discardCount` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ChampionshipSettings_year` ON `ChampionshipSettings` (`year`)")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `BoatClass` (`id` TEXT NOT NULL, `year` INTEGER NOT NULL, " +
                "`name` TEXT NOT NULL, `yardstick` REAL NOT NULL, `deleted` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_BoatClass_year` ON `BoatClass` (`year`)")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Regatta` ADD COLUMN `raceOfficer` TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Race` ADD COLUMN `manual` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `ChampionshipSettings` ADD COLUMN `guestKeys` TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `Member` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`boatType` TEXT NOT NULL, `deleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
    }
}

val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `BriefingTemplateItem` (`id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, `hint` TEXT NOT NULL, `withValue` INTEGER NOT NULL, " +
                "`deleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `BriefingItem` (`id` TEXT NOT NULL, `regattaId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `title` TEXT NOT NULL, `hint` TEXT NOT NULL, " +
                "`withValue` INTEGER NOT NULL, `checked` INTEGER NOT NULL, `value` TEXT NOT NULL, " +
                "`checkedAt` INTEGER, `deleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_BriefingItem_regattaId` ON `BriefingItem` (`regattaId`)")
    }
}

val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Regatta` ADD COLUMN `staggeredStart` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `Boat` ADD COLUMN `startEarlier` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `Race` ADD COLUMN `startGroups` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `Race` ADD COLUMN `startCount` INTEGER NOT NULL DEFAULT 1")
    }
}

@Database(
    entities = [
        Regatta::class, Boat::class, Race::class, RaceResult::class, FinishStamp::class,
        ChampionshipSettings::class, BoatClass::class, Member::class,
        BriefingTemplateItem::class, BriefingItem::class
    ],
    version = DB_VERSION, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): RegattaDao

    companion object {
        @Volatile private var instance: AppDb? = null

        fun get(context: Context): AppDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, AppDb::class.java, "regatta.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15).build().also { instance = it }
        }
    }
}
