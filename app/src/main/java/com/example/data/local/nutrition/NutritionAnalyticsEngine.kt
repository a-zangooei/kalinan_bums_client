package com.example.data.local.nutrition

import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MealType

object NutritionAnalyticsEngine {

    fun computePeriodBounds(
        period: AnalyticsPeriod,
        todayJalali: String = FoodBasketDateUtils.currentTehranJalaliDate(),
        allDates: List<String> = emptyList()
    ): Pair<String, String> {
        val normalizedToday = FoodBasketDateUtils.normalizeJalaliDate(todayJalali)
        return when (period) {
            AnalyticsPeriod.CURRENT_WEEK -> {
                val dayIdx = FoodBasketDateUtils.jalaliToDayOfWeekIndex(normalizedToday) ?: 0
                val start = FoodBasketDateUtils.addDaysJalali(normalizedToday, -dayIdx) ?: normalizedToday
                val end = FoodBasketDateUtils.addDaysJalali(start, 6) ?: normalizedToday
                start to end
            }
            AnalyticsPeriod.LAST_30_DAYS -> {
                val start = FoodBasketDateUtils.addDaysJalali(normalizedToday, -29) ?: normalizedToday
                start to normalizedToday
            }
            AnalyticsPeriod.ALL_TIME -> {
                val validDates = allDates
                    .map { FoodBasketDateUtils.normalizeJalaliDate(it) }
                    .filter { FoodBasketDateUtils.isValidJalaliDate(it) }
                val minDate = validDates.minOrNull() ?: normalizedToday
                val maxDate = maxOf(validDates.maxOrNull() ?: normalizedToday, normalizedToday)
                minDate to maxDate
            }
        }
    }

    fun isDateInBounds(dateJalali: String, fromDate: String, toDate: String): Boolean {
        val norm = FoodBasketDateUtils.normalizeJalaliDate(dateJalali)
        val cmpFrom = FoodBasketDateUtils.compareJalaliDates(norm, fromDate) ?: return false
        val cmpTo = FoodBasketDateUtils.compareJalaliDates(norm, toDate) ?: return false
        return cmpFrom >= 0 && cmpTo <= 0
    }

    fun computeAverageRepeatIntervalDays(consumedDatesJalali: List<String>): Double? {
        val distinctSorted = consumedDatesJalali
            .map { FoodBasketDateUtils.normalizeJalaliDate(it) }
            .filter { FoodBasketDateUtils.isValidJalaliDate(it) }
            .distinct()
            .sorted()
        if (distinctSorted.size < 2) return null
        val intervals = mutableListOf<Int>()
        for (i in 1 until distinctSorted.size) {
            val diff = FoodBasketDateUtils.daysBetweenJalali(distinctSorted[i - 1], distinctSorted[i])
            if (diff != null && diff > 0) {
                intervals.add(diff)
            }
        }
        return if (intervals.isEmpty()) null else intervals.average()
    }

    fun computeTasteDrift(
        personalRating: Int?,
        experienceLogsDesc: List<ConsumptionLogEntity>
    ): TasteDriftStatus {
        val ratedExperiences = experienceLogsDesc.mapNotNull { it.experienceRating }
        if (ratedExperiences.size < 2) return TasteDriftStatus.STABLE
        val recentAvg = ratedExperiences.take(2).average()
        val baseline = personalRating?.toDouble() ?: ratedExperiences.drop(2).takeIf { it.isNotEmpty() }?.average()
        if (baseline == null) return TasteDriftStatus.STABLE
        val delta = recentAvg - baseline
        return when {
            delta >= 0.75 -> TasteDriftStatus.IMPROVING
            delta <= -0.75 -> TasteDriftStatus.DECLINING
            else -> TasteDriftStatus.STABLE
        }
    }

