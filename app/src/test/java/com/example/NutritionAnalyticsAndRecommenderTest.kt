package com.example

import com.example.data.local.nutrition.AnalyticsPeriod
import com.example.data.local.nutrition.ConsumptionLogEntity
import com.example.data.local.nutrition.FoodEntity
import com.example.data.local.nutrition.FoodPreferenceEntity
import com.example.data.local.nutrition.MealRecommenderEngine
import com.example.data.local.nutrition.MealTransactionEntity
import com.example.data.local.nutrition.MenuOfferingEntity
import com.example.data.local.nutrition.MenuOfferingWithFood
import com.example.data.local.nutrition.NutritionAnalyticsEngine
import com.example.data.local.nutrition.NutritionSchemaConstants
import com.example.data.local.nutrition.RecommenderSettings
import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MealType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionAnalyticsAndRecommenderTest {

    @Test
    fun daysBetweenJalali_handlesLeapAndNonLeapYearBoundaries() {
        // 1403 is a Jalali leap year (Esfand has 30 days)
        assertEquals(3, FoodBasketDateUtils.daysBetweenJalali("1403/12/28", "1404/01/01"))
        // 1404 is not a Jalali leap year (Esfand has 29 days)
        assertEquals(2, FoodBasketDateUtils.daysBetweenJalali("1404/12/28", "1405/01/01"))
    }

    @Test
    fun expenseSummary_separatesConfirmedPaidFromAnnouncedAndCountsUnpriced() {
        val tx = listOf(
            MealTransactionEntity(
                transactionId = 1L,
                accountUsername = "u1",
                canonicalFoodId = 1L,
                snapshotFoodName = "جوجه کباب",
                snapshotDiningHall = "سلف مرکزی",
                dateJalali = "1405/08/16",
                mealType = MealType.LUNCH.name,
                quantity = 1,
                announcedPriceRials = 180_000L,
                actualPaidRials = 180_000L,
                operationSource = NutritionSchemaConstants.OP_DAILY_SALE_BUY,
                status = NutritionSchemaConstants.TX_PURCHASED,
                clientIdempotencyKey = "k1"
            ),
            MealTransactionEntity(
                transactionId = 2L,
                accountUsername = "u1",
                canonicalFoodId = 2L,
                snapshotFoodName = "قرمه سبزی",
                snapshotDiningHall = "سلف فنی",
                dateJalali = "1405/08/16",
                mealType = MealType.DINNER.name,
                quantity = 1,
                announcedPriceRials = 150_000L,
                actualPaidRials = null, // observed from pre-existing snapshot without credit delta
                operationSource = NutritionSchemaConstants.OP_SERVER_SNAPSHOT_DETECTED,
                status = NutritionSchemaConstants.TX_RESERVED,
                clientIdempotencyKey = "k2"
            )
        )

        val summary = NutritionAnalyticsEngine.computeExpenseSummary(
            period = AnalyticsPeriod.CURRENT_WEEK,
            transactions = tx,
            weeklyBudgetRials = 500_000L,
            todayJalali = "1405/08/16"
        )

        assertEquals(180_000L, summary.confirmedActualSpendRials)
        assertEquals(330_000L, summary.announcedValueRials)
        assertEquals(1, summary.pricedTransactionsCount)
        assertEquals(1, summary.unpricedTransactionsCount)
        assertEquals(180_000L, summary.averagePerPricedMealRials)
    }

    @Test
    fun recommender_givesNeutralScoreToUnratedAndExcludesDisliked() {
        val foodLiked = FoodEntity(canonicalFoodId = 1L, normalizedKey = "kebab_full", displayName = "کباب")
        val foodUnrated = FoodEntity(canonicalFoodId = 2L, normalizedKey = "fesenjan_full", displayName = "فسنجان")
        val foodDisliked = FoodEntity(canonicalFoodId = 3L, normalizedKey = "ash_full", displayName = "آش")

        val offerings = listOf(foodLiked, foodUnrated, foodDisliked).map { food ->
            MenuOfferingWithFood(
                offering = MenuOfferingEntity(
                    offeringId = food.canonicalFoodId,
                    accountUsername = "u1",
                    canonicalFoodId = food.canonicalFoodId,
                    dateJalali = "1405/08/18",
                    dayOfWeekIndex = 2,
                    mealType = MealType.LUNCH.name,
                    diningHallName = "سلف مرکزی",
                    serverSelfId = "1",
                    serverFoodId = "${food.canonicalFoodId}",
                    sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                    announcedPriceRials = 160_000L,
                    isFree = false
                ),
                food = food
            )
        }

        val prefs = mapOf(
            1L to FoodPreferenceEntity(
                accountUsername = "u1",
                canonicalFoodId = 1L,
                personalRating = 5,
                ratingScaleMax = 5,
                sentiment = NutritionSchemaConstants.SENTIMENT_FAVORITE,
                isInPersonalList = true,
                priorityRank = 5
            ),
            3L to FoodPreferenceEntity(
                accountUsername = "u1",
                canonicalFoodId = 3L,
                personalRating = 1,
                ratingScaleMax = 5,
                sentiment = NutritionSchemaConstants.SENTIMENT_DISLIKED,
                isInPersonalList = false,
                priorityRank = 1
            )
        )

        val ranked = MealRecommenderEngine.rankCandidates(
            offerings = offerings,
            preferencesByFoodId = prefs,
            consumedLogs = emptyList(),
            recentPreferredHalls = setOf("سلف مرکزی"),
            settings = RecommenderSettings(excludeDislikedInRecommendations = true),
            referenceDateJalali = "1405/08/16",
            includeExcluded = true
        )

        val active = ranked.filter { it.excludedReason == null }
        val excluded = ranked.filter { it.excludedReason != null }

        assertEquals(2, active.size)
        assertEquals(1, excluded.size)
        assertEquals(3L, excluded.single().canonicalFoodId)

        val unratedResult = active.first { it.canonicalFoodId == 2L }
        assertTrue(unratedResult.isUnrated)
        assertTrue(unratedResult.score > 30.0)
        assertTrue(unratedResult.reasons.contains("بدون امتیاز قبلی"))
    }

    @Test
    fun weeklyPlanPreview_respectsLunchOnlyModeAndGeneratesAdvisorySlots() {
        val foodA = FoodEntity(canonicalFoodId = 10L, normalizedKey = "a_full", displayName = "غذای ناهار")
        val foodB = FoodEntity(canonicalFoodId = 11L, normalizedKey = "b_full", displayName = "غذای شام")
        val offerings = listOf(
            MenuOfferingWithFood(
                offering = MenuOfferingEntity(
                    offeringId = 1L,
                    accountUsername = "u1",
                    canonicalFoodId = 10L,
                    dateJalali = "1405/08/16",
                    dayOfWeekIndex = 0,
                    mealType = MealType.LUNCH.name,
                    diningHallName = "سلف مرکزی",
                    serverSelfId = "1",
                    serverFoodId = "10",
                    sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                    announcedPriceRials = 100_000L,
                    isFree = false
                ),
                food = foodA
            ),
            MenuOfferingWithFood(
                offering = MenuOfferingEntity(
                    offeringId = 2L,
                    accountUsername = "u1",
                    canonicalFoodId = 11L,
                    dateJalali = "1405/08/16",
                    dayOfWeekIndex = 0,
                    mealType = MealType.DINNER.name,
                    diningHallName = "سلف مرکزی",
                    serverSelfId = "1",
                    serverFoodId = "11",
                    sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                    announcedPriceRials = 100_000L,
                    isFree = false
                ),
                food = foodB
            )
        )

        val lunchOnlyPlan = MealRecommenderEngine.buildWeeklyPlanPreview(
            offerings = offerings,
            preferencesByFoodId = emptyMap(),
            consumedLogs = emptyList(),
            recentPreferredHalls = emptySet(),
            settings = RecommenderSettings(),
            isLunchOnlyMode = true,
            todayJalali = "1405/08/16"
        )
        assertEquals(1, lunchOnlyPlan.size)
        assertEquals(MealType.LUNCH, lunchOnlyPlan.single().mealType)
        assertFalse(lunchOnlyPlan.any { it.mealType == MealType.DINNER })
    }
}
