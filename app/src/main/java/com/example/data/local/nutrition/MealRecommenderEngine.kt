package com.example.data.local.nutrition

import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MealType

object MealRecommenderEngine {

    /**
     * Scores candidate offerings without ever assigning a synthetic rating to unrated foods.
     * Advisory read-only ranking only; never triggers automatic reservation or purchase.
     */
    fun rankCandidates(
        offerings: List<MenuOfferingWithFood>,
        preferencesByFoodId: Map<Long, FoodPreferenceEntity>,
        consumedLogs: List<ConsumptionLogEntity>,
        recentPreferredHalls: Set<String>,
        settings: RecommenderSettings,
        referenceDateJalali: String = FoodBasketDateUtils.currentTehranJalaliDate(),
        includeExcluded: Boolean = false
    ): List<RecommendedFoodCandidate> {
        val lastConsumedByFood = consumedLogs
            .filter { it.wasConsumed }
            .groupBy { it.canonicalFoodId }
            .mapValues { (_, list) ->
                list.map { FoodBasketDateUtils.normalizeJalaliDate(it.consumedDateJalali) }
                    .maxOrNull()
            }

        val perMealBudgetCeiling = settings.weeklyBudgetRials?.let { it / 7L }?.coerceAtLeast(0L)
        val maxMenuPrice = offerings.maxOfOrNull { it.offering.announcedPriceRials }?.coerceAtLeast(1L) ?: 1L

        val results = mutableListOf<RecommendedFoodCandidate>()

        for (item in offerings) {
            val offering = item.offering
            val food = item.food
            val pref = preferencesByFoodId[food.canonicalFoodId]
            val mealType = MealType.entries.firstOrNull { it.name == offering.mealType } ?: MealType.LUNCH

            val isDisliked = pref?.sentiment == NutritionSchemaConstants.SENTIMENT_DISLIKED
            if (isDisliked && settings.excludeDislikedInRecommendations) {
                if (includeExcluded) {
                    results.add(
                        RecommendedFoodCandidate(
                            canonicalFoodId = food.canonicalFoodId,
                            displayName = food.displayName,
                            diningHall = offering.diningHallName,
                            dateJalali = offering.dateJalali,
                            mealType = mealType,
                            announcedPriceRials = offering.announcedPriceRials,
                            score = 0.0,
                            isUnrated = pref?.personalRating == null,
                            personalRating = pref?.personalRating,
                            ratingScaleMax = pref?.ratingScaleMax ?: settings.ratingScaleMax,
                            daysSinceLastConsumed = computeDaysSince(lastConsumedByFood[food.canonicalFoodId], referenceDateJalali),
                            reasons = emptyList(),
                            excludedReason = "علامت‌گذاری‌شده به‌عنوان غذای نامطلوب"
                        )
                    )
                }
                continue
            }

            val reasons = mutableListOf<String>()
            val ratingValue = pref?.personalRating
            val scaleMax = (pref?.ratingScaleMax ?: settings.ratingScaleMax).coerceAtLeast(1)
            val isUnrated = ratingValue == null

            // 1. Rating component: unrated receives neutral 0.50 exploration baseline (never fake 0!)
            val ratingFactor = if (ratingValue != null) {
                (ratingValue.toDouble() / scaleMax.toDouble()).coerceIn(0.0, 1.0).also {
                    if (it >= 0.75) reasons.add("امتیاز شخصی بالا ($ratingValue/$scaleMax)")
                }
            } else {
                reasons.add("بدون امتیاز قبلی")
                0.50
            }

            // 2. Priority & Favorite component
            val priorityNorm = ((pref?.priorityRank ?: 3).coerceIn(1, 5) - 1) / 4.0
            val favoriteBonus = if (pref?.sentiment == NutritionSchemaConstants.SENTIMENT_FAVORITE) {
                reasons.add("غذای محبوب")
                0.25
            } else {
                0.0
            }
            val listBonus = if (pref?.isInPersonalList == true) {
                reasons.add("در فهرست شخصی")
                0.15
            } else {
                0.0
            }
            val priorityFactor = (priorityNorm + favoriteBonus + listBonus).coerceIn(0.0, 1.0)

            // 3. Cost / budget fit component
            val costFactor = when {
                offering.announcedPriceRials <= 0L -> {
                    reasons.add("رایگان")
                    1.0
                }
                perMealBudgetCeiling != null && offering.announcedPriceRials <= perMealBudgetCeiling -> {
                    reasons.add("متناسب با بودجه")
                    0.9
                }
                perMealBudgetCeiling != null -> {
                    val overRatio = (offering.announcedPriceRials - perMealBudgetCeiling).toDouble() /
                        perMealBudgetCeiling.coerceAtLeast(1L).toDouble()
                    (0.5 - overRatio).coerceIn(0.0, 0.5)
                }
                else -> {
                    (1.0 - (offering.announcedPriceRials.toDouble() / (maxMenuPrice * 1.2))).coerceIn(0.2, 0.95)
                }
            }

            // 4. Novelty & recency penalty
            val lastConsumed = lastConsumedByFood[food.canonicalFoodId]
            val daysSince = computeDaysSince(lastConsumed, referenceDateJalali)
            val noveltyFactor = when {
                daysSince == null -> {
                    reasons.add("هنوز امتحان نشده")
                    1.0
                }
                daysSince >= settings.minRepeatIntervalDays * 2 -> {
                    reasons.add("$daysSince روز از آخرین مصرف گذشته")
                    0.9
                }
                daysSince >= settings.minRepeatIntervalDays -> 0.6
                else -> 0.1
            }

            val repeatPenalty = if (daysSince != null && daysSince in 0 until settings.minRepeatIntervalDays) {
                val ratio = 1.0 - (daysSince.toDouble() / settings.minRepeatIntervalDays.toDouble())
                reasons.add("مصرف اخیر ($daysSince روز پیش)")
                ratio.coerceIn(0.0, 1.0)
            } else {
                0.0
            }

            // 5. Dining hall affinity
            val hallFactor = if (offering.diningHallName.isNotBlank() && offering.diningHallName in recentPreferredHalls) {
                1.0
            } else {
                0.4
            }

            val positiveWeightSum = (
                settings.ratingWeight +
                    settings.priorityWeight +
                    settings.costWeight +
                    settings.noveltyWeight +
                    settings.hallWeight
                ).toDouble().coerceAtLeast(0.01)

            val rawPositive = (
                settings.ratingWeight * ratingFactor +
                    settings.priorityWeight * priorityFactor +
                    settings.costWeight * costFactor +
                    settings.noveltyWeight * noveltyFactor +
                    settings.hallWeight * hallFactor
                ) / positiveWeightSum

            val penaltyDeduction = settings.repeatPenaltyWeight.toDouble() * repeatPenalty * 0.45
            val finalScore = ((rawPositive - penaltyDeduction) * 100.0).coerceIn(0.0, 100.0)

            results.add(
                RecommendedFoodCandidate(
                    canonicalFoodId = food.canonicalFoodId,
                    displayName = food.displayName,
                    diningHall = offering.diningHallName,
                    dateJalali = offering.dateJalali,
                    mealType = mealType,
                    announcedPriceRials = offering.announcedPriceRials,
                    score = finalScore,
                    isUnrated = isUnrated,
                    personalRating = ratingValue,
                    ratingScaleMax = scaleMax,
                    daysSinceLastConsumed = daysSince,
                    reasons = reasons.distinct().take(4),
                    excludedReason = null
                )
            )
        }

        return results.sortedWith(
            compareByDescending<RecommendedFoodCandidate> { it.excludedReason == null }
                .thenByDescending { it.score }
        )
    }