    fun computeExpenseSummary(
        period: AnalyticsPeriod,
        transactions: List<MealTransactionEntity>,
        weeklyBudgetRials: Long?,
        todayJalali: String = FoodBasketDateUtils.currentTehranJalaliDate()
    ): ExpenseSummary {
        val (fromDate, toDate) = computePeriodBounds(
            period = period,
            todayJalali = todayJalali,
            allDates = transactions.map { it.dateJalali }
        )
        val inPeriod = transactions.filter { isDateInBounds(it.dateJalali, fromDate, toDate) }
        val activeSpendable = inPeriod.filter {
            it.status == NutritionSchemaConstants.TX_RESERVED ||
                it.status == NutritionSchemaConstants.TX_PURCHASED ||
                it.status == NutritionSchemaConstants.TX_IN_BASKET
        }
        val cancelledCount = inPeriod.count { it.status == NutritionSchemaConstants.TX_CANCELLED }
        val uncertainCount = inPeriod.count { it.status == NutritionSchemaConstants.TX_UNCERTAIN }

        var confirmedSpendRials = 0L
        var announcedValueRials = 0L
        var unpricedCount = 0
        var pricedCount = 0

        for (tx in activeSpendable) {
            val qty = tx.quantity.coerceAtLeast(1)
            announcedValueRials += tx.announcedPriceRials * qty
            val actual = tx.actualPaidRials
            if (actual != null) {
                confirmedSpendRials += actual
                pricedCount++
            } else {
                unpricedCount++
            }
        }

        val mealBreakdown = MealType.entries.mapNotNull { mealType ->
            val rows = activeSpendable.filter { it.mealType == mealType.name }
            if (rows.isEmpty()) return@mapNotNull null
            MealSpendSummary(
                mealType = mealType,
                confirmedSpendRials = rows.sumOf { it.actualPaidRials ?: 0L },
                announcedValueRials = rows.sumOf { it.announcedPriceRials * it.quantity.coerceAtLeast(1) },
                unpricedCount = rows.count { it.actualPaidRials == null },
                itemCount = rows.size
            )
        }

        val hallBreakdown = activeSpendable
            .groupBy { it.snapshotDiningHall.ifBlank { "نامشخص" } }
            .map { (hall, rows) ->
                HallSpendSummary(
                    diningHall = hall,
                    confirmedSpendRials = rows.sumOf { it.actualPaidRials ?: 0L },
                    announcedValueRials = rows.sumOf { it.announcedPriceRials * it.quantity.coerceAtLeast(1) },
                    unpricedCount = rows.count { it.actualPaidRials == null },
                    itemCount = rows.size
                )
            }
            .sortedByDescending { it.confirmedSpendRials }

        val dailyPoints = activeSpendable
            .groupBy { FoodBasketDateUtils.normalizeJalaliDate(it.dateJalali) }
            .entries
            .sortedBy { it.key }
            .map { (date, rows) ->
                DailySpendPoint(
                    dateJalali = date,
                    confirmedSpendRials = rows.sumOf { it.actualPaidRials ?: 0L },
                    announcedValueRials = rows.sumOf { it.announcedPriceRials * it.quantity.coerceAtLeast(1) },
                    unpricedCount = rows.count { it.actualPaidRials == null }
                )
            }

        val avgPerPricedMeal = if (pricedCount > 0) confirmedSpendRials / pricedCount else null

        return ExpenseSummary(
            period = period,
            fromDateJalali = fromDate,
            toDateJalali = toDate,
            confirmedActualSpendRials = confirmedSpendRials,
            announcedValueRials = announcedValueRials,
            unpricedTransactionsCount = unpricedCount,
            pricedTransactionsCount = pricedCount,
            cancelledTransactionsCount = cancelledCount,
            uncertainTransactionsCount = uncertainCount,
            averagePerPricedMealRials = avgPerPricedMeal,
            weeklyBudgetRials = weeklyBudgetRials,
            breakdownByMeal = mealBreakdown,
            breakdownByHall = hallBreakdown,
            dailyPoints = dailyPoints
        )
    }

