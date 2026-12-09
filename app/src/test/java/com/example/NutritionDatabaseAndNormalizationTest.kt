package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import com.example.data.local.nutrition.CullinanDatabase
import com.example.data.local.nutrition.NutritionMigrations
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.NutritionSchemaConstants
import com.example.data.local.nutrition.NutritionSyncCoordinator
import com.example.data.local.nutrition.RoomNutritionRepository
import com.example.data.model.DailySaleFoodOption
import com.example.data.model.DailySaleMeal
import com.example.data.model.DailySalePurchaseOutcome
import com.example.data.model.DailySaleRow
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.DailySaleSelfOption
import com.example.data.model.DailySaleState
import com.example.data.model.DayMenu
import com.example.data.model.FoodOption
import com.example.data.model.MealItem
import com.example.data.model.MealType
import com.example.data.model.ReservationStatus
import com.example.data.model.SelfOption
import com.example.data.model.WeeklyMenu
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NutritionDatabaseAndNormalizationTest {

    private lateinit var db: CullinanDatabase
    private lateinit var repo: RoomNutritionRepository
    private lateinit var sync: NutritionSyncCoordinator

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CullinanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = RoomNutritionRepository(db)
        sync = NutritionSyncCoordinator(db, null, repo)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun canonicalNormalization_mergesVariantsAndSplitsHalfPortion() {
        val k1 = FoodNormalizationUtil.buildCanonicalFoodKey("چلو\u200Cكباب كوبيده (180,000 ریال)")
        val k2 = FoodNormalizationUtil.buildCanonicalFoodKey("چلو کباب کوبیده")
        val kHalf = FoodNormalizationUtil.buildCanonicalFoodKey("چلو کباب کوبیده (نیم پرس)")

        assertEquals(k1.normalizedKey, k2.normalizedKey)
        assertNotEquals(k1.normalizedKey, kHalf.normalizedKey)
        assertTrue(kHalf.isHalfPortion)
        assertTrue(kHalf.normalizedKey.endsWith("_half"))
        assertTrue(k1.normalizedKey.endsWith("_full"))
    }

    @Test
    fun multiAccountIsolation_separatesOfferingsTransactionsAndPreferences() = runBlocking {
        val menuA = sampleWeeklyMenu(
            studentNumber = "4031001",
            studentName = "کاربر الف",
            date = "1405/08/16",
            foodName = "زرشک پلو با مرغ",
            priceRials = 180_000L,
            status = ReservationStatus.RESERVED
        )
        val menuB = sampleWeeklyMenu(
            studentNumber = "4031002",
            studentName = "کاربر ب",
            date = "1405/08/16",
            foodName = "قورمه سبزی",
            priceRials = 150_000L,
            status = ReservationStatus.RESERVED
        )

        sync.syncWeeklyMenuSuspending("4031001", menuA)
        sync.syncWeeklyMenuSuspending("4031002", menuB)

        val profiles = repo.getAllProfiles()
        assertEquals(2, profiles.size)

        val txA = repo.observeTransactions("4031001").first()
        val txB = repo.observeTransactions("4031002").first()
        assertEquals(1, txA.size)
        assertEquals(1, txB.size)
        assertEquals("زرشک پلو با مرغ", txA.first().snapshotFoodName)
        assertEquals("قورمه سبزی", txB.first().snapshotFoodName)

        // Personal preference for user A does not leak to user B
        repo.updateFoodPreference(
            accountUsername = "4031001",
            canonicalFoodId = txA.first().canonicalFoodId,
            personalRating = 5,
            ratingScaleMax = 5,
            sentiment = NutritionSchemaConstants.SENTIMENT_FAVORITE,
            isInPersonalList = true,
            priorityRank = 5,
            customCategory = null,
            personalNote = "عالی",
            selectedTagNames = listOf("محبوب")
        )

        val foodProfilesA = repo.observeAllFoodProfiles("4031001").first()
        val foodProfilesB = repo.observeAllFoodProfiles("4031002").first()
        assertEquals(5, foodProfilesA.first { it.food.canonicalFoodId == txA.first().canonicalFoodId }.preference?.personalRating)
        assertNull(foodProfilesB.first { it.food.canonicalFoodId == txA.first().canonicalFoodId }.preference)
    }

    @Test
    fun uncertainTimeout_reconcilesIdempotentlyToPurchasedWithoutDuplicates() = runBlocking {
        val foodOpt = DailySaleFoodOption(
            id = "food_99",
            rawLabel = "چلو جوجه کباب (200,000 ریال)",
            name = "چلو جوجه کباب",
            priceRials = 200_000L,
            isHalfPortion = false
        )
        val openRow = DailySaleRow(
            meal = DailySaleMeal.LUNCH,
            status = DailySaleRowStatus.OPEN,
            selfOptions = listOf(DailySaleSelfOption("s1", "سلف مرکزی")),
            selectedSelfId = "s1",
            foodOptions = listOf(foodOpt),
            selectedFoodId = "food_99",
            countOptions = listOf("1"),
            selectedCount = "1",
            calorie = 680,
            buyAmountRials = 0L
        )
        val stateBefore = DailySaleState(
            dateJalali = "1405/08/16",
            creditRialsSigned = 500_000L,
            rows = listOf(openRow)
        )

        sync.onDailySalePurchaseOutcomeSuspending(
            user = "4031001",
            stateBefore = stateBefore,
            rowBefore = openRow,
            selectedFood = foodOpt,
            quantity = 1,
            outcome = null,
            isUncertain = true
        )

        val afterTimeout = repo.observeTransactions("4031001").first()
        assertEquals(1, afterTimeout.size)
        assertEquals(NutritionSchemaConstants.TX_UNCERTAIN, afterTimeout.first().status)
        assertNull(afterTimeout.first().actualPaidRials)

        // Later reload confirms server actually completed purchase at 200,000 Rials
        val purchasedState = stateBefore.copy(
            creditRialsSigned = 300_000L,
            rows = listOf(
                openRow.copy(
                    status = DailySaleRowStatus.PURCHASED,
                    buyAmountRials = 200_000L
                )
            )
        )
        sync.syncDailySaleStateSuspending("4031001", purchasedState)

        val afterReconcile = repo.observeTransactions("4031001").first()
        assertEquals(1, afterReconcile.size)
        assertEquals(NutritionSchemaConstants.TX_PURCHASED, afterReconcile.first().status)
        assertEquals(200_000L, afterReconcile.first().actualPaidRials)
    }

    @Test
    fun reservationStatusAndConsumptionStayStrictlySeparated() = runBlocking {
        val menu = sampleWeeklyMenu(
            studentNumber = "4031001",
            studentName = "دانشجو",
            date = "1405/08/16",
            foodName = "عدس پلو",
            priceRials = 120_000L,
            status = ReservationStatus.RESERVED
        )
        sync.syncWeeklyMenuSuspending("4031001", menu)

        val tx = repo.observeTransactions("4031001").first().single()
        val initialLogs = repo.observeConsumptionLogs("4031001").first()
        // Regular RESERVED does NOT auto-log consumption!
        assertTrue(initialLogs.isEmpty())

        // Mark explicitly as "reserved but not consumed"
        repo.logConsumption(
            accountUsername = "4031001",
            canonicalFoodId = tx.canonicalFoodId,
            dateJalali = tx.dateJalali,
            mealType = MealType.LUNCH,
            wasConsumed = false,
            linkedTransactionId = tx.transactionId
        )
        // Plus add a manual unreserved lunch on another day
        repo.logManualFoodByName(
            accountUsername = "4031001",
            foodName = "ماکارونی",
            dateJalali = "1405/08/17",
            mealType = MealType.DINNER,
            experienceRating = 4,
            note = "خوشمزه"
        )

        val logs = repo.observeConsumptionLogs("4031001").first()
        assertEquals(2, logs.size)
        assertNotNull(logs.firstOrNull { !it.log.wasConsumed && it.log.linkedTransactionId == tx.transactionId })
        assertNotNull(logs.firstOrNull { it.log.wasConsumed && it.log.linkedTransactionId == null && it.food.displayName == "ماکارونی" })
    }

    @Test
    fun roomSchema_version1MatchesExportedAssetAndPersistentDbSurvivesRestart(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val schemaStream = javaClass.classLoader?.getResourceAsStream(
            "com.example.data.local.nutrition.CullinanDatabase/1.json"
        )
        assertNotNull("Exported Room v1 schema JSON must exist on test classpath", schemaStream)
        val schemaJson = schemaStream!!.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val dbObj = JSONObject(schemaJson).getJSONObject("database")
        val version = dbObj.getInt("version")
        val identityHash = dbObj.getString("identityHash")
        val entities = dbObj.getJSONArray("entities")
        assertEquals(1, version)
        assertEquals(10, entities.length())

        // Pre-create SQLite database directly from exported 1.json schema DDL to verify exact Room integrity match
        val dbName = "persistent_restart_verify.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { rawDb ->
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val tableName = entity.getString("tableName")
                val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
                rawDb.execSQL(createSql)
                val indices = entity.optJSONArray("indices")
                if (indices != null) {
                    for (j in 0 until indices.length()) {
                        val idxSql = indices.getJSONObject(j)
                            .getString("createSql")
                            .replace("\${TABLE_NAME}", tableName)
                        rawDb.execSQL(idxSql)
                    }
                }
            }
            rawDb.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            rawDb.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '$identityHash')")
            rawDb.version = version
        }

        val db1 = Room.databaseBuilder(context, CullinanDatabase::class.java, dbName)
            .addMigrations(*NutritionMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo1 = RoomNutritionRepository(db1)
        val sync1 = NutritionSyncCoordinator(db1, null, repo1)

        val menuInitial = sampleWeeklyMenu(
            studentNumber = "4031999",
            studentName = "دانشجو تست",
            date = "1405/08/16",
            foodName = "زرشک پلو با مرغ",
            priceRials = 180_000L,
            status = ReservationStatus.RESERVED
        )
        sync1.syncWeeklyMenuSuspending("4031999", menuInitial)
        val foodId = repo1.observeTransactions("4031999").first().single().canonicalFoodId
        repo1.updateFoodPreference(
            accountUsername = "4031999",
            canonicalFoodId = foodId,
            personalRating = 5,
            ratingScaleMax = 5,
            sentiment = NutritionSchemaConstants.SENTIMENT_FAVORITE,
            isInPersonalList = true,
            priorityRank = 5,
            customCategory = "مرغی",
            personalNote = "یادداشت ماندگار",
            selectedTagNames = listOf("محبوب")
        )
        db1.close()

        // Reopen database cleanly as after app restart and re-sync menu
        val db2 = Room.databaseBuilder(context, CullinanDatabase::class.java, dbName)
            .addMigrations(*NutritionMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo2 = RoomNutritionRepository(db2)
        val sync2 = NutritionSyncCoordinator(db2, null, repo2)

        sync2.syncWeeklyMenuSuspending("4031999", menuInitial)

        val restoredProfile = repo2.observeAllFoodProfiles("4031999").first()
            .first { it.food.canonicalFoodId == foodId }
        assertEquals(5, restoredProfile.preference?.personalRating)
        assertEquals("یادداشت ماندگار", restoredProfile.preference?.personalNote)
        assertEquals(1, repo2.observeTransactions("4031999").first().size)
        assertEquals(1, repo2.observeOfferingsForDate("4031999", "1405/08/16").first().size)

        db2.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun cancelAndReReserveDifferentFood_updatesSnapshotFoodNameAndPriceWithoutStaleFields() = runBlocking {
        val firstMenu = sampleWeeklyMenu(
            studentNumber = "4031001",
            studentName = "دانشجو",
            date = "1405/08/16",
            foodName = "عدس پلو",
            priceRials = 120_000L,
            status = ReservationStatus.RESERVED
        )
        sync.syncWeeklyMenuSuspending("4031001", firstMenu)

        val cancelledMenu = sampleWeeklyMenu(
            studentNumber = "4031001",
            studentName = "دانشجو",
            date = "1405/08/16",
            foodName = "عدس پلو",
            priceRials = 120_000L,
            status = ReservationStatus.NOT_RESERVED
        )
        sync.syncWeeklyMenuSuspending("4031001", cancelledMenu)
        val afterCancel = repo.observeTransactions("4031001").first().single()
        assertEquals(NutritionSchemaConstants.TX_CANCELLED, afterCancel.status)
        assertEquals(0L, afterCancel.actualPaidRials)

        val secondMenu = sampleWeeklyMenu(
            studentNumber = "4031001",
            studentName = "دانشجو",
            date = "1405/08/16",
            foodName = "چلوکباب کوبیده",
            priceRials = 220_000L,
            status = ReservationStatus.RESERVED
        )
        sync.syncWeeklyMenuSuspending("4031001", secondMenu)

        val txList = repo.observeTransactions("4031001").first()
        assertEquals(1, txList.size)
        val updatedTx = txList.single()
        assertEquals(NutritionSchemaConstants.TX_RESERVED, updatedTx.status)
        assertEquals("چلوکباب کوبیده", updatedTx.snapshotFoodName)
        assertEquals(220_000L, updatedTx.announcedPriceRials)
        assertNull(updatedTx.actualPaidRials)
    }

    private fun sampleWeeklyMenu(
        studentNumber: String,
        studentName: String,
        date: String,
        foodName: String,
        priceRials: Long,
        status: ReservationStatus
    ): WeeklyMenu {
        return WeeklyMenu(
            weekDateRange = "$date الی $date",
            studentName = studentName,
            studentNumber = studentNumber,
            creditText = "500,000 ریال",
            creditValueRials = 500_000L,
            days = listOf(
                DayMenu(
                    dayIndex = 0,
                    dayName = "شنبه",
                    dateJalali = date,
                    isToday = true,
                    meals = mapOf(
                        MealType.LUNCH to listOf(
                            MealItem(
                                id = "meal_0_lunch",
                                mealType = MealType.LUNCH,
                                dayIndex = 0,
                                foodName = foodName,
                                diningHall = "سلف مرکزی",
                                selectedSelfId = "s1",
                                selectedFoodId = "f1",
                                priceRials = priceRials,
                                priceFormatted = FoodNormalizationUtil.formatRials(priceRials),
                                calories = 600,
                                status = status,
                                count = 1,
                                isEditable = true,
                                availableFoodOptions = listOf(FoodOption("f1", foodName, priceRials)),
                                availableSelfOptions = listOf(SelfOption("s1", "سلف مرکزی"))
                            )
                        )
                    )
                )
            )
        )
    }
}