    fun buildWeeklyPlanPreview(
        offerings: List<MenuOfferingWithFood>,
        preferencesByFoodId: Map<Long, FoodPreferenceEntity>,
        consumedLogs: List<ConsumptionLogEntity>,
        recentPreferredHalls: Set<String>,
        settings: RecommenderSettings,
        isLunchOnlyMode: Boolean,
        todayJalali: String = FoodBasketDateUtils.currentTehranJalaliDate()
    ): List<PlannedMealPreview> {
        val eligibleOfferings = offerings.filter { item ->
            item.offering.isAvailable &&
                !item.offering.isRemovedFromLatestSync &&
                (!isLunchOnlyMode || item.offering.mealType == MealType.LUNCH.name) &&
                (FoodBasketDateUtils.compareJalaliDates(item.offering.dateJalali, todayJalali) ?: -1) >= 0
        }

        val grouped = eligibleOfferings.groupBy { it.offering.dateJalali to it.offering.mealType }
            .entries
            .sortedWith(
                compareBy<Map.Entry<Pair<String, String>, List<MenuOfferingWithFood>>> { it.key.first }
                    .thenBy { FoodNormalizationUtil.mealTypeOrder(it.key.second) }
            )

        val chosenFoodIdsSoFar = mutableMapOf<Long, String>()
        val plan = mutableListOf<PlannedMealPreview>()

        for ((slotKey, slotOfferings) in grouped) {
            val (date, mealTypeName) = slotKey
            val ranked = rankCandidates(
                offerings = slotOfferings,
                preferencesByFoodId = preferencesByFoodId,
                consumedLogs = consumedLogs,
                recentPreferredHalls = recentPreferredHalls,
                settings = settings,
                referenceDateJalali = date,
                includeExcluded = false
            ).map { candidate ->
                val lastPlannedDate = chosenFoodIdsSoFar[candidate.canonicalFoodId]
                val repeatDiff = lastPlannedDate?.let { FoodBasketDateUtils.daysBetweenJalali(it, date) }
                if (repeatDiff != null && repeatDiff in 0..2) {
                    candidate.copy(
                        score = (candidate.score - 22.0).coerceAtLeast(0.0),
                        reasons = (candidate.reasons + "تنوع برنامه هفتگی").distinct().take(4)
                    )
                } else {
                    candidate
                }
            }.sortedByDescending { it.score }

            val top = ranked.firstOrNull() ?: continue
            chosenFoodIdsSoFar[top.canonicalFoodId] = date
            val mealEnum = MealType.entries.firstOrNull { it.name == mealTypeName } ?: MealType.LUNCH
            plan.add(
                PlannedMealPreview(
                    dateJalali = date,
                    dayNamePersian = FoodBasketDateUtils.persianDayName(date),
                    mealType = mealEnum,
                    recommended = top,
                    alternativeCount = (ranked.size - 1).coerceAtLeast(0)
                )
            )
        }
        return plan
    }

    private fun computeDaysSince(lastDateJalali: String?, referenceDateJalali: String): Int? {
        if (lastDateJalali.isNullOrBlank()) return null
        val diff = FoodBasketDateUtils.daysBetweenJalali(lastDateJalali, referenceDateJalali) ?: return null
        return diff.takeIf { it >= 0 }
    }
}
