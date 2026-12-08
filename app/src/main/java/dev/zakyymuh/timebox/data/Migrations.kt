package dev.zakyymuh.timebox.data

import androidx.room.migration.Migration
import dev.zakyymuh.timebox.core.collection.DexRename
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 1 → 2: adds plants and their waterings. Only creates tables, so every daily
 * list already on the phone is untouched. The SQL must match what Room generates for
 * [PlantEntity] and [WateringEntity] exactly; MigrationTest fails if it drifts.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `plant` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `colour` TEXT NOT NULL, `everyDays` INTEGER, `onceDate` TEXT, " +
                "`anchor` TEXT NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `watering` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`plantId` INTEGER NOT NULL, `date` TEXT NOT NULL, `wateredAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`plantId`) REFERENCES `plant`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_watering_plantId` ON `watering` (`plantId`)")
    }
}

/** Version 2 → 3: "soil still moist" snoozes. One nullable column; every row is kept. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `plant` ADD COLUMN `snoozedUntil` TEXT")
    }
}

/** Version 3 → 4: the plant collection and wishlist. Only creates a table; nothing else is touched. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `dex` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`number` INTEGER NOT NULL, `name` TEXT NOT NULL, `species` TEXT NOT NULL, " +
                "`owned` INTEGER NOT NULL, `photo` TEXT, `acquired` TEXT, `note` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_dex_number` ON `dex` (`number`)")
    }
}

/** Version 4 → 5: a price (or price range) on wishlist plants. Two nullable columns; every row kept. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `priceLow` INTEGER")
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `priceHigh` INTEGER")
    }
}

/** Version 5 → 6: the motorcycle service log. Only creates a table. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `service` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`date` TEXT NOT NULL, `place` TEXT NOT NULL, `price` INTEGER, `work` TEXT NOT NULL, " +
                "`odometer` INTEGER, `createdAt` INTEGER NOT NULL)",
        )
    }
}

/** Version 6 → 7: soil air-space tests. Only creates a table. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `air_test` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`date` TEXT NOT NULL, `mix` TEXT NOT NULL, `potMl` INTEGER NOT NULL, `drainedMl` INTEGER NOT NULL, " +
                "`pouredMl` INTEGER, `createdAt` INTEGER NOT NULL)",
        )
    }
}

/**
 * Version 7 → 8: today's lists and the motorcycle service log moved to their own apps.
 * Their tables go; every plant, watering, collection entry and soil test stays. The
 * owner chose to re-enter the lists and services in the new apps by hand.
 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `todo_item`")
        db.execSQL("DROP TABLE IF EXISTS `day`")
        db.execSQL("DROP TABLE IF EXISTS `service`")
    }
}

/**
 * Version 8 → 9: free-text history notes get their own table. And "last watered", given
 * when a repeating plant was added, becomes a real watering for plants never watered since,
 * so it shows in the week strip and the history (new plants now log it on save). The
 * schedule is unchanged: it counts from that same day either way.
 */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `note` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`text` TEXT NOT NULL, `date` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            "INSERT INTO watering (plantId, date, wateredAt) " +
                "SELECT id, anchor, CAST(strftime('%s', anchor || ' 05:00:00') AS INTEGER) * 1000 FROM plant " +
                "WHERE everyDays IS NOT NULL AND id NOT IN (SELECT plantId FROM watering)",
        )
    }
}

/**
 * Version 9 → 10: each plant keeps a diary of photos with a short note, instead of one
 * photo that a new one replaced. The photo a plant already had becomes its first entry,
 * dated the day it was got (or added, for a wish), with no note.
 */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `dex_photo` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`dexId` INTEGER NOT NULL, `file` TEXT NOT NULL, `note` TEXT NOT NULL, `takenOn` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`dexId`) REFERENCES `dex`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_dex_photo_dexId` ON `dex_photo` (`dexId`)")
        db.execSQL(
            "INSERT INTO dex_photo (dexId, file, note, takenOn, createdAt) " +
                "SELECT id, photo, '', COALESCE(acquired, date(createdAt / 1000, 'unixepoch')), createdAt " +
                "FROM dex WHERE photo IS NOT NULL",
        )
    }
}

/** Version 10 → 11: crosses of two collection plants. Only creates a table. */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `breeding` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`code` TEXT NOT NULL, `name` TEXT NOT NULL, `date` TEXT NOT NULL, `motherId` INTEGER, " +
                "`fatherId` INTEGER, `motherName` TEXT NOT NULL, `fatherName` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`motherId`) REFERENCES `dex`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , " +
                "FOREIGN KEY(`fatherId`) REFERENCES `dex`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_breeding_code` ON `breeding` (`code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_breeding_motherId` ON `breeding` (`motherId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_breeding_fatherId` ON `breeding` (`fatherId`)")
    }
}

