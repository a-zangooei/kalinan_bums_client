package com.example.data.local.nutrition

import androidx.room.withTransaction
import com.example.data.model.DayMenu
import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.FoodOption
import com.example.data.model.MealItem
import com.example.data.model.MealType
import com.example.data.model.ReservationStatus
import com.example.data.model.SelfOption
import com.example.data.model.WeeklyMenu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

class RoomNutritionRepository(
    private val database: CullinanDatabase,
    private val preferencesDataStore: NutritionPreferencesDataStore? = null
) {
    private val accountDao = database.accountProfileDao()
    private val foodDao = database.foodCatalogDao()
    private val offeringDao = database.menuOfferingDao()
    private val transactionDao = database.mealTransactionDao()
    private val consumptionDao = database.consumptionDao()
    private val preferenceDao = database.foodPreferenceDao()
    private val syncMetadataDao = database.syncMetadataDao()

    fun observeAllProfiles(): Flow<List<AccountProfileEntity>> = accountDao.observeAllProfiles()

    suspend fun getAllProfiles(): List<AccountProfileEntity> = withContext(Dispatchers.IO) {
        accountDao.getAllProfiles()
    }

    fun observeProfile(accountUsername: String): Flow<AccountProfileEntity?> =
        accountDao.observeProfile(FoodNormalizationUtil.normalizeAccountUsername(accountUsername))

    fun observeOfferingsForDate(accountUsername: String, dateJalali: String): Flow<List<MenuOfferingWithFood>> {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        val date = FoodBasketDateUtils.normalizeJalaliDate(dateJalali)
        return offeringDao.observeOfferingsForDate(user, date)
    }

    fun observeOfferingsInRange(
        accountUsername: String,
        fromDateJalali: String,
        toDateJalali: String
    ): Flow<List<MenuOfferingWithFood>> {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        val from = FoodBasketDateUtils.normalizeJalaliDate(fromDateJalali)
        val to = FoodBasketDateUtils.normalizeJalaliDate(toDateJalali)
        return offeringDao.observeOfferingsInRange(user, from, to)
    }

    fun observeTransactions(accountUsername: String): Flow<List<MealTransactionEntity>> =
        transactionDao.observeTransactions(FoodNormalizationUtil.normalizeAccountUsername(accountUsername))

    fun observeConsumptionLogs(accountUsername: String): Flow<List<ConsumptionWithFood>> =
        consumptionDao.observeAllLogsWithFood(FoodNormalizationUtil.normalizeAccountUsername(accountUsername))

    fun observeTags(accountUsername: String): Flow<List<FoodTagEntity>> =
        preferenceDao.observeTagsForAccount(FoodNormalizationUtil.normalizeAccountUsername(accountUsername))

    fun observeSyncMetadata(accountUsername: String): Flow<List<SyncMetadataEntity>> =
        syncMetadataDao.observeAllForAccount(FoodNormalizationUtil.normalizeAccountUsername(accountUsername))

    fun observeAllFoodProfiles(accountUsername: String): Flow<List<CanonicalFoodProfile>> {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        return combine(
            foodDao.observeAllFoods(),
            preferenceDao.observeAllPreferencesWithTags(user),
            consumptionDao.observeAllLogsWithFood(user),
            transactionDao.observeTransactions(user)
        ) { foods, prefsWithTags, consumptionWithFoods, transactions ->
            val prefMap = prefsWithTags.associateBy { it.preference.canonicalFoodId }
            val logsByFood = consumptionWithFoods.map { it.log }.groupBy { it.canonicalFoodId }
            val txByFood = transactions.groupBy { it.canonicalFoodId }

            foods.map { food ->
                val prefWithTags = prefMap[food.canonicalFoodId]
                val logsForFood = logsByFood[food.canonicalFoodId].orEmpty()
                val consumedDates = logsForFood.filter { it.wasConsumed }.map { it.consumedDateJalali }
                val activeTx = txByFood[food.canonicalFoodId].orEmpty().filter {
                    it.status == NutritionSchemaConstants.TX_RESERVED ||
                        it.status == NutritionSchemaConstants.TX_PURCHASED
                }
                val expRatings = logsForFood.mapNotNull { it.experienceRating }
                val halls = activeTx.map { it.snapshotDiningHall }.filter { it.isNotBlank() }.distinct()
                val latestPrice = txByFood[food.canonicalFoodId]
                    ?.maxByOrNull { it.updatedAtMs }
                    ?.announcedPriceRials

                CanonicalFoodProfile(
                    food = food,
                    preference = prefWithTags?.preference,
                    tags = prefWithTags?.tags.orEmpty(),
                    totalConsumedCount = logsForFood.filter { it.wasConsumed }.sumOf { it.quantity.coerceAtLeast(1) },
                    totalReservedOrPurchasedCount = activeTx.size,
                    lastConsumedDateJalali = consumedDates.maxOrNull(),
                    averageRepeatIntervalDays = NutritionAnalyticsEngine.computeAverageRepeatIntervalDays(consumedDates),
                    averageExperienceRating = expRatings.takeIf { it.isNotEmpty() }?.average(),
                    tasteDrift = NutritionAnalyticsEngine.computeTasteDrift(
                        personalRating = prefWithTags?.preference?.personalRating,
                        experienceLogsDesc = logsForFood.sortedByDescending { it.consumedDateJalali }
                    ),
                    latestAnnouncedPriceRials = latestPrice,
                    knownDiningHalls = halls
                )
            }
        }.flowOn(Dispatchers.Default)
    }

    suspend fun ensureDefaultTagsSeeded(accountUsername: String) = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        if (user.isBlank()) return@withContext
        database.withTransaction {
            accountDao.upsertProfile(user)
            val defaults = listOf(
                "محبوب" to true,
                "معمولی" to true,
                "نامطلوب" to true,
                "تکراری" to true,
                "ارزش خرید بالا" to true,
                "سالم" to true
            )
            for ((tagName, isSys) in defaults) {
                preferenceDao.insertTagIgnore(
                    FoodTagEntity(
                        accountUsername = user,
                        name = tagName,
                        isSystemTag = isSys
                    )
                )
            }
        }
    }

    suspend fun updateFoodPreference(
        accountUsername: String,
        canonicalFoodId: Long,
        personalRating: Int?,
        ratingScaleMax: Int = 5,
        sentiment: String,
        isInPersonalList: Boolean,
        priorityRank: Int,
        customCategory: String?,
        personalNote: String?,
        selectedTagNames: List<String>
    ) = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        if (user.isBlank()) return@withContext
        database.withTransaction {
            accountDao.upsertProfile(user)
            val existing = preferenceDao.getPreference(user, canonicalFoodId)
            val entity = FoodPreferenceEntity(
                preferenceId = existing?.preferenceId ?: 0L,
                accountUsername = user,
                canonicalFoodId = canonicalFoodId,
                personalRating = personalRating?.coerceIn(1, ratingScaleMax),
                ratingScaleMax = if (ratingScaleMax == 10) 10 else 5,
                sentiment = sentiment,
                isInPersonalList = isInPersonalList,
                priorityRank = priorityRank.coerceIn(1, 5),
                customCategory = customCategory?.trim()?.takeIf { it.isNotBlank() },
                personalNote = personalNote?.trim()?.takeIf { it.isNotBlank() },
                updatedAtMs = System.currentTimeMillis()
            )
            val prefId = preferenceDao.upsertPreference(entity)
            val resolvedPrefId = preferenceDao.getPreference(user, canonicalFoodId)?.preferenceId ?: prefId
            preferenceDao.clearTagsForPreference(resolvedPrefId)
            for (rawTag in selectedTagNames.map { it.trim() }.filter { it.isNotBlank() }.distinct()) {
                val existingTag = preferenceDao.findTagByName(user, rawTag)
                val tagId = if (existingTag != null) {
                    existingTag.tagId
                } else {
                    val inserted = preferenceDao.insertTagIgnore(
                        FoodTagEntity(
                            accountUsername = user,
                            name = rawTag,
                            isSystemTag = false
                        )
                    )
                    if (inserted > 0L) inserted else preferenceDao.findTagByName(user, rawTag)?.tagId ?: continue
                }
                preferenceDao.attachTag(FoodPreferenceTagCrossRef(resolvedPrefId, tagId))
            }
        }
    }

    suspend fun setPersonalListMembership(
        accountUsername: String,
        canonicalFoodId: Long,
        inList: Boolean,
        priorityRank: Int? = null
    ) = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        if (user.isBlank()) return@withContext
        database.withTransaction {
            accountDao.upsertProfile(user)
            val existing = preferenceDao.getPreference(user, canonicalFoodId)
            val updated = if (existing == null) {
                FoodPreferenceEntity(
                    accountUsername = user,
                    canonicalFoodId = canonicalFoodId,
                    isInPersonalList = inList,
                    priorityRank = (priorityRank ?: 3).coerceIn(1, 5),
                    updatedAtMs = System.currentTimeMillis()
                )
            } else {
                existing.copy(
                    isInPersonalList = inList,
                    priorityRank = (priorityRank ?: existing.priorityRank).coerceIn(1, 5),
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            preferenceDao.upsertPreference(updated)
        }
    }

    suspend fun logConsumption(
        accountUsername: String,
        canonicalFoodId: Long,
        dateJalali: String,
        mealType: MealType,
        wasConsumed: Boolean,
        linkedTransactionId: Long? = null,
        quantity: Int = 1,
        experienceRating: Int? = null,
        note: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(dateJalali)
        database.withTransaction {
            accountDao.upsertProfile(user)
            val existingLinked = linkedTransactionId?.let { txId ->
                consumptionDao.findByLinkedTransaction(user, txId)
            }
            if (existingLinked != null) {
                val updated = existingLinked.copy(
                    wasConsumed = wasConsumed,
                    quantity = quantity.coerceAtLeast(1),
                    experienceRating = experienceRating ?: existingLinked.experienceRating,
                    note = note?.trim()?.takeIf { it.isNotBlank() } ?: existingLinked.note,
                    sourceBadge = NutritionSchemaConstants.CONSUMPTION_SOURCE_MANUAL,
                    loggedAtMs = System.currentTimeMillis()
                )
                consumptionDao.updateLog(updated)
                existingLinked.consumptionId
            } else {
                consumptionDao.insertLog(
                    ConsumptionLogEntity(
                        accountUsername = user,
                        canonicalFoodId = canonicalFoodId,
                        linkedTransactionId = linkedTransactionId,
                        consumedDateJalali = normDate,
                        mealType = mealType.name,
                        quantity = quantity.coerceAtLeast(1),
                        wasConsumed = wasConsumed,
                        experienceRating = experienceRating,
                        note = note?.trim()?.takeIf { it.isNotBlank() },
                        sourceBadge = NutritionSchemaConstants.CONSUMPTION_SOURCE_MANUAL,
                        loggedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    suspend fun logManualFoodByName(
        accountUsername: String,
        foodName: String,
        dateJalali: String,
        mealType: MealType,
        experienceRating: Int? = null,
        note: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        val resolvedFood = database.withTransaction {
            foodDao.resolveOrCreateCanonicalFood(
                rawName = foodName,
                sourceType = NutritionSchemaConstants.CONSUMPTION_SOURCE_MANUAL
            )
        }
        logConsumption(
            accountUsername = user,
            canonicalFoodId = resolvedFood.canonicalFoodId,
            dateJalali = dateJalali,
            mealType = mealType,
            wasConsumed = true,
            linkedTransactionId = null,
            experienceRating = experienceRating,
            note = note
        )
    }

    suspend fun deleteConsumptionLog(consumptionId: Long) = withContext(Dispatchers.IO) {
        consumptionDao.deleteLogById(consumptionId)
    }

    suspend fun getTodayWidgetSnapshot(
        accountUsername: String,
        todayDateJalali: String,
        isLocalStudentOnly: Boolean
    ): TodayWidgetSnapshot = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(todayDateJalali)
        val profile = accountDao.getProfileByUsername(user)
        val offerings = offeringDao.getOfferingsForDate(user, normDate)
        val transactions = transactionDao.getTransactionsForDate(user, normDate)
        val logs = consumptionDao.getLogsForDate(user, normDate)

        val visibleMealTypes = if (isLocalStudentOnly) {
            listOf(MealType.LUNCH)
        } else {
            listOf(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER)
        }

        val mealSummaries = visibleMealTypes.map { mealType ->
            val mealTransactions = transactions.filter { it.mealType == mealType.name }
            val activeTx = mealTransactions.firstOrNull {
                it.status == NutritionSchemaConstants.TX_PURCHASED ||
                    it.status == NutritionSchemaConstants.TX_RESERVED ||
                    it.status == NutritionSchemaConstants.TX_IN_BASKET
            }
            val mealOfferings = offerings.filter { it.offering.mealType == mealType.name }
            val selectedOffering = mealOfferings.firstOrNull { it.offering.isSelectedByUser }
                ?: mealOfferings.firstOrNull {
                    it.offering.serverStatus == ReservationStatus.RESERVED.name ||
                        it.offering.serverStatus == ReservationStatus.RESERVED_LOCKED.name ||
                        it.offering.serverStatus == ReservationStatus.CONSUMED.name ||
                        it.offering.serverStatus == "PURCHASED"
                }

            val logForMeal = logs.firstOrNull { it.log.mealType == mealType.name }
            val foodName = activeTx?.snapshotFoodName
                ?: selectedOffering?.food?.displayName
                ?: logForMeal?.food?.displayName

            val canonicalId = activeTx?.canonicalFoodId
                ?: selectedOffering?.food?.canonicalFoodId
                ?: logForMeal?.food?.canonicalFoodId

            val isReserved = activeTx != null || selectedOffering != null
            val isInBasket = activeTx?.status == NutritionSchemaConstants.TX_IN_BASKET
            val resStatusLabel = when {
                isInBasket -> "در سبد فروش"
                activeTx?.status == NutritionSchemaConstants.TX_PURCHASED -> "خرید روزفروش"
                activeTx?.status == NutritionSchemaConstants.TX_RESERVED -> "رزرو‌شده"
                selectedOffering?.offering?.serverStatus == ReservationStatus.CONSUMED.name -> "تحویل داده‌شده"
                selectedOffering != null -> "رزرو‌شده"
                mealOfferings.isNotEmpty() -> "رزرو نشده"
                else -> null
            }

            val consumptionLabel = when {
                logForMeal?.log?.wasConsumed == true -> "مصرف‌شده"
                logForMeal?.log?.wasConsumed == false -> "مصرف‌نشده"
                else -> null
            }

            TodayMealSummaryItem(
                mealType = mealType,
                titlePersian = mealType.titlePersian,
                foodName = foodName,
                canonicalFoodId = canonicalId,
                diningHall = activeTx?.snapshotDiningHall ?: selectedOffering?.offering?.diningHallName,
                announcedPriceRials = activeTx?.announcedPriceRials ?: selectedOffering?.offering?.announcedPriceRials,
                actualPaidRials = activeTx?.actualPaidRials,
                reservationStatusLabel = resStatusLabel,
                isReservedOrPurchased = isReserved,
                isInBasket = isInBasket,
                consumptionStateLabel = consumptionLabel,
                wasConsumed = logForMeal?.log?.wasConsumed,
                calories = selectedOffering?.offering?.calories ?: selectedOffering?.food?.defaultCalories
            )
        }

        TodayWidgetSnapshot(
            accountUsername = user,
            studentDisplayName = profile?.studentDisplayName.orEmpty(),
            todayDateJalali = normDate,
            dayNamePersian = FoodBasketDateUtils.persianDayName(normDate),
            isLocalStudentOnly = isLocalStudentOnly,
            hasCachedTodayMenu = offerings.isNotEmpty() || transactions.isNotEmpty() || logs.isNotEmpty(),
            lastSyncedAtMs = offerings.maxOfOrNull { it.offering.lastSyncedAtMs } ?: profile?.lastOnlineSyncAtMs,
            meals = mealSummaries
        )
    }

    suspend fun getCachedOfflineWeeklyMenus(
        accountUsername: String,
        requestedWeekIndex: Int = 0
    ): OfflineWeeklyMenuResult = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        val profile = accountDao.getProfileByUsername(user)
        val allDates = offeringDao.getOfferingsInRange(user, "1300/01/01", "1500/12/30")
        if (allDates.isEmpty()) {
            return@withContext OfflineWeeklyMenuResult(
                menu = null,
                availableWeeks = emptyList(),
                selectedWeekIndex = 0,
                lastSyncedAtMs = profile?.lastOnlineSyncAtMs
            )
        }

        // Group cached offerings by Saturday-to-Friday Jalali week start date
        val weekBuckets = allDates.groupBy { item ->
            val date = item.offering.dateJalali
            val dow = FoodBasketDateUtils.jalaliToDayOfWeekIndex(date) ?: item.offering.dayOfWeekIndex
            FoodBasketDateUtils.addDaysJalali(date, -dow) ?: date
        }.entries.sortedByDescending { it.key }

        val weekSummaries = weekBuckets.map { (start, rows) ->
            val end = FoodBasketDateUtils.addDaysJalali(start, 6) ?: start
            OfflineCachedWeekSummary(
                weekStartJalali = start,
                weekEndJalali = end,
                label = "از $start تا $end",
                cachedDaysCount = rows.map { it.offering.dateJalali }.distinct().size
            )
        }

        val clampedIdx = requestedWeekIndex.coerceIn(0, (weekBuckets.size - 1).coerceAtLeast(0))
        val (weekStart, weekOfferings) = weekBuckets[clampedIdx]
        val weekEnd = FoodBasketDateUtils.addDaysJalali(weekStart, 6) ?: weekStart
        val txForWeek = transactionDao.getTransactions(user)
            .filter { NutritionAnalyticsEngine.isDateInBounds(it.dateJalali, weekStart, weekEnd) }
        val today = FoodBasketDateUtils.currentTehranJalaliDate()

        val days = (0..6).map { dayIdx ->
            val dayDate = FoodBasketDateUtils.addDaysJalali(weekStart, dayIdx) ?: weekStart
            val dayName = FoodBasketDateUtils.persianDayName(dayDate).ifBlank { "روز $dayIdx" }
            val dayOfferings = weekOfferings.filter { it.offering.dateJalali == dayDate }
            val dayTx = txForWeek.filter { it.dateJalali == dayDate }

            val mealsMap = mutableMapOf<MealType, List<MealItem>>()
            for (mealType in MealType.entries) {
                val mealRows = dayOfferings.filter { it.offering.mealType == mealType.name }
                if (mealRows.isEmpty()) continue
                val txForMeal = dayTx.firstOrNull {
                    it.mealType == mealType.name &&
                        (it.status == NutritionSchemaConstants.TX_RESERVED ||
                            it.status == NutritionSchemaConstants.TX_PURCHASED)
                }
                val selectedRow = mealRows.firstOrNull { it.offering.isSelectedByUser }
                    ?: txForMeal?.let { tx -> mealRows.firstOrNull { it.food.canonicalFoodId == tx.canonicalFoodId } }
                    ?: mealRows.first()

                val status = when {
                    selectedRow.offering.serverStatus == ReservationStatus.CONSUMED.name -> ReservationStatus.CONSUMED
                    txForMeal != null || selectedRow.offering.isSelectedByUser -> ReservationStatus.RESERVED_LOCKED
                    else -> ReservationStatus.LOCKED
                }

                val foodOptions = mealRows.map { row ->
                    FoodOption(
                        id = row.offering.serverFoodId,
                        name = row.food.displayName,
                        priceRials = row.offering.announcedPriceRials,
                        isHalfPortion = row.food.isHalfPortion
                    )
                }.distinctBy { it.id to it.name }

                val selfOptions = mealRows.map { row ->
                    SelfOption(
                        id = row.offering.serverSelfId,
                        name = row.offering.diningHallName,
                        isDefault = row.offering.serverSelfId == selectedRow.offering.serverSelfId
                    )
                }.distinctBy { it.id to it.name }

                val price = txForMeal?.actualPaidRials ?: selectedRow.offering.announcedPriceRials
                val mealItem = MealItem(
                    id = "offline_${mealType.name}_$dayIdx",
                    mealType = mealType,
                    dayIndex = dayIdx,
                    tableRowIndex = "offline",
                    foodName = txForMeal?.snapshotFoodName ?: selectedRow.food.displayName,
                    diningHall = txForMeal?.snapshotDiningHall ?: selectedRow.offering.diningHallName,
                    priceRials = price,
                    priceFormatted = FoodNormalizationUtil.formatRials(price),
                    calories = selectedRow.offering.calories ?: selectedRow.food.defaultCalories ?: 0,
                    status = status,
                    count = if (status == ReservationStatus.RESERVED_LOCKED || status == ReservationStatus.CONSUMED) 1 else 0,
                    isEditable = false,
                    selectedFoodId = selectedRow.offering.serverFoodId,
                    selectedSelfId = selectedRow.offering.serverSelfId,
                    availableFoods = foodOptions.map { it.name },
                    availableFoodOptions = foodOptions,
                    availableSelfOptions = selfOptions
                )
                mealsMap[mealType] = listOf(mealItem)
            }

            DayMenu(
                dayIndex = dayIdx,
                dayName = dayName,
                dateJalali = dayDate,
                isToday = dayDate == today,
                meals = mealsMap
            )
        }

        val lastSync = weekOfferings.maxOfOrNull { it.offering.lastSyncedAtMs } ?: profile?.lastOnlineSyncAtMs
        val credit = profile?.lastCreditRials ?: 0L
        val builtMenu = WeeklyMenu(
            weekDateRange = "از $weekStart تا $weekEnd",
            days = days,
            studentName = profile?.studentDisplayName.orEmpty(),
            studentNumber = user,
            creditText = FoodNormalizationUtil.formatSignedRials(credit),
            creditValueRials = credit
        )

        OfflineWeeklyMenuResult(
            menu = builtMenu,
            availableWeeks = weekSummaries,
            selectedWeekIndex = clampedIdx,
            lastSyncedAtMs = lastSync
        )
    }

    suspend fun clearAccountData(accountUsername: String) = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        if (user.isBlank()) return@withContext
        database.withTransaction {
            consumptionDao.deleteByAccount(user)
            transactionDao.deleteByAccount(user)
            offeringDao.deleteByAccount(user)
            preferenceDao.deletePreferencesByAccount(user)
            preferenceDao.deleteTagsByAccount(user)
            syncMetadataDao.deleteByAccount(user)
            accountDao.deleteProfile(user)
        }
    }

    suspend fun clearAllNutritionData() = withContext(Dispatchers.IO) {
        database.clearAllTables()
    }
}
