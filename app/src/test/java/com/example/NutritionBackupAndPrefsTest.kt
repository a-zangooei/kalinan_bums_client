package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.UserPreferences
import com.example.data.local.nutrition.CullinanDatabase
import com.example.data.local.nutrition.NutritionBackupManager
import com.example.data.local.nutrition.NutritionSchemaConstants
import com.example.data.local.nutrition.RoomNutritionRepository
import com.example.data.model.MealType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NutritionBackupAndPrefsTest {

    private lateinit var context: Context
    private lateinit var db: CullinanDatabase
    private lateinit var repo: RoomNutritionRepository
    private lateinit var backupManager: NutritionBackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CullinanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = RoomNutritionRepository(db)
        backupManager = NutritionBackupManager(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun backupExportImportRoundTrip_preservesPreferencesAndLogsWithoutSecrets() = runBlocking {
        val food = db.foodCatalogDao().resolveOrCreateCanonicalFood("سبزی پلو با ماهی", "WEEKLY")
        repo.updateFoodPreference(
            accountUsername = "4031001",
            canonicalFoodId = food.canonicalFoodId,
            personalRating = 5,
            ratingScaleMax = 5,
            sentiment = NutritionSchemaConstants.SENTIMENT_FAVORITE,
            isInPersonalList = true,
            priorityRank = 5,
            customCategory = "دریایی",
            personalNote = "خیلی خوشمزه",
            selectedTagNames = listOf("محبوب", "سالم")
        )
        repo.logManualFoodByName(
            accountUsername = "4031001",
            foodName = "سبزی پلو با ماهی",
            dateJalali = "1405/08/16",
            mealType = MealType.LUNCH,
            experienceRating = 5,
            note = "تازه بود"
        )

        val json = backupManager.exportAccountToJson("4031001")
        assertFalse(json.contains("password", ignoreCase = true))
        assertFalse(json.contains("cookie", ignoreCase = true))
        assertFalse(json.contains("ASP.NET_SessionId", ignoreCase = true))
        assertTrue(json.contains("سبزی پلو با ماهی"))

        // Wipe and re-import
        repo.clearAccountData("4031001")
        assertTrue(repo.observeConsumptionLogs("4031001").first().isEmpty())

        val result = backupManager.importAccountFromJson(json)
        assertEquals(1, result.importedPreferencesCount)
        assertEquals(1, result.importedConsumptionLogsCount)

        val restoredProfiles = repo.observeAllFoodProfiles("4031001").first()
        val restored = restoredProfiles.first { it.food.displayName == "سبزی پلو با ماهی" }
        assertEquals(5, restored.preference?.personalRating)
        assertEquals(true, restored.preference?.isInPersonalList)
        assertTrue(restored.tags.any { it.name == "سالم" })
    }

    @Test
    fun keepNutritionDataAcrossLogout_defaultsToTrue_andWipeOnlyAffectsTargetAccount() = runBlocking {
        val prefs = UserPreferences(context)
        assertTrue(prefs.keepNutritionDataAcrossLogout)

        repo.logManualFoodByName("4031001", "قیمه", "1405/08/16", MealType.LUNCH)
        repo.logManualFoodByName("4031002", "کباب", "1405/08/16", MealType.LUNCH)

        repo.clearAccountData("4031001")
        assertTrue(repo.observeConsumptionLogs("4031001").first().isEmpty())
        assertEquals(1, repo.observeConsumptionLogs("4031002").first().size)
    }
}
