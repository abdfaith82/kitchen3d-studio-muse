package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.KitchenProjectDao
import com.example.data.local.entity.AutoSaveSnapshotEntity
import com.example.data.local.entity.FurnitureAssetEntity
import com.example.data.local.entity.ProjectGroupEntity
import com.example.data.local.entity.ProjectMetadataEntity
import com.example.data.local.entity.WallEntity
import com.example.data.local.entity.WallOpeningEntity
import com.example.data.local.entity.WallUtilityPointEntity

@Database(
    entities = [
        ProjectMetadataEntity::class,
        FurnitureAssetEntity::class,
        WallOpeningEntity::class,
        AutoSaveSnapshotEntity::class,
        WallEntity::class,
        WallUtilityPointEntity::class,
        ProjectGroupEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class KitchenDatabase : RoomDatabase() {

    abstract fun kitchenProjectDao(): KitchenProjectDao

    companion object {
        @Volatile
        private var INSTANCE: KitchenDatabase? = null

        /**
         * Schema v3 — the data-loss fix.
         *
         * v2 dropped on relational save/load: the L/U room shape, wall angles,
         * ALL water/electric utility points, and 12 element fields.
         *
         * This migration preserves every stored v2 row:
         * - project_metadata gains `layoutShape` (existing rooms were rectangular).
         * - furniture_assets gains the 12 missing element columns with the same
         *   defaults as the domain model, so existing elements keep their values.
         * - wall_openings gains `wallId`, backfilled from `wallSide`.
         * - `walls` is created and backfilled with one wall per side derived from
         *   the stored room dimensions (90-degree angles, all enabled — the only
         *   shape v2 could represent).
         * - `project_groups` is created and backfilled from the distinct groupIds
         *   already stored on furniture_assets.
         * - `wall_utility_points` is created empty: utility points were never
         *   stored in v2, so there is nothing to recover (see known limitation).
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Room layout shape on project_metadata.
                db.execSQL(
                    "ALTER TABLE `project_metadata` " +
                        "ADD COLUMN `layoutShape` TEXT NOT NULL DEFAULT 'RECTANGULAR'"
                )

                // 2. The 12 element fields v2 dropped on furniture_assets.
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `linkedBaseElementId` TEXT")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `hasBackPanel` INTEGER NOT NULL DEFAULT 1")
                db.execSQL(
                    "ALTER TABLE `furniture_assets` ADD COLUMN `backPanelMaterialType` " +
                        "TEXT NOT NULL DEFAULT 'MDF ميلامين 8 مم'"
                )
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `backGrooveInsetMm` REAL NOT NULL DEFAULT 10.0")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `topStretcherWidthMm` REAL NOT NULL DEFAULT 100.0")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `customBoardThicknessMm` REAL NOT NULL DEFAULT 18.0")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `customAluminumProfileMm` REAL NOT NULL DEFAULT 22.0")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `hasFullSidePanels` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `sidePanelMaterialId` TEXT")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `frontPhotoUri` TEXT")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `sidePhotoUri` TEXT")
                db.execSQL("ALTER TABLE `furniture_assets` ADD COLUMN `customDivisionsCount` INTEGER NOT NULL DEFAULT 0")

                // 3. Link openings to a specific wall row.
                db.execSQL("ALTER TABLE `wall_openings` ADD COLUMN `wallId` TEXT")

                // 4. walls table + backfill one wall per side from the stored dimensions.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `walls` (" +
                        "`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, `side` TEXT NOT NULL, " +
                        "`lengthMm` REAL NOT NULL, `heightMm` REAL NOT NULL, " +
                        "`thicknessMm` REAL NOT NULL DEFAULT 150.0, " +
                        "`cornerAngleDegrees` REAL NOT NULL DEFAULT 90.0, " +
                        "`isEnabled` INTEGER NOT NULL DEFAULT 1, " +
                        "`sortOrder` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`projectId`, `id`), " +
                        "FOREIGN KEY(`projectId`) REFERENCES `project_metadata`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_walls_projectId` ON `walls` (`projectId`)")
                db.execSQL(
                    "INSERT INTO `walls` (`id`, `projectId`, `side`, `lengthMm`, `heightMm`, " +
                        "`thicknessMm`, `cornerAngleDegrees`, `isEnabled`, `sortOrder`) " +
                        "SELECT 'wall_north', `id`, 'NORTH', `roomWidthMm`, `roomHeightMm`, " +
                        "`wallThicknessMm`, 90.0, 1, 0 FROM `project_metadata`"
                )
                db.execSQL(
                    "INSERT INTO `walls` (`id`, `projectId`, `side`, `lengthMm`, `heightMm`, " +
                        "`thicknessMm`, `cornerAngleDegrees`, `isEnabled`, `sortOrder`) " +
                        "SELECT 'wall_east', `id`, 'EAST', `roomDepthMm`, `roomHeightMm`, " +
                        "`wallThicknessMm`, 90.0, 1, 1 FROM `project_metadata`"
                )
                db.execSQL(
                    "INSERT INTO `walls` (`id`, `projectId`, `side`, `lengthMm`, `heightMm`, " +
                        "`thicknessMm`, `cornerAngleDegrees`, `isEnabled`, `sortOrder`) " +
                        "SELECT 'wall_south', `id`, 'SOUTH', `roomWidthMm`, `roomHeightMm`, " +
                        "`wallThicknessMm`, 90.0, 1, 2 FROM `project_metadata`"
                )
                db.execSQL(
                    "INSERT INTO `walls` (`id`, `projectId`, `side`, `lengthMm`, `heightMm`, " +
                        "`thicknessMm`, `cornerAngleDegrees`, `isEnabled`, `sortOrder`) " +
                        "SELECT 'wall_west', `id`, 'WEST', `roomDepthMm`, `roomHeightMm`, " +
                        "`wallThicknessMm`, 90.0, 1, 3 FROM `project_metadata`"
                )

                // 5. wall_utility_points table (created empty — v2 never stored any).
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wall_utility_points` (" +
                        "`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, `wallId` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, `offsetFromWallStartMm` REAL NOT NULL, " +
                        "`elevationFromFloorMm` REAL NOT NULL, `label` TEXT NOT NULL, " +
                        "PRIMARY KEY(`projectId`, `id`), " +
                        "FOREIGN KEY(`projectId`) REFERENCES `project_metadata`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wall_utility_points_projectId` " +
                        "ON `wall_utility_points` (`projectId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wall_utility_points_projectId_wallId` " +
                        "ON `wall_utility_points` (`projectId`, `wallId`)"
                )

                // 6. project_groups table + backfill from element groupIds.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `project_groups` (" +
                        "`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`isLocked` INTEGER NOT NULL DEFAULT 0, " +
                        "`isVisible` INTEGER NOT NULL DEFAULT 1, " +
                        "`sortOrder` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`projectId`, `id`), " +
                        "FOREIGN KEY(`projectId`) REFERENCES `project_metadata`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_groups_projectId` " +
                        "ON `project_groups` (`projectId`)"
                )
                db.execSQL(
                    "INSERT INTO `project_groups` (`id`, `projectId`, `name`, `isLocked`, " +
                        "`isVisible`, `sortOrder`) " +
                        "SELECT DISTINCT `groupId`, `projectId`, 'مجموعة ' || `groupId`, 0, 1, 0 " +
                        "FROM `furniture_assets` WHERE `groupId` IS NOT NULL"
                )

                // 7. Attach existing openings to their derived wall rows.
                db.execSQL(
                    "UPDATE `wall_openings` SET `wallId` = 'wall_' || lower(`wallSide`) " +
                        "WHERE `wallId` IS NULL"
                )
            }
        }

        fun getInstance(context: Context): KitchenDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    KitchenDatabase::class.java,
                    "kitchen_studio_offline.db"
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
