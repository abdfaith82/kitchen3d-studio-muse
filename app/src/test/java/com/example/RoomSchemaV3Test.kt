package com.example

import android.content.ContentValues
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.math.Vector3
import com.example.data.local.KitchenDatabase
import com.example.data.local.dao.KitchenProjectDao
import com.example.data.local.relation.ProjectWithAssets
import com.example.domain.model.*
import com.example.domain.repository.KitchenProject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Schema v3 tests: lossless relational save/load (L-shaped room, angled walls,
 * utility points, every element field, group names) and the v2 -> v3 migration.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomSchemaV3Test {

    private lateinit var db: KitchenDatabase
    private lateinit var dao: KitchenProjectDao

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KitchenDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.kitchenProjectDao()
    }

    @After
    @Throws(IOException::class)
    fun closeDb() {
        db.close()
    }

    @Test
    fun testLosslessRoundTripLShapeAngledWallsUtilityPointsAndAllElementFields() = runBlocking {
        val room = RoomStructure(
            widthMm = 4200f,
            depthMm = 3600f,
            heightMm = 2700f,
            wallThicknessMm = 150f,
            layoutShape = RoomLayoutShape.L_SHAPE,
            walls = listOf(
                Wall(
                    id = "wall_north",
                    side = WallSide.NORTH,
                    lengthMm = 4200f,
                    heightMm = 2700f,
                    thicknessMm = 150f,
                    cornerAngleDegrees = 87f,
                    isEnabled = true,
                    openings = listOf(
                        WallOpening("win_north_1", OpeningType.WINDOW, 1500f, 1200f, 1100f, 1000f)
                    ),
                    utilityPoints = listOf(
                        WallUtilityPoint(
                            id = "util_plumb_north",
                            type = UtilityPointType.PLUMBING_DRAIN,
                            offsetFromWallStartMm = 2100f,
                            elevationFromFloorMm = 500f,
                            label = "صرف المجلى"
                        ),
                        WallUtilityPoint(
                            id = "util_elec_north_1",
                            type = UtilityPointType.ELECTRICAL_SOCKET,
                            offsetFromWallStartMm = 950f,
                            elevationFromFloorMm = 1100f,
                            label = "فيش 1"
                        )
                    )
                ),
                Wall(
                    id = "wall_east",
                    side = WallSide.EAST,
                    lengthMm = 3600f,
                    heightMm = 2700f,
                    thicknessMm = 150f,
                    cornerAngleDegrees = 93f,
                    isEnabled = false,
                    utilityPoints = listOf(
                        WallUtilityPoint(
                            id = "util_gas_east",
                            type = UtilityPointType.GAS_OUTLET,
                            offsetFromWallStartMm = 1500f,
                            elevationFromFloorMm = 750f,
                            label = "غاز"
                        )
                    )
                ),
                Wall(
                    id = "wall_south",
                    side = WallSide.SOUTH,
                    lengthMm = 4200f,
                    heightMm = 2700f,
                    thicknessMm = 150f,
                    cornerAngleDegrees = 90f,
                    isEnabled = false,
                    openings = listOf(
                        WallOpening("door_south_1", OpeningType.DOOR, 600f, 900f, 2100f, 0f)
                    )
                ),
                Wall(
                    id = "wall_west",
                    side = WallSide.WEST,
                    lengthMm = 3600f,
                    heightMm = 2700f,
                    thicknessMm = 150f,
                    cornerAngleDegrees = 90f,
                    isEnabled = true,
                    utilityPoints = listOf(
                        WallUtilityPoint(
                            id = "util_vent_west",
                            type = UtilityPointType.VENTILATION_DUCT,
                            offsetFromWallStartMm = 2000f,
                            elevationFromFloorMm = 2150f,
                            label = "شفاط"
                        ),
                        WallUtilityPoint(
                            id = "util_elec_west_1",
                            type = UtilityPointType.ELECTRICAL_SOCKET,
                            offsetFromWallStartMm = 1200f,
                            elevationFromFloorMm = 1100f,
                            label = "فيش فرن"
                        )
                    )
                )
            ),
            floorMaterial = MaterialFinish.PARQUET_OAK_FLOOR,
            wallFinish = MaterialFinish.WHITE_HIGH_GLOSS
        )

        val elements = listOf(
            KitchenElement(
                id = "elem_base_full",
                name = "خزانة أرضية كاملة الحقول",
                type = KitchenElementType.BASE_SINGLE_DOOR,
                position = Vector3(600f, 0f, 300f),
                rotationY = 0f,
                dimensions = Vector3(600f, 850f, 600f),
                material = MaterialFinish.NATURAL_OAK,
                countertopMaterial = MaterialFinish.BLACK_GRANITE,
                isLocked = true,
                isVisible = true,
                groupId = "grp_a",
                hasBackPanel = false,
                backPanelMaterialType = "MDF أبيض 8 مم",
                backGrooveInsetMm = 12f,
                topStretcherWidthMm = 120f,
                customBoardThicknessMm = 16f,
                customAluminumProfileMm = 25f,
                hasFullSidePanels = false,
                sidePanelMaterial = MaterialFinish.WALNUT_DARK,
                frontPhotoUri = "content://photos/front1",
                sidePhotoUri = "content://photos/side1",
                customDivisionsCount = 3
            ),
            KitchenElement(
                id = "elem_wall_linked",
                name = "خزانة علوية مرتبطة",
                type = KitchenElementType.WALL_DOUBLE_DOOR,
                position = Vector3(1300f, 1450f, 175f),
                rotationY = 0f,
                dimensions = Vector3(800f, 720f, 350f),
                material = MaterialFinish.WHITE_HIGH_GLOSS,
                countertopMaterial = null,
                isLocked = false,
                isVisible = false,
                groupId = "grp_a",
                linkedBaseElementId = "elem_base_full"
            ),
            KitchenElement(
                id = "elem_island",
                name = "جزيرة وسطية",
                type = KitchenElementType.ISLAND_COUNTER,
                position = Vector3(2200f, 0f, 2000f),
                rotationY = 90f,
                dimensions = Vector3(1400f, 850f, 900f),
                material = MaterialFinish.CARRARA_MARBLE,
                countertopMaterial = MaterialFinish.BLACK_GRANITE
            )
        )

        val project = KitchenProject(
            id = "proj_v3_l",
            name = "مطبخ L بزوايا",
            room = room,
            elements = elements,
            groups = listOf(
                KitchenGroup(
                    id = "grp_a",
                    name = "مجموعة الخزائن الشمالية",
                    elementIds = listOf("elem_base_full", "elem_wall_linked"),
                    isLocked = true,
                    isVisible = false
                )
            )
        )

        val bundle = ProjectWithAssets.fromDomain(project)
        dao.saveFullProjectWithAssets(
            bundle.metadata, bundle.assets, bundle.openings,
            bundle.walls, bundle.utilityPoints, bundle.groups
        )

        // Raw relational rows were written.
        val stored = dao.getProjectWithAssets("proj_v3_l").first()
        assertNotNull(stored)
        assertEquals(4, stored!!.walls.size)
        assertEquals(5, stored.utilityPoints.size)
        assertEquals(1, stored.groups.size)
        assertEquals(2, stored.openings.size)

        val loaded = stored!!.toDomainProject()

        // Room shape + dimensions.
        assertEquals(RoomLayoutShape.L_SHAPE, loaded.room.layoutShape)
        assertEquals(4200f, loaded.room.widthMm, 0.01f)
        assertEquals(3600f, loaded.room.depthMm, 0.01f)
        assertEquals(2700f, loaded.room.heightMm, 0.01f)

        // Walls: lengths, angles, enabled state.
        val wallsById = loaded.room.walls.associateBy { it.id }
        assertEquals(4, wallsById.size)
        val north = wallsById.getValue("wall_north")
        assertEquals(4200f, north.lengthMm, 0.01f)
        assertEquals(87f, north.cornerAngleDegrees, 0.01f)
        assertTrue(north.isEnabled)
        val east = wallsById.getValue("wall_east")
        assertEquals(3600f, east.lengthMm, 0.01f)
        assertEquals(93f, east.cornerAngleDegrees, 0.01f)
        assertFalse(east.isEnabled)
        val south = wallsById.getValue("wall_south")
        assertFalse(south.isEnabled)
        assertTrue(wallsById.getValue("wall_west").isEnabled)

        // Utility points on several walls, with type/offset/elevation/label.
        assertEquals(2, north.utilityPoints.size)
        val plumbing = north.utilityPoints.find { it.type == UtilityPointType.PLUMBING_DRAIN }
        assertNotNull(plumbing)
        assertEquals(2100f, plumbing!!.offsetFromWallStartMm, 0.01f)
        assertEquals(500f, plumbing.elevationFromFloorMm, 0.01f)
        assertEquals("صرف المجلى", plumbing.label)
        val northSocket = north.utilityPoints.find { it.type == UtilityPointType.ELECTRICAL_SOCKET }
        assertNotNull(northSocket)
        assertEquals(950f, northSocket!!.offsetFromWallStartMm, 0.01f)
        assertEquals(1100f, northSocket.elevationFromFloorMm, 0.01f)
        val gas = east.utilityPoints.single()
        assertEquals(UtilityPointType.GAS_OUTLET, gas.type)
        assertEquals(1500f, gas.offsetFromWallStartMm, 0.01f)
        assertEquals(750f, gas.elevationFromFloorMm, 0.01f)
        assertEquals("غاز", gas.label)
        val westPoints = wallsById.getValue("wall_west").utilityPoints
        assertEquals(2, westPoints.size)
        assertTrue(westPoints.any { it.type == UtilityPointType.VENTILATION_DUCT && it.elevationFromFloorMm == 2150f })

        // Openings stay attached to their own wall.
        val northOpening = north.openings.single()
        assertEquals(OpeningType.WINDOW, northOpening.type)
        assertEquals(1500f, northOpening.offsetMm, 0.01f)
        assertEquals(1200f, northOpening.widthMm, 0.01f)
        assertEquals(1100f, northOpening.heightMm, 0.01f)
        assertEquals(1000f, northOpening.sillHeightMm, 0.01f)
        assertEquals(OpeningType.DOOR, south.openings.single().type)

        // Elements: every field, including the 12 previously dropped ones.
        val elemsById = loaded.elements.associateBy { it.id }
        assertEquals(3, elemsById.size)
        val base = elemsById.getValue("elem_base_full")
        assertEquals("خزانة أرضية كاملة الحقول", base.name)
        assertEquals(KitchenElementType.BASE_SINGLE_DOOR, base.type)
        assertEquals(LayerType.BASE_CABINETS, base.layer)
        assertEquals(600f, base.position.x, 0.01f)
        assertEquals(0f, base.position.y, 0.01f)
        assertEquals(300f, base.position.z, 0.01f)
        assertEquals(0f, base.rotationY, 0.01f)
        assertEquals(600f, base.dimensions.x, 0.01f)
        assertEquals(850f, base.dimensions.y, 0.01f)
        assertEquals(600f, base.dimensions.z, 0.01f)
        assertEquals(MaterialFinish.NATURAL_OAK, base.material)
        assertEquals(MaterialFinish.BLACK_GRANITE, base.countertopMaterial)
        assertTrue(base.isLocked)
        assertTrue(base.isVisible)
        assertEquals("grp_a", base.groupId)
        assertNull(base.linkedBaseElementId)
        assertFalse(base.hasBackPanel)
        assertEquals("MDF أبيض 8 مم", base.backPanelMaterialType)
        assertEquals(12f, base.backGrooveInsetMm, 0.01f)
        assertEquals(120f, base.topStretcherWidthMm, 0.01f)
        assertEquals(16f, base.customBoardThicknessMm, 0.01f)
        assertEquals(25f, base.customAluminumProfileMm, 0.01f)
        assertFalse(base.hasFullSidePanels)
        assertEquals(MaterialFinish.WALNUT_DARK, base.sidePanelMaterial)
        assertEquals("content://photos/front1", base.frontPhotoUri)
        assertEquals("content://photos/side1", base.sidePhotoUri)
        assertEquals(3, base.customDivisionsCount)

        val wallCab = elemsById.getValue("elem_wall_linked")
        assertEquals("elem_base_full", wallCab.linkedBaseElementId)
        assertFalse(wallCab.isVisible)
        assertEquals("grp_a", wallCab.groupId)
        assertNull(wallCab.countertopMaterial)

        val island = elemsById.getValue("elem_island")
        assertEquals(90f, island.rotationY, 0.01f)
        assertEquals(MaterialFinish.CARRARA_MARBLE, island.material)
        assertNull(island.groupId)

        // Groups: stored name + lock/visibility survive (no placeholder rename).
        assertEquals(1, loaded.groups.size)
        val group = loaded.groups.single()
        assertEquals("grp_a", group.id)
        assertEquals("مجموعة الخزائن الشمالية", group.name)
        assertTrue(group.isLocked)
        assertFalse(group.isVisible)
        assertEquals(listOf("elem_base_full", "elem_wall_linked"), group.elementIds.sorted())
    }

    @Test
    fun testMigrationV2ToV3PreservesStoredData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(MIGRATION_DB_NAME)

        // Build a real v2 database on disk with the v2 schema, then insert v2 rows.
        val v2Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(MIGRATION_DB_NAME)
                .callback(V2Callback)
                .build()
        )
        val v2db = v2Helper.writableDatabase
        insertV2Project(v2db)
        v2db.close()
        v2Helper.close()

        // Open with Room v3: MIGRATION_2_3 must run and the schema must validate.
        val migratedDb = Room.databaseBuilder(context, KitchenDatabase::class.java, MIGRATION_DB_NAME)
            .addMigrations(KitchenDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            val migratedRaw = migratedDb.kitchenProjectDao()
                .getProjectWithAssets("proj_mig_v2").first()
            assertNotNull(migratedRaw)
            val migrated = migratedRaw!!

            // Stored metadata survives; new layoutShape defaults to rectangular.
            assertEquals("مطبخ قديم", migrated.metadata.name)
            assertEquals("RECTANGULAR", migrated.metadata.layoutShape)
            assertEquals(5000f, migrated.metadata.roomWidthMm, 0.01f)
            assertEquals(4000f, migrated.metadata.roomDepthMm, 0.01f)
            assertEquals(2800f, migrated.metadata.roomHeightMm, 0.01f)
            assertEquals(200f, migrated.metadata.wallThicknessMm, 0.01f)

            // Walls derived from the stored dimensions (v2 could only be rectangular).
            assertEquals(4, migrated.walls.size)
            val wallsBySide = migrated.walls.associateBy { it.side }
            assertEquals(5000f, wallsBySide.getValue("NORTH").lengthMm, 0.01f)
            assertEquals(4000f, wallsBySide.getValue("EAST").lengthMm, 0.01f)
            assertEquals(5000f, wallsBySide.getValue("SOUTH").lengthMm, 0.01f)
            assertEquals(4000f, wallsBySide.getValue("WEST").lengthMm, 0.01f)
            assertTrue(migrated.walls.all { it.cornerAngleDegrees == 90f && it.isEnabled })

            // Elements + groupId survive; new columns take domain defaults.
            assertEquals(2, migrated.furnitureAssets.size)
            val grouped = migrated.furnitureAssets.find { it.id == "elem_mig_1" }!!
            assertEquals("grp_old", grouped.groupId)
            assertEquals("خزانة قديمة", grouped.name)
            assertNull(grouped.linkedBaseElementId)
            assertTrue(grouped.hasBackPanel)
            assertEquals("MDF ميلامين 8 مم", grouped.backPanelMaterialType)
            assertEquals(0, grouped.customDivisionsCount)

            // Groups backfilled from stored groupIds; openings attached to walls.
            assertEquals(1, migrated.groups.size)
            assertEquals("grp_old", migrated.groups.single().id)
            assertEquals("مجموعة grp_old", migrated.groups.single().name)
            assertEquals(1, migrated.openings.size)
            assertEquals("wall_north", migrated.openings.single().wallId)
            assertEquals("WINDOW", migrated.openings.single().openingType)

            // No utility points existed in v2, so none are invented.
            assertTrue(migrated.utilityPoints.isEmpty())

            // Domain view of the migrated project is the old rectangular room.
            val domain = migrated.toDomainProject()
            assertEquals(RoomLayoutShape.RECTANGULAR, domain.room.layoutShape)
            assertEquals(4, domain.room.walls.size)
            assertEquals(2, domain.elements.size)
            assertEquals(1, domain.groups.size)
        } finally {
            migratedDb.close()
            context.deleteDatabase(MIGRATION_DB_NAME)
        }
    }

    companion object {
        private const val MIGRATION_DB_NAME = "migration-test-v2v3.db"

        /**
         * Recreates the exact v2 schema (version 2 entities) so the test can
         * prove MIGRATION_2_3 upgrades a real on-disk v2 database.
         */
        private val V2Callback = object : SupportSQLiteOpenHelper.Callback(2) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `project_metadata` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`isCurrentActive` INTEGER NOT NULL DEFAULT 1, " +
                        "`roomWidthMm` REAL NOT NULL DEFAULT 4200.0, " +
                        "`roomDepthMm` REAL NOT NULL DEFAULT 3600.0, " +
                        "`roomHeightMm` REAL NOT NULL DEFAULT 2700.0, " +
                        "`wallThicknessMm` REAL NOT NULL DEFAULT 150.0, " +
                        "`floorMaterialId` TEXT NOT NULL DEFAULT 'floor_parquet', " +
                        "`wallFinishId` TEXT NOT NULL DEFAULT 'white_gloss', " +
                        "`cameraMode` TEXT NOT NULL DEFAULT 'ORBIT', " +
                        "`cameraEyeX` REAL NOT NULL DEFAULT 2500.0, " +
                        "`cameraEyeY` REAL NOT NULL DEFAULT 1600.0, " +
                        "`cameraEyeZ` REAL NOT NULL DEFAULT 2500.0, " +
                        "`cameraTargetX` REAL NOT NULL DEFAULT 2500.0, " +
                        "`cameraTargetY` REAL NOT NULL DEFAULT 850.0, " +
                        "`cameraTargetZ` REAL NOT NULL DEFAULT 2500.0, " +
                        "`cameraYawDegrees` REAL NOT NULL DEFAULT 35.0, " +
                        "`cameraPitchDegrees` REAL NOT NULL DEFAULT 30.0, " +
                        "`cameraZoomFactor` REAL NOT NULL DEFAULT 1.0, " +
                        "`cameraPanX` REAL NOT NULL DEFAULT 0.0, " +
                        "`cameraPanY` REAL NOT NULL DEFAULT 0.0, " +
                        "`walkEyeHeightMm` REAL NOT NULL DEFAULT 1600.0, " +
                        "`walkPosX` REAL NOT NULL DEFAULT 2100.0, " +
                        "`walkPosY` REAL NOT NULL DEFAULT 1600.0, " +
                        "`walkPosZ` REAL NOT NULL DEFAULT 1800.0, " +
                        "`walkLookYaw` REAL NOT NULL DEFAULT 0.0, " +
                        "`walkLookPitch` REAL NOT NULL DEFAULT 0.0, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `furniture_assets` (" +
                        "`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`typeCode` TEXT NOT NULL, `category` TEXT NOT NULL, `layer` TEXT NOT NULL, " +
                        "`posX` REAL NOT NULL, `posY` REAL NOT NULL, `posZ` REAL NOT NULL, " +
                        "`dimWidthMm` REAL NOT NULL, `dimHeightMm` REAL NOT NULL, " +
                        "`dimDepthMm` REAL NOT NULL, `rotationY` REAL NOT NULL, " +
                        "`materialId` TEXT NOT NULL, `countertopMaterialId` TEXT, " +
                        "`isLocked` INTEGER NOT NULL DEFAULT 0, " +
                        "`isVisible` INTEGER NOT NULL DEFAULT 1, `groupId` TEXT, " +
                        "`sortOrder` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`projectId`) REFERENCES `project_metadata`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_furniture_assets_projectId` " +
                        "ON `furniture_assets` (`projectId`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wall_openings` (" +
                        "`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, " +
                        "`wallSide` TEXT NOT NULL, `openingType` TEXT NOT NULL, " +
                        "`offsetMm` REAL NOT NULL, `widthMm` REAL NOT NULL, " +
                        "`heightMm` REAL NOT NULL, `sillHeightMm` REAL NOT NULL, " +
                        "PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`projectId`) REFERENCES `project_metadata`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wall_openings_projectId` " +
                        "ON `wall_openings` (`projectId`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `project_autosave_snapshots` (" +
                        "`snapshotId` TEXT NOT NULL, `projectId` TEXT NOT NULL, " +
                        "`projectName` TEXT NOT NULL, `serializedStateJson` TEXT NOT NULL, " +
                        "`roomWidthMm` REAL NOT NULL, `roomDepthMm` REAL NOT NULL, " +
                        "`roomHeightMm` REAL NOT NULL, " +
                        "`wallThicknessMm` REAL NOT NULL DEFAULT 150.0, " +
                        "`furnitureCount` INTEGER NOT NULL, " +
                        "`stateChecksumCrc32` INTEGER NOT NULL, " +
                        "`payloadSizeBytes` INTEGER NOT NULL, " +
                        "`intervalSeconds` INTEGER NOT NULL, `triggerType` TEXT NOT NULL, " +
                        "`savedAtTimestamp` INTEGER NOT NULL, PRIMARY KEY(`snapshotId`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_project_autosave_snapshots_projectId_savedAtTimestamp` " +
                        "ON `project_autosave_snapshots` (`projectId`, `savedAtTimestamp`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS room_master_table " +
                        "(id INTEGER PRIMARY KEY, identity_hash TEXT)"
                )
                db.execSQL(
                    "INSERT INTO room_master_table (id, identity_hash) " +
                        "VALUES(42, 'v2-test-hash')"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        private fun insertV2Project(db: SupportSQLiteDatabase) {
            val meta = ContentValues().apply {
                put("id", "proj_mig_v2")
                put("name", "مطبخ قديم")
                put("createdAt", 1000L)
                put("updatedAt", 2000L)
                put("isCurrentActive", 1)
                put("roomWidthMm", 5000f)
                put("roomDepthMm", 4000f)
                put("roomHeightMm", 2800f)
                put("wallThicknessMm", 200f)
                put("floorMaterialId", "floor_slate")
                put("wallFinishId", "charcoal_matte")
                put("cameraMode", "ORBIT")
                put("cameraEyeX", 2500f)
                put("cameraEyeY", 1600f)
                put("cameraEyeZ", 2500f)
                put("cameraTargetX", 2500f)
                put("cameraTargetY", 850f)
                put("cameraTargetZ", 2500f)
                put("cameraYawDegrees", 35f)
                put("cameraPitchDegrees", 30f)
                put("cameraZoomFactor", 1.0f)
                put("cameraPanX", 0f)
                put("cameraPanY", 0f)
                put("walkEyeHeightMm", 1600f)
                put("walkPosX", 2100f)
                put("walkPosY", 1600f)
                put("walkPosZ", 1800f)
                put("walkLookYaw", 0f)
                put("walkLookPitch", 0f)
            }
            db.insert("project_metadata", 0, meta)

            val asset1 = ContentValues().apply {
                put("id", "elem_mig_1")
                put("projectId", "proj_mig_v2")
                put("name", "خزانة قديمة")
                put("typeCode", "BASE_SINGLE_DOOR")
                put("category", "BASE_CABINET")
                put("layer", "BASE_CABINETS")
                put("posX", 600f)
                put("posY", 0f)
                put("posZ", 300f)
                put("dimWidthMm", 600f)
                put("dimHeightMm", 850f)
                put("dimDepthMm", 600f)
                put("rotationY", 0f)
                put("materialId", "oak")
                put("isLocked", 0)
                put("isVisible", 1)
                put("groupId", "grp_old")
                put("sortOrder", 0)
            }
            db.insert("furniture_assets", 0, asset1)

            val asset2 = ContentValues().apply {
                put("id", "elem_mig_2")
                put("projectId", "proj_mig_v2")
                put("name", "خزانة علوية قديمة")
                put("typeCode", "WALL_DOUBLE_DOOR")
                put("category", "WALL_CABINET")
                put("layer", "WALL_CABINETS")
                put("posX", 1200f)
                put("posY", 1450f)
                put("posZ", 175f)
                put("dimWidthMm", 800f)
                put("dimHeightMm", 720f)
                put("dimDepthMm", 350f)
                put("rotationY", 0f)
                put("materialId", "white_gloss")
                put("isLocked", 0)
                put("isVisible", 1)
                put("sortOrder", 1)
            }
            db.insert("furniture_assets", 0, asset2)

            val opening = ContentValues().apply {
                put("id", "win_mig_1")
                put("projectId", "proj_mig_v2")
                put("wallSide", "NORTH")
                put("openingType", "WINDOW")
                put("offsetMm", 1500f)
                put("widthMm", 1200f)
                put("heightMm", 1000f)
                put("sillHeightMm", 1000f)
            }
            db.insert("wall_openings", 0, opening)
        }
    }
}