/** Version 11 → 12: a cross can be marked a success or a failure, and removed (hidden). */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `breeding` ADD COLUMN `outcome` TEXT NOT NULL DEFAULT 'Waiting'")
        db.execSQL("ALTER TABLE `breeding` ADD COLUMN `removedAt` INTEGER")
    }
}

/** Version 12 → 13: a plant can remember where it came from. Only creates a table. */
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `dex_origin` (`dexId` INTEGER NOT NULL, `motherId` INTEGER, `fatherId` INTEGER, " +
                "`motherName` TEXT NOT NULL, `fatherName` TEXT, `crossId` INTEGER, PRIMARY KEY(`dexId`), " +
                "FOREIGN KEY(`dexId`) REFERENCES `dex`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`motherId`) REFERENCES `dex`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , " +
                "FOREIGN KEY(`fatherId`) REFERENCES `dex`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , " +
                "FOREIGN KEY(`crossId`) REFERENCES `breeding`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_dex_origin_motherId` ON `dex_origin` (`motherId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_dex_origin_fatherId` ON `dex_origin` (`fatherId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_dex_origin_crossId` ON `dex_origin` (`crossId`)")
    }
}

/** Version 13 → 14: a plant's default picture can be chosen, so newer photos stop replacing it. */
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `coverPinned` INTEGER NOT NULL DEFAULT 0")
    }
}

/** Version 14 → 15: plants can be up for sale, and every sale is kept. Every row kept. */
val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `forSale` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `askingPrice` INTEGER")
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `soldOn` TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sale` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dexId` INTEGER, " +
                "`plantName` TEXT NOT NULL, `kind` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `price` INTEGER NOT NULL, " +
                "`soldOn` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`dexId`) REFERENCES `dex`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sale_dexId` ON `sale` (`dexId`)")
    }
}

/** Version 15 → 16: a for-sale plant remembers the day it went up for sale. Every row kept. */
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `forSaleSince` TEXT")
    }
}

/** Version 16 → 17: Light check readings can be saved. Every row kept. */
val MIGRATION_16_17 = object : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `light_readings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`lux` REAL NOT NULL, `band` TEXT NOT NULL, `takenAt` INTEGER NOT NULL)",
        )
    }
}

/**
 * Version 17 → 18: every plant has a place, 🏠 Indoor or 🪴 Farm, and a move log. Every row
 * kept. What's already there starts Indoor: a collection plant (sold ones too) registered on
 * the day it was got, or else the day it was added; a watering plant today, as there is no
 * earlier day to go on. Wishes have no place.
 */
val MIGRATION_17_18 = object : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `move` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dexId` INTEGER, `plantId` INTEGER, " +
                "`location` TEXT NOT NULL, `movedOn` TEXT NOT NULL, `note` TEXT NOT NULL, `registered` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`dexId`) REFERENCES `dex`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`plantId`) REFERENCES `plant`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_move_dexId` ON `move` (`dexId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_move_plantId` ON `move` (`plantId`)")
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `location` TEXT")
        db.execSQL("UPDATE `dex` SET `location` = 'INDOOR' WHERE `owned` = 1")
        db.execSQL("ALTER TABLE `plant` ADD COLUMN `location` TEXT NOT NULL DEFAULT 'INDOOR'")
        val now = "CAST(strftime('%s', 'now') AS INTEGER) * 1000"
        db.execSQL(
            "INSERT INTO `move` (`dexId`, `plantId`, `location`, `movedOn`, `note`, `registered`, `createdAt`) " +
                "SELECT `id`, NULL, 'INDOOR', COALESCE(`acquired`, date(`createdAt` / 1000, 'unixepoch', 'localtime')), '', 1, $now " +
                "FROM `dex` WHERE `owned` = 1",
        )
        db.execSQL(
            "INSERT INTO `move` (`dexId`, `plantId`, `location`, `movedOn`, `note`, `registered`, `createdAt`) " +
                "SELECT NULL, `id`, 'INDOOR', date('now', 'localtime'), '', 1, $now FROM `plant`",
        )
    }
}

