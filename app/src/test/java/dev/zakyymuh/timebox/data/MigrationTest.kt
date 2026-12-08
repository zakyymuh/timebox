package dev.zakyymuh.timebox.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/**
 * The phone already holds a version 1 database with real lists in it. This builds that
 * file by hand, exactly as version 1 created it, and opens it with today's code. Room
 * validates the migrated schema against the entities on open and throws if they differ,
 * so a passing test also proves the migration SQL matches what Room expects.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MigrationTest {

    private val name = "migration-test.db"
    private val context = RuntimeEnvironment.getApplication()
    private val day = LocalDate.of(2026, 11, 7)
    private var db: TimeboxDatabase? = null

    @Before
    fun clean() {
        context.deleteDatabase(name)
    }

    @After
    fun close() {
        db?.close()
        context.deleteDatabase(name)
    }

    private fun createVersion1() {
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { v1 ->
            v1.execSQL("CREATE TABLE IF NOT EXISTS `day` (`date` TEXT NOT NULL, `note` TEXT, PRIMARY KEY(`date`))")
            v1.execSQL("CREATE TABLE IF NOT EXISTS `todo_item` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `position` INTEGER NOT NULL, `text` TEXT NOT NULL, `doneAt` INTEGER)")
            v1.execSQL("CREATE INDEX IF NOT EXISTS `index_todo_item_date` ON `todo_item` (`date`)")
            v1.execSQL("INSERT INTO day (date, note) VALUES ('$day', 'tidy up')")
            listOf("cuci piring", "repotting", "beberes").forEachIndexed { i, text ->
                v1.execSQL("INSERT INTO todo_item (date, position, text, doneAt) VALUES ('$day', $i, '$text', NULL)")
            }
            v1.version = 1
        }
    }

    private fun openCurrent(): TimeboxDatabase =
        Room.databaseBuilder(context, TimeboxDatabase::class.java, name)
            .addMigrations(*ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
            .also { db = it }

    @Test
    fun `a version 1 database upgrades to 8 with its lists dropped and no plants`() = runTest {
        createVersion1()
        val current = openCurrent()

        assertTrue(current.plantDao().plants().isEmpty())
        assertFalse("todo_item" in current.tables())
    }

    @Test
    fun `deleting a plant deletes its waterings`() = runTest {
        createVersion1()
        val plants = openCurrent().plantDao()
        val id = plants.upsertPlant(
            PlantEntity(name = "Basil", colour = "DUSK", everyDays = 3, onceDate = null, anchor = day),
        )
        plants.insertWatering(WateringEntity(plantId = id, date = day, wateredAt = Instant.EPOCH))

        plants.deletePlant(id)

        assertTrue(plants.waterings().isEmpty())
    }

    @Test
    fun `a version 2 database with a plant upgrades intact`() = runTest {
        createVersion1()
        val file = context.getDatabasePath(name)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { v2 ->
            v2.execSQL("CREATE TABLE IF NOT EXISTS `plant` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `colour` TEXT NOT NULL, `everyDays` INTEGER, `onceDate` TEXT, `anchor` TEXT NOT NULL)")
            v2.execSQL("CREATE TABLE IF NOT EXISTS `watering` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `plantId` INTEGER NOT NULL, `date` TEXT NOT NULL, `wateredAt` INTEGER NOT NULL, FOREIGN KEY(`plantId`) REFERENCES `plant`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            v2.execSQL("CREATE INDEX IF NOT EXISTS `index_watering_plantId` ON `watering` (`plantId`)")
            v2.execSQL("INSERT INTO plant (id, name, colour, everyDays, onceDate, anchor) VALUES (1, 'Greenovia', 'MOSS', 4, NULL, '$day')")
            v2.execSQL("INSERT INTO watering (plantId, date, wateredAt) VALUES (1, '$day', 0)")
            v2.version = 2
        }
        val current = Room.databaseBuilder(context, TimeboxDatabase::class.java, name)
            .addMigrations(*ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
            .also { db = it }

        val plant = current.plantDao().plants().single()
        assertEquals("Greenovia", plant.name)
        assertEquals(null, plant.snoozedUntil)
        assertEquals(1, current.plantDao().waterings().size)
    }

    @Test
    fun `a version 3 database upgrades with plants intact and an empty collection`() = runTest {
        createVersion1()
        val file = context.getDatabasePath(name)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { v3 ->
            v3.execSQL("CREATE TABLE IF NOT EXISTS `plant` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `colour` TEXT NOT NULL, `everyDays` INTEGER, `onceDate` TEXT, `anchor` TEXT NOT NULL, `snoozedUntil` TEXT)")
            v3.execSQL("CREATE TABLE IF NOT EXISTS `watering` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `plantId` INTEGER NOT NULL, `date` TEXT NOT NULL, `wateredAt` INTEGER NOT NULL, FOREIGN KEY(`plantId`) REFERENCES `plant`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            v3.execSQL("CREATE INDEX IF NOT EXISTS `index_watering_plantId` ON `watering` (`plantId`)")
            v3.execSQL("INSERT INTO plant (id, name, colour, everyDays, onceDate, anchor, snoozedUntil) VALUES (1, 'Greenovia', 'MOSS', 4, NULL, '$day', NULL)")
            v3.version = 3
        }
        val current = openCurrent()

        assertEquals("Greenovia", current.plantDao().plants().single().name)
        assertTrue(current.dexDao().entries().isEmpty())
        val id = current.dexDao().insert(
            DexEntity(number = 1, name = "Astrophytum", species = "", owned = true, photo = null, acquired = day, note = "", createdAt = Instant.EPOCH),
        )
        assertEquals("Astrophytum", current.dexDao().entry(id)?.name)
    }

    @Test
    fun `a version 4 collection upgrades with its plants intact and no price`() = runTest {
        createVersion1()
        val file = context.getDatabasePath(name)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { v4 ->
            v4.execSQL("CREATE TABLE IF NOT EXISTS `plant` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `colour` TEXT NOT NULL, `everyDays` INTEGER, `onceDate` TEXT, `anchor` TEXT NOT NULL, `snoozedUntil` TEXT)")
            v4.execSQL("CREATE TABLE IF NOT EXISTS `watering` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `plantId` INTEGER NOT NULL, `date` TEXT NOT NULL, `wateredAt` INTEGER NOT NULL, FOREIGN KEY(`plantId`) REFERENCES `plant`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            v4.execSQL("CREATE INDEX IF NOT EXISTS `index_watering_plantId` ON `watering` (`plantId`)")
            v4.execSQL("CREATE TABLE IF NOT EXISTS `dex` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` INTEGER NOT NULL, `name` TEXT NOT NULL, `species` TEXT NOT NULL, `owned` INTEGER NOT NULL, `photo` TEXT, `acquired` TEXT, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            v4.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_dex_number` ON `dex` (`number`)")
            v4.execSQL("INSERT INTO dex (number, name, species, owned, photo, acquired, note, createdAt) VALUES (1, 'Kikko', '', 0, NULL, NULL, 'Shopee', 0)")
            v4.version = 4
        }
        val current = openCurrent()

        val wish = current.dexDao().entries().single()
        assertEquals("Kikko", wish.name)
        assertEquals("Shopee", wish.note)
        assertEquals(null, wish.priceLow)
    }

    @Test
    fun `the upgrade to version 7 adds an empty soil test table that works`() = runTest {
        createVersion1()
        val current = openCurrent()
        val id = current.airTestDao().insert(
            AirTestEntity(date = day, mix = "Mix A", potMl = 500, drainedMl = 110, pouredMl = null, createdAt = Instant.EPOCH),
        )
        assertEquals(1, current.airTestDao().testsFlow().first().size)
        assertEquals(Instant.EPOCH, current.airTestDao().lastTestAt())
        assertTrue(id > 0)
    }

    /**
     * The database on the phone when the apps were split: version 7, with lists, a
     * service record, a plant and its watering, a collection entry and a soil test.
     * Built from the v1 file by running the real 1→7 migrations, so it is exactly what
     * an upgrade from any older install would have produced.
     */
    private fun createVersion7(vararg extra: String) {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                            .forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.apply {
            execSQL("INSERT INTO service (date, place, price, work, odometer, createdAt) VALUES ('$day', 'AHASS', 150000, 'oil', 12000, 0)")
            execSQL("INSERT INTO plant (id, name, colour, everyDays, onceDate, anchor, snoozedUntil) VALUES (1, 'Greenovia', 'MOSS', 4, NULL, '$day', NULL)")
            execSQL("INSERT INTO watering (plantId, date, wateredAt) VALUES (1, '$day', 0)")
            execSQL("INSERT INTO dex (number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh) VALUES (1, 'Astrophytum', '', 1, NULL, '$day', '', 0, NULL, NULL)")
            execSQL("INSERT INTO air_test (date, mix, potMl, drainedMl, pouredMl, createdAt) VALUES ('$day', 'Mix A', 500, 110, NULL, 0)")
            extra.forEach(::execSQL)
        }
        helper.close()
    }

    private fun TimeboxDatabase.tables(): List<String> =
        openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }

    @Test
    fun `a version 7 database upgrades to 8 with plants intact and habit and service tables gone`() = runTest {
        createVersion7()
        val current = openCurrent()

        assertEquals("Greenovia", current.plantDao().plants().single().name)
        assertEquals(1, current.plantDao().waterings().size)
        assertEquals("Astrophytum", current.dexDao().entries().single().name)
        assertEquals(1, current.airTestDao().testsFlow().first().size)
        val tables = current.tables()
        assertFalse("day" in tables)
        assertFalse("todo_item" in tables)
        assertFalse("service" in tables)
    }

    @Test
    fun `the upgrade to 9 logs last watered as a watering for repeating plants never watered`() = runTest {
        createVersion7(
            "INSERT INTO plant (id, name, colour, everyDays, onceDate, anchor, snoozedUntil) VALUES (2, 'Basil', 'MOSS', 3, NULL, '2026-11-05', NULL)",
            "INSERT INTO plant (id, name, colour, everyDays, onceDate, anchor, snoozedUntil) VALUES (3, 'Seed', 'MOSS', NULL, '2026-11-10', '2026-11-06', NULL)",
        )
        val current = openCurrent()
        val byPlant = current.plantDao().waterings().groupBy({ it.plantId }, { it.date })
        assertEquals(listOf(day), byPlant[1]) // already watered: untouched
        assertEquals(listOf(LocalDate.of(2026, 11, 5)), byPlant[2])
        assertEquals(null, byPlant[3]) // one-time: its anchor is not a watering
    }

    @Test
    fun `the upgrade to 9 adds an empty notes table that works`() = runTest {
        createVersion7()
        val current = openCurrent()
        current.noteDao().insert(NoteEntity(text = "Repotted", date = day, createdAt = Instant.EPOCH))
        assertEquals(listOf("Repotted"), current.noteDao().notesFlow().first().map { it.text })
    }

    @Test
    fun `the upgrade to 10 starts each plant's photo diary with the photo it had`() = runTest {
        createVersion7(
            "INSERT INTO dex (id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh) " +
                "VALUES (7, 2, 'Kikko', '', 1, 'kikko.jpg', '2026-11-05', '', 0, NULL, NULL)",
        )
        val current = openCurrent()
        val shot = current.dexDao().photos(7).single()
        assertEquals("kikko.jpg", shot.file)
        assertEquals("", shot.note)
        assertEquals(LocalDate.of(2026, 11, 5), shot.takenOn)
        val astrophytum = current.dexDao().entries().first { it.name == "Astrophytum" }
        assertEquals(emptyList<Any>(), current.dexDao().photos(astrophytum.id)) // it had no photo
    }

    @Test
    fun `the upgrade to 11 adds an empty breeding table that works`() = runTest {
        createVersion7()
        val current = openCurrent()
        val parent = current.dexDao().entries().single().id
        current.breedingDao().insert(
            BreedingEntity(
                code = "1126001", name = "A × A2", date = day, motherId = parent, fatherId = null,
                motherName = "Astrophytum", fatherName = "Gone", createdAt = Instant.EPOCH,
            ),
        )
        assertEquals(listOf("1126001"), current.breedingDao().crossesFlow().first().map { it.code })
    }

    @Test
    fun `the upgrade to 12 keeps crosses, waiting and not removed`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(11) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 11 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.apply {
            execSQL("INSERT INTO dex (id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh) VALUES (1, 1, 'Kikko', '', 1, NULL, '$day', '', 0, NULL, NULL)")
            execSQL("INSERT INTO breeding (code, name, date, motherId, fatherId, motherName, fatherName, createdAt) VALUES ('1126001', 'Kikko × Gone', '$day', 1, NULL, 'Kikko', 'Gone', 0)")
        }
        helper.close()

        val current = openCurrent()
        val cross = current.breedingDao().crossesFlow().first().single().toModel()
        assertEquals("1126001", cross.code)
        assertEquals(dev.zakyymuh.timebox.core.collection.CrossOutcome.Waiting, cross.outcome)
    }

    @Test
    fun `the upgrade to 13 keeps the collection and adds an empty origin table that works`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(12) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 12 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.execSQL(
            "INSERT INTO dex (id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh) VALUES (1, 1, 'Kikko', '', 1, NULL, '$day', '', 0, NULL, NULL)",
        )
        helper.close()

        val current = openCurrent()
        assertEquals(listOf("Kikko"), current.dexDao().entries().map { it.name })
        assertEquals(emptyList<Any>(), current.dexDao().childrenFlow(1).first())
        val kid = current.dexDao().insert(
            DexEntity(number = 2, name = "Kikko #1", species = "", owned = true, photo = null, acquired = day, note = "", createdAt = Instant.EPOCH),
        )
        current.dexDao().insertOrigin(DexOriginEntity(kid, 1, null, "Kikko", null, null))
        assertEquals(listOf(kid), current.dexDao().childrenFlow(1).first().map { it.id })
    }

    @Test
    fun `the upgrade to 14 keeps each plant's photo, not pinned`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(13) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 13 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.execSQL(
            "INSERT INTO dex (id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh) VALUES (1, 1, 'Kikko', '', 1, 'k.jpg', '$day', '', 0, NULL, NULL)",
        )
        helper.close()

        val kikko = openCurrent().dexDao().entries().single()
        assertEquals("k.jpg", kikko.photo)
        assertFalse(kikko.coverPinned)
    }

    @Test
    fun `the upgrade to 15 keeps each plant, not for sale, and adds an empty sale table that works`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(14) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 14 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.execSQL(
            "INSERT INTO dex (id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned) VALUES (1, 1, 'Kikko', '', 1, 'k.jpg', '$day', '', 0, NULL, NULL, 0)",
        )
        helper.close()

        val current = openCurrent()
        val kikko = current.dexDao().entries().single()
        assertEquals("k.jpg", kikko.photo)
        assertFalse(kikko.forSale)
        assertEquals(null, kikko.askingPrice)
        assertEquals(null, kikko.soldOn)

        current.saleDao().insert(
            SaleEntity(dexId = 1, plantName = "Kikko", kind = "PUP", quantity = 2, price = 50_000, soldOn = day, note = "", createdAt = Instant.EPOCH),
        )
        val sale = current.saleDao().salesFlow().first().single()
        assertEquals(1L, sale.dexId)
        assertEquals(50_000L, sale.price)
    }

    @Test
    fun `the upgrade to 16 keeps each plant, its sale state and its sales, with no for-sale date`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(15) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 15 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.execSQL(
            "INSERT INTO dex (id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned, forSale, askingPrice, soldOn) " +
                "VALUES (1, 1, 'Kikko', '', 1, 'k.jpg', '$day', '', 0, NULL, NULL, 0, 1, 150000, NULL)",
        )
        helper.writableDatabase.execSQL(
            "INSERT INTO dex (id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned, forSale, askingPrice, soldOn) " +
                "VALUES (2, 2, 'Astro', '', 1, NULL, '$day', '', 0, NULL, NULL, 0, 0, NULL, '$day')",
        )
        helper.writableDatabase.execSQL(
            "INSERT INTO sale (dexId, plantName, kind, quantity, price, soldOn, note, createdAt) VALUES (2, 'Astro', 'WHOLE', 1, 90000, '$day', '', 0)",
        )
        helper.close()

        val current = openCurrent()
        val (kikko, astro) = current.dexDao().entries()
        assertTrue(kikko.forSale)
        assertEquals(150_000L, kikko.askingPrice)
        assertEquals(null, kikko.forSaleSince)
        assertEquals(day, astro.soldOn)
        assertEquals(90_000L, current.saleDao().salesFlow().first().single().price)

        current.dexDao().update(kikko.copy(forSaleSince = day))
        assertEquals(day, current.dexDao().entry(1)!!.forSaleSince)
    }

    @Test
    fun `the upgrade to 17 keeps the collection and adds an empty light table that works`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(16) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 16 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.execSQL(
            "INSERT INTO dex (id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned, forSale, askingPrice, soldOn, forSaleSince) " +
                "VALUES (1, 1, 'Kikko', '', 1, 'k.jpg', '$day', '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL)",
        )
        helper.close()

        val current = openCurrent()
        assertEquals("Kikko", current.dexDao().entries().single().name)
        assertEquals(emptyList<LightReadingEntity>(), current.lightDao().all())
        current.lightDao().insert(LightReadingEntity(lux = 3_100f, band = "Medium", takenAt = Instant.EPOCH))
        assertEquals(listOf(3_100f), current.lightDao().all().map { it.lux })
    }

    @Test
    fun `the upgrade to 18 starts every plant indoors with its registration, and wishes nowhere`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(17) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 17 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        val added = Instant.parse("2026-03-03T03:00:00Z").toEpochMilli()
        helper.writableDatabase.apply {
            val columns = "(id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned, forSale, askingPrice, soldOn, forSaleSince)"
            execSQL("INSERT INTO dex $columns VALUES (1, 1, 'Kikko', '', 1, NULL, '$day', '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL)")
            execSQL("INSERT INTO dex $columns VALUES (2, 2, 'Undated', '', 1, NULL, NULL, '', $added, NULL, NULL, 0, 0, NULL, NULL, NULL)")
            execSQL("INSERT INTO dex $columns VALUES (3, 3, 'Godzilla', '', 0, NULL, NULL, '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL)")
            execSQL("INSERT INTO dex $columns VALUES (4, 4, 'Sold one', '', 1, NULL, '$day', '', 0, NULL, NULL, 0, 0, NULL, '$day', NULL)")
            execSQL("INSERT INTO plant (id, name, colour, everyDays, onceDate, anchor, snoozedUntil) VALUES (1, 'Rak 1', 'MOSS', 4, NULL, '$day', NULL)")
        }
        helper.close()

        val current = openCurrent()
        val dex = current.dexDao()
        assertEquals(listOf("INDOOR", "INDOOR", null, "INDOOR"), dex.entries().map { it.location })
        assertEquals(day, dex.moves(1).single().movedOn)
        assertTrue(dex.moves(1).single().registered)
        assertEquals(LocalDate.of(2026, 3, 3), dex.moves(2).single().movedOn)
        assertEquals(emptyList<MoveEntity>(), dex.moves(3))
        assertEquals(1, dex.moves(4).size)
        assertEquals("INDOOR", current.plantDao().plant(1)!!.location)
        assertTrue(current.plantDao().moves(1).single().registered)

        // And the new table works, for both kinds of plant.
        dex.moveTo(MoveEntity(dexId = 1, location = "FARM", movedOn = day, note = "", registered = false, createdAt = Instant.EPOCH))
        assertEquals("FARM", dex.entry(1)!!.location)
    }

    @Test
    fun `the upgrade to 19 fixes the owner's species, every one to a name the dictionary knows, and nothing else`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(18) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 18 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.apply {
            val columns = "(id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned, forSale, askingPrice, soldOn, forSaleSince, location)"
            execSQL("INSERT INTO dex $columns VALUES (1, 1, 'Daydrem', 'Gymnocalicium ', 1, NULL, '$day', '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, 'INDOOR')")
            execSQL("INSERT INTO dex $columns VALUES (2, 2, 'kweesaki', 'Stephanie', 0, NULL, NULL, '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, NULL)")
            execSQL("INSERT INTO dex $columns VALUES (3, 3, 'Someone else', 'Gymnocalicium', 1, NULL, '$day', '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, 'INDOOR')")
        }
        helper.close()

        val current = openCurrent()
        assertEquals(
            listOf("Gymnocalycium (hybrid)", "Stephania kaweesakii", "Gymnocalicium"),
            current.dexDao().entries().map { it.species },
        )
        SPECIES_FIXES.forEach { (_, _, fixed) ->
            assertEquals(fixed, dev.zakyymuh.timebox.core.dictionary.SpeciesCatalog.find(fixed)?.name)
        }
    }

    @Test
    fun `the upgrade to 20 keeps every plant, none died, and a plant can then be marked died`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(19) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 19 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.apply {
            val columns = "(id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned, forSale, askingPrice, soldOn, forSaleSince, location)"
            execSQL("INSERT INTO dex $columns VALUES (1, 1, 'Kikko', '', 1, NULL, '$day', '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, 'INDOOR')")
            execSQL("INSERT INTO dex $columns VALUES (2, 2, 'Godzilla', '', 0, NULL, NULL, '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, NULL)")
        }
        helper.close()

        val dex = openCurrent().dexDao()
        assertEquals(listOf("Kikko", "Godzilla"), dex.entries().map { it.name })
        assertEquals(listOf(null, null), dex.entries().map { it.diedOn })
        assertEquals(listOf("", ""), dex.entries().map { it.diedNote })

        dex.setDied(1, day, "root rot")
        assertEquals(day, dex.entry(1)!!.diedOn)
        assertEquals("root rot", dex.entry(1)!!.diedNote)
    }

    @Test
    fun `the upgrade to 21 titles every plant by its species, drops old names, and none starred`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(20) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 20 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.apply {
            val columns = "(id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned, forSale, askingPrice, soldOn, forSaleSince, location)"
            execSQL("INSERT INTO dex $columns VALUES (1, 1, 'Asteria Var purple', 'Astrophytum asterias', 1, NULL, '$day', 'from Bandung', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, 'INDOOR')")
            execSQL("INSERT INTO dex $columns VALUES (2, 2, 'Kabuto', '', 0, NULL, NULL, '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, NULL)")
            execSQL("INSERT INTO dex $columns VALUES (3, 3, 'haworthia big', '', 1, NULL, '$day', '', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, 'INDOOR')")
        }
        helper.close()

        val rows = openCurrent().dexDao().entries()
        assertEquals(listOf("Astrophytum asterias", "Astrophytum asterias", "Haworthia big"), rows.map { it.name })
        assertEquals(rows.map { it.name }, rows.map { it.species })
        assertEquals(listOf("from Bandung", "", ""), rows.map { it.note })
        assertEquals(listOf(false, false, false), rows.map { it.starred })
    }

    @Test
    fun `the upgrade to 22 takes the was-called lines out of the notes`() = runTest {
        createVersion1()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(21) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("the v1 file must already exist")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ALL_MIGRATIONS.filter { it.endVersion <= 21 }.forEach { it.migrate(db) }
                    }
                })
                .build(),
        )
        helper.writableDatabase.apply {
            val columns = "(id, number, name, species, owned, photo, acquired, note, createdAt, priceLow, priceHigh, coverPinned, forSale, askingPrice, soldOn, forSaleSince, location, starred)"
            execSQL("INSERT INTO dex $columns VALUES (1, 1, 'Astrophytum asterias', 'Astrophytum asterias', 1, NULL, '$day', 'Was called: Asteria Var purple\nfrom Bandung', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, 'INDOOR', 0)")
            execSQL("INSERT INTO dex $columns VALUES (2, 2, 'Kikko', 'Kikko', 1, NULL, '$day', 'Was called: Kikko', 0, NULL, NULL, 0, 0, NULL, NULL, NULL, 'INDOOR', 1)")
        }
        helper.close()

        val rows = openCurrent().dexDao().entries()
        assertEquals(listOf("from Bandung", ""), rows.map { it.note })
        assertEquals(listOf(false, true), rows.map { it.starred })
    }
}