    fun computeHabitAnalytics(
        period: AnalyticsPeriod,
        foods: List<FoodEntity>,
        transactions: List<MealTransactionEntity>,
        consumptionLogs: List<ConsumptionLogEntity>,
        preferences: List<FoodPreferenceEntity>,
        todayJalali: String = FoodBasketDateUtils.currentTehranJalaliDate()
    ): HabitAnalyticsSummary {
        val (fromDate, toDate) = computePeriodBounds(
            period = period,
            todayJalali = todayJalali,
            allDates = transactions.map { it.dateJalali } + consumptionLogs.map { it.consumedDateJalali }
        )

        val periodTx = transactions.filter {
            isDateInBounds(it.dateJalali, fromDate, toDate) &&
                (it.status == NutritionSchemaConstants.TX_RESERVED ||
                    it.status == NutritionSchemaConstants.TX_PURCHASED)
        }
        val periodLogs = consumptionLogs.filter { isDateInBounds(it.consumedDateJalali, fromDate, toDate) }
        val consumedLogs = periodLogs.filter { it.wasConsumed }
        val notConsumedLogs = periodLogs.filter { !it.wasConsumed }

        val linkedTxIdsMarkedNotConsumed = notConsumedLogs.mapNotNull { it.linkedTransactionId }.toSet()
        val linkedTxIdsMarkedConsumed = consumedLogs.mapNotNull { it.linkedTransactionId }.toSet()

        val reservedButNotConsumed = notConsumedLogs.count { it.linkedTransactionId != null } +
            periodTx.count { tx ->
                tx.transactionId !in linkedTxIdsMarkedConsumed &&
                    tx.transactionId !in linkedTxIdsMarkedNotConsumed &&
                    (FoodBasketDateUtils.compareJalaliDates(tx.dateJalali, todayJalali) ?: 0) < 0 &&
                    periodLogs.any { log ->
                        !log.wasConsumed &&
                            log.consumedDateJalali == tx.dateJalali &&
                            log.mealType == tx.mealType &&
                            log.canonicalFoodId == tx.canonicalFoodId
                    }
            }

        val loggedWithoutReservation = consumedLogs.count { it.linkedTransactionId == null }
        val totalConsumed = consumedLogs.sumOf { it.quantity.coerceAtLeast(1) }
        val totalReserved = periodTx.size

        val fulfillmentPercent = if (totalReserved > 0) {
            val consumedReserved = periodTx.count { tx ->
                tx.transactionId in linkedTxIdsMarkedConsumed ||
                    consumedLogs.any {
                        it.consumedDateJalali == tx.dateJalali &&
                            it.mealType == tx.mealType &&
                            it.canonicalFoodId == tx.canonicalFoodId
                    }
            }
            ((consumedReserved.toDouble() / totalReserved.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else {
            null
        }

        val foodMap = foods.associateBy { it.canonicalFoodId }
        val prefMap = preferences.associateBy { it.canonicalFoodId }

        val uniqueConsumedIds = consumedLogs.map { it.canonicalFoodId }.toSet()
        val diversityPercent = if (totalConsumed > 0) {
            ((uniqueConsumedIds.size.toDouble() / totalConsumed.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else {
            0
        }

        val mealDistribution = MealType.entries.associateWith { mealType ->
            consumedLogs.filter { it.mealType == mealType.name }.sumOf { it.quantity.coerceAtLeast(1) }
        }

        val allConsumedIdsEver = consumptionLogs.filter { it.wasConsumed }.map { it.canonicalFoodId }.toSet()
        val logsByFoodAllTime = consumptionLogs.filter { it.wasConsumed }.groupBy { it.canonicalFoodId }

        val frequencyStats = consumedLogs
            .groupBy { it.canonicalFoodId }
            .mapNotNull { (foodId, logs) ->
                val food = foodMap[foodId] ?: return@mapNotNull null
                val allDatesForFood = logsByFoodAllTime[foodId]?.map { it.consumedDateJalali }.orEmpty()
                FoodFrequencyStat(
                    canonicalFoodId = foodId,
                    displayName = food.displayName,
                    count = logs.sumOf { it.quantity.coerceAtLeast(1) },
                    personalRating = prefMap[foodId]?.personalRating,
                    averageRepeatDays = computeAverageRepeatIntervalDays(allDatesForFood)
                )
            }

        val mostConsumed = frequencyStats.sortedByDescending { it.count }.take(5)
        val leastConsumed = frequencyStats.sortedBy { it.count }.take(5)

        val ratedFoods = preferences
            .filter { it.personalRating != null }
            .mapNotNull { pref ->
                val food = foodMap[pref.canonicalFoodId] ?: return@mapNotNull null
                val countInPeriod = consumedLogs.filter { it.canonicalFoodId == food.canonicalFoodId }
                    .sumOf { it.quantity.coerceAtLeast(1) }
                FoodFrequencyStat(
                    canonicalFoodId = food.canonicalFoodId,
                    displayName = food.displayName,
                    count = countInPeriod,
                    personalRating = pref.personalRating,
                    averageRepeatDays = computeAverageRepeatIntervalDays(
                        logsByFoodAllTime[food.canonicalFoodId]?.map { it.consumedDateJalali }.orEmpty()
                    )
                )
            }

        val highestRated = ratedFoods.sortedByDescending { it.personalRating ?: 0 }.take(5)
        val lowestRated = ratedFoods.sortedBy { it.personalRating ?: Int.MAX_VALUE }.take(5)
        val untriedFoods = foods.filter { it.canonicalFoodId !in allConsumedIdsEver }.take(15)

        return HabitAnalyticsSummary(
            period = period,
            totalConsumedMeals = totalConsumed,
            totalReservedOrPurchasedMeals = totalReserved,
            reservedButNotConsumedCount = reservedButNotConsumed,
            loggedWithoutReservationCount = loggedWithoutReservation,
            reservationFulfillmentPercent = fulfillmentPercent,
            uniqueFoodsConsumedCount = uniqueConsumedIds.size,
            diversityIndexPercent = diversityPercent,
            mealDistribution = mealDistribution,
            mostConsumedFoods = mostConsumed,
            leastConsumedFoods = leastConsumed,
            highestRatedFoods = highestRated,
            lowestRatedFoods = lowestRated,
            untriedCatalogFoods = untriedFoods
        )
    }
}
