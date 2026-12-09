package com.example.data.local.nutrition

import androidx.compose.runtime.Immutable
import com.example.data.model.MealType
import com.example.data.model.WeeklyMenu

enum class AnalyticsPeriod(val titlePersian: String, val lookbackDays: Int?) {
    CURRENT_WEEK("هفته جاری", 7),
    LAST_30_DAYS("۳۰ روز اخیر", 30),
    ALL_TIME("کل سوابق", null)
}

enum class TasteDriftStatus(val titlePersian: String) {
    IMPROVING("رو به بهبود"),
    DECLINING("کاهش رضایت اخیر"),
    STABLE("پایدار")
}

@Immutable
data class CanonicalFoodProfile(
    val food: FoodEntity,
    val preference: FoodPreferenceEntity?,
    val tags: List<FoodTagEntity>,
    val totalConsumedCount: Int,
    val totalReservedOrPurchasedCount: Int,
    val lastConsumedDateJalali: String?,
    val averageRepeatIntervalDays: Double?,
    val averageExperienceRating: Double?,
    val tasteDrift: TasteDriftStatus,
    val latestAnnouncedPriceRials: Long?,
    val knownDiningHalls: List<String>
)

@Immutable
data class TodayMealSummaryItem(
    val mealType: MealType,
    val titlePersian: String,
    val foodName: String?,
    val canonicalFoodId: Long?,
    val diningHall: String?,
    val announcedPriceRials: Long?,
    val actualPaidRials: Long?,
    val reservationStatusLabel: String?,
    val isReservedOrPurchased: Boolean,
    val isInBasket: Boolean,
    val consumptionStateLabel: String?,
    val wasConsumed: Boolean?,
    val calories: Int?
)

@Immutable
data class TodayWidgetSnapshot(
    val accountUsername: String,
    val studentDisplayName: String,
    val todayDateJalali: String,
    val dayNamePersian: String,
    val isLocalStudentOnly: Boolean,
    val hasCachedTodayMenu: Boolean,
    val lastSyncedAtMs: Long?,
    val meals: List<TodayMealSummaryItem>
)

@Immutable
data class HistoryMealEntry(
    val transaction: MealTransactionEntity?,
    val consumptionLogs: List<ConsumptionLogEntity>,
    val foodDisplayName: String,
    val canonicalFoodId: Long,
    val mealType: String,
    val dateJalali: String,
    val diningHall: String,
    val reservationStatusLabel: String,
    val consumptionStatusLabel: String
)

@Immutable
data class DailySpendPoint(
    val dateJalali: String,
    val confirmedSpendRials: Long,
    val announcedValueRials: Long,
    val unpricedCount: Int
)

@Immutable
data class MealSpendSummary(
    val mealType: MealType,
    val confirmedSpendRials: Long,
    val announcedValueRials: Long,
    val unpricedCount: Int,
    val itemCount: Int
)

@Immutable
data class HallSpendSummary(
    val diningHall: String,
    val confirmedSpendRials: Long,
    val announcedValueRials: Long,
    val unpricedCount: Int,
    val itemCount: Int
)

@Immutable
data class ExpenseSummary(
    val period: AnalyticsPeriod,
    val fromDateJalali: String,
    val toDateJalali: String,
    val confirmedActualSpendRials: Long,
    val announcedValueRials: Long,
    val unpricedTransactionsCount: Int,
    val pricedTransactionsCount: Int,
    val cancelledTransactionsCount: Int,
    val uncertainTransactionsCount: Int,
    val averagePerPricedMealRials: Long?,
    val weeklyBudgetRials: Long?,
    val breakdownByMeal: List<MealSpendSummary>,
    val breakdownByHall: List<HallSpendSummary>,
    val dailyPoints: List<DailySpendPoint>
)

@Immutable
data class FoodFrequencyStat(
    val canonicalFoodId: Long,
    val displayName: String,
    val count: Int,
    val personalRating: Int?,
    val averageRepeatDays: Double?
)

@Immutable
data class HabitAnalyticsSummary(
    val period: AnalyticsPeriod,
    val totalConsumedMeals: Int,
    val totalReservedOrPurchasedMeals: Int,
    val reservedButNotConsumedCount: Int,
    val loggedWithoutReservationCount: Int,
    val reservationFulfillmentPercent: Int?,
    val uniqueFoodsConsumedCount: Int,
    val diversityIndexPercent: Int,
    val mealDistribution: Map<MealType, Int>,
    val mostConsumedFoods: List<FoodFrequencyStat>,
    val leastConsumedFoods: List<FoodFrequencyStat>,
    val highestRatedFoods: List<FoodFrequencyStat>,
    val lowestRatedFoods: List<FoodFrequencyStat>,
    val untriedCatalogFoods: List<FoodEntity>
)

@Immutable
data class RecommendedFoodCandidate(
    val canonicalFoodId: Long,
    val displayName: String,
    val diningHall: String,
    val dateJalali: String,
    val mealType: MealType,
    val announcedPriceRials: Long,
    val score: Double,
    val isUnrated: Boolean,
    val personalRating: Int?,
    val ratingScaleMax: Int,
    val daysSinceLastConsumed: Int?,
    val reasons: List<String>,
    val excludedReason: String? = null
)

@Immutable
data class PlannedMealPreview(
    val dateJalali: String,
    val dayNamePersian: String,
    val mealType: MealType,
    val recommended: RecommendedFoodCandidate,
    val alternativeCount: Int
)

@Immutable
data class OfflineCachedWeekSummary(
    val weekStartJalali: String,
    val weekEndJalali: String,
    val label: String,
    val cachedDaysCount: Int
)

data class OfflineWeeklyMenuResult(
    val menu: WeeklyMenu?,
    val availableWeeks: List<OfflineCachedWeekSummary>,
    val selectedWeekIndex: Int,
    val lastSyncedAtMs: Long?
)