/**
 * Version 18 → 19: no new columns. The owner's collection had the genus, often misspelled, in
 * species and the species in the name; this rewrites those exact entries, checked by the owner,
 * to full names the dictionary knows. Anything else, on any other phone, is left alone.
 */
val MIGRATION_18_19 = object : Migration(18, 19) {
    override fun migrate(db: SupportSQLiteDatabase) {
        SPECIES_FIXES.forEach { (species, name, fixed) ->
            db.execSQL("UPDATE `dex` SET `species` = ? WHERE TRIM(`species`) = ? AND TRIM(`name`) = ?", arrayOf<Any>(fixed, species, name))
        }
    }
}

/** (species as typed, name as typed) → species. */
internal val SPECIES_FIXES = listOf(
    Triple("Aenoium", "Greenovia", "Aeonium (Greenovia)"),
    Triple("Aeonium", "Greenovia", "Aeonium (Greenovia)"),
    Triple("Albuca", "Concordiana Seedling", "Albuca concordiana"),
    Triple("Astopyhtum", "Asteria mix", "Astrophytum asterias"),
    Triple("Astrophyum", "Nudum", "Astrophytum asterias 'Nudum'"),
    Triple("Astropyhtum", "Asteria Var", "Astrophytum asterias"),
    Triple("Astropyhtum", "Asteria Var purple", "Astrophytum asterias"),
    Triple("Erecta", "Stephanie", "Stephania erecta"),
    Triple("Frailea", "Castanea", "Frailea castanea"),
    Triple("Gymnocalicium", "Daydrem", "Gymnocalycium (hybrid)"),
    Triple("Gymnocalicium", "hybrid var", "Gymnocalycium (hybrid)"),
    Triple("Gymnocalycium", "Ragonesei", "Gymnocalycium ragonesei"),
    Triple("Gymnocalycium", "Damsi Var Purple", "Gymnocalycium damsii"),
    Triple("Gymnocalycium", "Sepia", "Gymnocalycium (hybrid)"),
    Triple("Hawortia", "Viscossa var", "Haworthia viscosa"),
    Triple("Obregonia", "Denegrii", "Obregonia denegrii"),
    Triple("Pilansii Var", "Gasteria", "Gasteria pillansii"),
    Triple("Ariocarpus", "Fisuratus godzilla", "Ariocarpus fissuratus"),
    Triple("Conopyhtum", "PGAE", "Conophytum pageae"),
    Triple("Echiveira", "Black Prince Pink", "Echeveria 'Black Prince'"),
    Triple("Euphorbia", "Francoisii hybrid", "Euphorbia francoisii"),
    Triple("Stephanie", "kweesaki", "Stephania kaweesakii"),
    Triple("Welwitschia", "Mirabelis", "Welwitschia mirabilis"),
)

/** Version 19 → 20: a plant can be marked as died, kept like a sold one. Every row kept, none died. */
val MIGRATION_19_20 = object : Migration(19, 20) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `diedOn` TEXT")
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `diedNote` TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * Version 20 → 21: a plant's title is its genus and species, no name of its own, and it can be
 * starred. Every row kept: each is renamed by [DexRename].
 * The name column stays, a copy of the title, so older code still reads it.
 */
val MIGRATION_20_21 = object : Migration(20, 21) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `dex` ADD COLUMN `starred` INTEGER NOT NULL DEFAULT 0")
        val rows = buildList {
            db.query("SELECT `id`, `name`, `species`, `note` FROM `dex`").use { c ->
                while (c.moveToNext()) add(c.getLong(0) to DexRename.of(c.getString(1), c.getString(2), c.getString(3)))
            }
        }
        rows.forEach { (id, r) ->
            db.execSQL("UPDATE `dex` SET `name` = ?, `species` = ?, `note` = ? WHERE `id` = ?", arrayOf<Any>(r.name, r.species, r.note, id))
        }
    }
}

/** Version 21 → 22: no new columns. The "Was called: …" lines 21 put in the notes come out again. */
val MIGRATION_21_22 = object : Migration(21, 22) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val rows = buildList {
            db.query("SELECT `id`, `note` FROM `dex` WHERE `note` LIKE '%Was called: %'").use { c ->
                while (c.moveToNext()) add(c.getLong(0) to DexRename.withoutWasCalled(c.getString(1)))
            }
        }
        rows.forEach { (id, note) -> db.execSQL("UPDATE `dex` SET `note` = ? WHERE `id` = ?", arrayOf<Any>(note, id)) }
    }
}

/** Every migration, in order, for the app and its tests. */
val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22)
