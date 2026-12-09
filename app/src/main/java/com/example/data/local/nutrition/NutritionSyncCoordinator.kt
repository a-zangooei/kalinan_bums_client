package com.example.data.local.nutrition

import android.content.Context
import androidx.room.withTransaction
import com.example.data.logger.AppLogger
import com.example.data.model.BasketActionButton
import com.example.data.model.BasketItemState
import com.example.data.model.BasketSlot
import com.example.data.model.BasketStatus
import com.example.data.model.DailySaleFoodOption
import com.example.data.model.DailySalePurchaseOutcome
import com.example.data.model.DailySaleRow
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.DailySaleState
import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MealItem
import com.example.data.model.MealType
import com.example.data.model.ReservationStatus
import com.example.data.model.WeeklyMenu
import com.example.widget.WidgetUpdateDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

interface NutritionSyncSink {
    fun onWeeklyMenuSynced(accountUsername: String, menu: WeeklyMenu, scopeTag: String = "WEEKLY_MENU")
    fun onWeeklyReserveOutcome(
        accountUsername: String,
        menuBefore: WeeklyMenu,
        mealType: MealType,
        dayIndex: Int,
        foodId: String,
        selfId: String,
        isSuccess: Boolean,
        updatedMenu: WeeklyMenu?,
        isUncertain: Boolean = false
    )
    fun onWeeklyCancelOutcome(
        accountUsername: String,
        menuBefore: WeeklyMenu,
        mealType: MealType,
        dayIndex: Int,
        isSuccess: Boolean,
        updatedMenu: WeeklyMenu?,
        isUncertain: Boolean = false
    )
    fun onDailySaleStateSynced(accountUsername: String, state: DailySaleState)
    fun onDailySalePurchaseOutcome(
        accountUsername: String,
        stateBefore: DailySaleState,
        rowBefore: DailySaleRow,
        selectedFood: DailySaleFoodOption,
        quantity: Int,
        outcome: DailySalePurchaseOutcome?,
        isUncertain: Boolean
    )
    fun onFoodBasketSlotSynced(accountUsername: String, slot: BasketSlot, item: BasketItemState?)
    fun onFoodBasketActionOutcome(
        accountUsername: String,
        action: BasketActionButton,
        itemBefore: BasketItemState,
        updatedItem: BasketItemState?,
        isSuccess: Boolean,
        isUncertain: Boolean
    )
}

class NutritionSyncCoordinator(
    private val database: CullinanDatabase,
    private val appContext: Context? = null,
    private val repository: RoomNutritionRepository = RoomNutritionRepository(database)
) : NutritionSyncSink {

    private val accountDao = database.accountProfileDao()
    private val foodDao = database.foodCatalogDao()
    private val offeringDao = database.menuOfferingDao()
    private val transactionDao = database.mealTransactionDao()
    private val consumptionDao = database.consumptionDao()
    private val syncMetadataDao = database.syncMetadataDao()

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onWeeklyMenuSynced(accountUsername: String, menu: WeeklyMenu, scopeTag: String) {
        val user = resolveUsername(accountUsername, menu.studentNumber)
        if (user.isBlank()) return
        syncScope.launch {
            runCatching {
                syncWeeklyMenuSuspending(user, menu)
            }.onFailure { err ->
                AppLogger.logWarn(
                    component = "NutritionSyncCoordinator",
                    operation = "SyncWeeklyMenuFailed",
                    message = "Weekly menu sync failed safely: ${err.javaClass.simpleName}"
                )
            }
        }
    }

    suspend fun syncWeeklyMenuSuspending(accountUsername: String, menu: WeeklyMenu) {
        val user = resolveUsername(accountUsername, menu.studentNumber)
        if (user.isBlank()) return
        val now = System.currentTimeMillis()
        var offeringCount = 0

        database.withTransaction {
            accountDao.upsertProfile(
                accountUsername = user,
                studentDisplayName = menu.studentName,
                lastCreditRials = menu.creditValueRials.takeIf { menu.creditText.isNotBlank() },
                lastOnlineSyncAtMs = now
            )

            for (day in menu.days) {
                val normDate = FoodBasketDateUtils.normalizeJalaliDate(day.dateJalali)
                if (!FoodBasketDateUtils.isValidJalaliDate(normDate)) continue

                for ((mealType, items) in day.meals) {
                    for (meal in items) {
                        val validOptions = meal.availableFoodOptions.filter { isMeaningfulFoodLabel(it.name) }
                        val resolvedSelectedFoodName = meal.foodName.takeIf { isMeaningfulFoodLabel(it) }

                        if (validOptions.isNotEmpty()) {
                            for (option in validOptions) {
                                val food = foodDao.resolveOrCreateCanonicalFood(
                                    rawName = option.name,
                                    sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                                    serverFoodId = option.id,
                                    rawServerLabel = option.name,
                                    isHalfPortionHint = option.isHalfPortion
                                )
                                val isSelected = (option.id == meal.selectedFoodId && meal.status.isReserved) ||
                                    (meal.status.isReserved && resolvedSelectedFoodName != null &&
                                        FoodNormalizationUtil.buildCanonicalFoodKey(resolvedSelectedFoodName).normalizedKey == food.normalizedKey)

                                upsertOfferingPreservingId(
                                    accountUsername = user,
                                    canonicalFoodId = food.canonicalFoodId,
                                    dateJalali = normDate,
                                    dayOfWeekIndex = day.dayIndex,
                                    mealType = mealType.name,
                                    diningHallName = meal.diningHall.ifBlank { "سلف دانشگاه" },
                                    serverSelfId = meal.selectedSelfId.ifBlank { "-1" },
                                    serverFoodId = option.id,
                                    sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                                    announcedPriceRials = option.priceRials,
                                    calories = meal.calories.takeIf { it > 0 },
                                    isAvailable = meal.isEditable || meal.status.isReserved,
                                    serverStatus = meal.status.name,
                                    isSelectedByUser = isSelected,
                                    syncTimestampMs = now
                                )
                                offeringCount++
                            }
                        } else if (resolvedSelectedFoodName != null) {
                            val food = foodDao.resolveOrCreateCanonicalFood(
                                rawName = resolvedSelectedFoodName,
                                sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                                serverFoodId = meal.selectedFoodId,
                                rawServerLabel = resolvedSelectedFoodName,
                                isHalfPortionHint = resolvedSelectedFoodName.contains("نیم")
                            )
                            upsertOfferingPreservingId(
                                accountUsername = user,
                                canonicalFoodId = food.canonicalFoodId,
                                dateJalali = normDate,
                                dayOfWeekIndex = day.dayIndex,
                                mealType = mealType.name,
                                diningHallName = meal.diningHall.ifBlank { "سلف دانشگاه" },
                                serverSelfId = meal.selectedSelfId.ifBlank { "-1" },
                                serverFoodId = meal.selectedFoodId,
                                sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                                announcedPriceRials = meal.priceRials,
                                calories = meal.calories.takeIf { it > 0 },
                                isAvailable = meal.isEditable || meal.status.isReserved,
                                serverStatus = meal.status.name,
                                isSelectedByUser = meal.status.isReserved,
                                syncTimestampMs = now
                            )
                            offeringCount++
                        }

                        offeringDao.markStaleOfferingsInSlot(
                            accountUsername = user,
                            dateJalali = normDate,
                            mealType = mealType.name,
                            sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                            syncTimestampMs = now
                        )

                        reconcileWeeklySlotTransactionAndConsumption(
                            user = user,
                            normDate = normDate,
                            mealType = mealType,
                            meal = meal,
                            resolvedFoodName = resolvedSelectedFoodName,
                            now = now
                        )
                    }
                }
            }

            val firstValidDate = menu.days.firstNotNullOfOrNull {
                FoodBasketDateUtils.normalizeJalaliDate(it.dateJalali).takeIf(FoodBasketDateUtils::isValidJalaliDate)
            } ?: "CURRENT"
            syncMetadataDao.upsert(
                SyncMetadataEntity(
                    accountUsername = user,
                    scopeKey = "WEEKLY_MENU:$firstValidDate",
                    lastSyncedAtMs = now,
                    lastOutcome = "SUCCESS",
                    itemCount = offeringCount
                )
            )
        }
        repository.ensureDefaultTagsSeeded(user)
        WidgetUpdateDispatcher.dispatchUpdate(appContext)
    }

    private suspend fun reconcileWeeklySlotTransactionAndConsumption(
        user: String,
        normDate: String,
        mealType: MealType,
        meal: MealItem,
        resolvedFoodName: String?,
        now: Long
    ) {
        val weeklyKey = "weekly_${user}_${normDate}_${mealType.name}"
        val existingWeeklyTx = transactionDao.findByIdempotencyKey(weeklyKey)

        if (meal.status.isReserved && resolvedFoodName != null) {
            val food = foodDao.resolveOrCreateCanonicalFood(
                rawName = resolvedFoodName,
                sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                serverFoodId = meal.selectedFoodId,
                rawServerLabel = resolvedFoodName,
                isHalfPortionHint = resolvedFoodName.contains("نیم")
            )
            val isExplicitFree = meal.priceRials == 0L && meal.priceFormatted.contains("رایگان")
            val candidatePaid = if (isExplicitFree) 0L else null
            val canReuseExistingPaid = existingWeeklyTx != null &&
                existingWeeklyTx.canonicalFoodId == food.canonicalFoodId &&
                existingWeeklyTx.status != NutritionSchemaConstants.TX_CANCELLED

            val txId = transactionDao.upsertByIdempotencyKey(
                MealTransactionEntity(
                    accountUsername = user,
                    canonicalFoodId = food.canonicalFoodId,
                    snapshotFoodName = food.displayName,
                    snapshotDiningHall = meal.diningHall.ifBlank { "سلف دانشگاه" },
                    dateJalali = normDate,
                    mealType = mealType.name,
                    isHalfPortion = food.isHalfPortion,
                    quantity = meal.count.coerceAtLeast(1),
                    announcedPriceRials = meal.priceRials,
                    actualPaidRials = if (canReuseExistingPaid) existingWeeklyTx?.actualPaidRials ?: candidatePaid else candidatePaid,
                    operationSource = if (canReuseExistingPaid) {
                        existingWeeklyTx?.operationSource ?: NutritionSchemaConstants.OP_SERVER_SNAPSHOT_DETECTED
                    } else {
                        NutritionSchemaConstants.OP_SERVER_SNAPSHOT_DETECTED
                    },
                    status = NutritionSchemaConstants.TX_RESERVED,
                    clientIdempotencyKey = weeklyKey,
                    createdAtMs = existingWeeklyTx?.createdAtMs ?: now,
                    updatedAtMs = now,
                    reconciledAtMs = now
                )
            )

            // Consumption strictly stays isolated unless the server explicitly confirms CONSUMED (تحویل داده شده)
            if (meal.status == ReservationStatus.CONSUMED) {
                val logsForDate = consumptionDao.getLogsForDate(user, normDate)
                val hasUserOrServerLogForMeal = logsForDate.any { it.log.mealType == mealType.name }
                if (!hasUserOrServerLogForMeal) {
                    consumptionDao.insertLog(
                        ConsumptionLogEntity(
                            accountUsername = user,
                            canonicalFoodId = food.canonicalFoodId,
                            linkedTransactionId = txId,
                            consumedDateJalali = normDate,
                            mealType = mealType.name,
                            quantity = meal.count.coerceAtLeast(1),
                            wasConsumed = true,
                            experienceRating = null,
                            note = null,
                            sourceBadge = NutritionSchemaConstants.CONSUMPTION_SOURCE_SERVER_DELIVERED,
                            loggedAtMs = now
                        )
                    )
                }
            }
        } else if (existingWeeklyTx != null &&
            (existingWeeklyTx.status == NutritionSchemaConstants.TX_RESERVED ||
                existingWeeklyTx.status == NutritionSchemaConstants.TX_UNCERTAIN)
        ) {
            transactionDao.update(
                existingWeeklyTx.copy(
                    status = NutritionSchemaConstants.TX_CANCELLED,
                    actualPaidRials = 0L,
                    updatedAtMs = now,
                    reconciledAtMs = now
                )
            )
        }
    }

    override fun onWeeklyReserveOutcome(
        accountUsername: String,
        menuBefore: WeeklyMenu,
        mealType: MealType,
        dayIndex: Int,
        foodId: String,
        selfId: String,
        isSuccess: Boolean,
        updatedMenu: WeeklyMenu?,
        isUncertain: Boolean
    ) {
        val user = resolveUsername(accountUsername, updatedMenu?.studentNumber ?: menuBefore.studentNumber)
        if (user.isBlank()) return
        syncScope.launch {
            runCatching {
                onWeeklyReserveOutcomeSuspending(
                    user = user,
                    menuBefore = menuBefore,
                    mealType = mealType,
                    dayIndex = dayIndex,
                    foodId = foodId,
                    selfId = selfId,
                    isSuccess = isSuccess,
                    updatedMenu = updatedMenu,
                    isUncertain = isUncertain
                )
            }.onFailure { err ->
                AppLogger.logWarn(
                    component = "NutritionSyncCoordinator",
                    operation = "SyncWeeklyReserveOutcomeFailed",
                    message = "Weekly reserve sync failed safely: ${err.javaClass.simpleName}"
                )
            }
        }
    }

    suspend fun onWeeklyReserveOutcomeSuspending(
        user: String,
        menuBefore: WeeklyMenu,
        mealType: MealType,
        dayIndex: Int,
        foodId: String,
        selfId: String,
        isSuccess: Boolean,
        updatedMenu: WeeklyMenu?,
        isUncertain: Boolean
    ) {
        val day = menuBefore.days.getOrNull(dayIndex) ?: return
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(day.dateJalali)
        if (!FoodBasketDateUtils.isValidJalaliDate(normDate)) return
        val meal = day.meals[mealType]?.firstOrNull()
        val chosenOption = meal?.availableFoodOptions?.firstOrNull { it.id == foodId }
        val chosenSelfName = meal?.availableSelfOptions?.firstOrNull { it.id == selfId }?.name
            ?: meal?.diningHall?.takeIf { it.isNotBlank() }
            ?: "سلف دانشگاه"
        val rawFoodName = chosenOption?.name ?: meal?.foodName ?: "غذای انتخابی"
        val now = System.currentTimeMillis()
        val key = "weekly_${user}_${normDate}_${mealType.name}"

        database.withTransaction {
            accountDao.upsertProfile(user, menuBefore.studentName)
            val food = foodDao.resolveOrCreateCanonicalFood(
                rawName = rawFoodName,
                sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                serverFoodId = foodId,
                rawServerLabel = rawFoodName,
                isHalfPortionHint = chosenOption?.isHalfPortion ?: rawFoodName.contains("نیم")
            )
            val announcedPrice = chosenOption?.priceRials ?: meal?.priceRials ?: 0L
            val creditDelta = if (isSuccess &&
                updatedMenu != null &&
                menuBefore.creditText.isNotBlank() &&
                updatedMenu.creditText.isNotBlank()
            ) {
                (menuBefore.creditValueRials - updatedMenu.creditValueRials).takeIf { it >= 0L }
            } else {
                null
            }

            val txStatus = when {
                isSuccess -> NutritionSchemaConstants.TX_RESERVED
                isUncertain -> NutritionSchemaConstants.TX_UNCERTAIN
                else -> NutritionSchemaConstants.TX_FAILED
            }

            transactionDao.upsertByIdempotencyKey(
                MealTransactionEntity(
                    accountUsername = user,
                    canonicalFoodId = food.canonicalFoodId,
                    snapshotFoodName = food.displayName,
                    snapshotDiningHall = chosenSelfName,
                    dateJalali = normDate,
                    mealType = mealType.name,
                    isHalfPortion = food.isHalfPortion,
                    quantity = 1,
                    announcedPriceRials = announcedPrice,
                    actualPaidRials = creditDelta,
                    operationSource = NutritionSchemaConstants.OP_WEEKLY_RESERVE,
                    status = txStatus,
                    clientIdempotencyKey = key,
                    updatedAtMs = now,
                    reconciledAtMs = if (isSuccess) now else null
                )
            )
        }

        if (updatedMenu != null) {
            syncWeeklyMenuSuspending(user, updatedMenu)
        } else {
            WidgetUpdateDispatcher.dispatchUpdate(appContext)
        }
    }

    override fun onWeeklyCancelOutcome(
        accountUsername: String,
        menuBefore: WeeklyMenu,
        mealType: MealType,
        dayIndex: Int,
        isSuccess: Boolean,
        updatedMenu: WeeklyMenu?,
        isUncertain: Boolean
    ) {
        val user = resolveUsername(accountUsername, updatedMenu?.studentNumber ?: menuBefore.studentNumber)
        if (user.isBlank()) return
        syncScope.launch {
            runCatching {
                onWeeklyCancelOutcomeSuspending(
                    user = user,
                    menuBefore = menuBefore,
                    mealType = mealType,
                    dayIndex = dayIndex,
                    isSuccess = isSuccess,
                    updatedMenu = updatedMenu,
                    isUncertain = isUncertain
                )
            }.onFailure { err ->
                AppLogger.logWarn(
                    component = "NutritionSyncCoordinator",
                    operation = "SyncWeeklyCancelOutcomeFailed",
                    message = "Weekly cancel sync failed safely: ${err.javaClass.simpleName}"
                )
            }
        }
    }

    suspend fun onWeeklyCancelOutcomeSuspending(
        user: String,
        menuBefore: WeeklyMenu,
        mealType: MealType,
        dayIndex: Int,
        isSuccess: Boolean,
        updatedMenu: WeeklyMenu?,
        isUncertain: Boolean
    ) {
        val day = menuBefore.days.getOrNull(dayIndex) ?: return
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(day.dateJalali)
        if (!FoodBasketDateUtils.isValidJalaliDate(normDate)) return
        val meal = day.meals[mealType]?.firstOrNull()
        val now = System.currentTimeMillis()
        val key = "weekly_${user}_${normDate}_${mealType.name}"

        database.withTransaction {
            val existing = transactionDao.findByIdempotencyKey(key)
            if (existing != null) {
                val nextStatus = when {
                    isSuccess -> NutritionSchemaConstants.TX_CANCELLED
                    isUncertain -> NutritionSchemaConstants.TX_UNCERTAIN
                    else -> existing.status
                }
                transactionDao.update(
                    existing.copy(
                        operationSource = if (isSuccess) NutritionSchemaConstants.OP_WEEKLY_CANCEL else existing.operationSource,
                        status = nextStatus,
                        actualPaidRials = if (isSuccess) 0L else existing.actualPaidRials,
                        updatedAtMs = now,
                        reconciledAtMs = if (isSuccess) now else existing.reconciledAtMs
                    )
                )
            } else if (isSuccess && meal != null && isMeaningfulFoodLabel(meal.foodName)) {
                accountDao.upsertProfile(user, menuBefore.studentName)
                val food = foodDao.resolveOrCreateCanonicalFood(
                    rawName = meal.foodName,
                    sourceType = NutritionSchemaConstants.SOURCE_WEEKLY,
                    serverFoodId = meal.selectedFoodId
                )
                transactionDao.upsertByIdempotencyKey(
                    MealTransactionEntity(
                        accountUsername = user,
                        canonicalFoodId = food.canonicalFoodId,
                        snapshotFoodName = food.displayName,
                        snapshotDiningHall = meal.diningHall.ifBlank { "سلف دانشگاه" },
                        dateJalali = normDate,
                        mealType = mealType.name,
                        isHalfPortion = food.isHalfPortion,
                        quantity = meal.count.coerceAtLeast(1),
                        announcedPriceRials = meal.priceRials,
                        actualPaidRials = 0L,
                        operationSource = NutritionSchemaConstants.OP_WEEKLY_CANCEL,
                        status = NutritionSchemaConstants.TX_CANCELLED,
                        clientIdempotencyKey = key,
                        updatedAtMs = now,
                        reconciledAtMs = now
                    )
                )
            }
        }

        if (updatedMenu != null) {
            syncWeeklyMenuSuspending(user, updatedMenu)
        } else {
            WidgetUpdateDispatcher.dispatchUpdate(appContext)
        }
    }

    override fun onDailySaleStateSynced(accountUsername: String, state: DailySaleState) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        if (user.isBlank()) return
        syncScope.launch {
            runCatching {
                syncDailySaleStateSuspending(user, state)
            }.onFailure { err ->
                AppLogger.logWarn(
                    component = "NutritionSyncCoordinator",
                    operation = "SyncDailySaleFailed",
                    message = "DailySale sync failed safely: ${err.javaClass.simpleName}"
                )
            }
        }
    }

    suspend fun syncDailySaleStateSuspending(accountUsername: String, state: DailySaleState) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(state.dateJalali)
        if (user.isBlank() || !FoodBasketDateUtils.isValidJalaliDate(normDate)) return
        val now = System.currentTimeMillis()
        val dowIndex = FoodBasketDateUtils.jalaliToDayOfWeekIndex(normDate) ?: 0
        var offeringCount = 0

        database.withTransaction {
            accountDao.upsertProfile(
                accountUsername = user,
                lastCreditRials = state.creditRialsSigned,
                lastOnlineSyncAtMs = now
            )

            for (row in state.rows) {
                val mealType = row.meal.toDomainMealType()
                val validFoods = row.foodOptions.filter { it.isValidFood && isMeaningfulFoodLabel(it.name) }
                for (option in validFoods) {
                    val food = foodDao.resolveOrCreateCanonicalFood(
                        rawName = option.name,
                        sourceType = NutritionSchemaConstants.SOURCE_DAILY_SALE,
                        serverFoodId = option.id,
                        rawServerLabel = option.rawLabel,
                        isHalfPortionHint = option.isHalfPortion,
                        calories = row.calorie.takeIf { it > 0 }
                    )
                    val isSelected = row.status == DailySaleRowStatus.PURCHASED && option.id == row.selectedFoodId
                    upsertOfferingPreservingId(
                        accountUsername = user,
                        canonicalFoodId = food.canonicalFoodId,
                        dateJalali = normDate,
                        dayOfWeekIndex = dowIndex,
                        mealType = mealType.name,
                        diningHallName = row.selectedSelfName.ifBlank { "سلف دانشگاه" },
                        serverSelfId = row.selectedSelfId.ifBlank { "-1" },
                        serverFoodId = option.id,
                        sourceType = NutritionSchemaConstants.SOURCE_DAILY_SALE,
                        announcedPriceRials = option.priceRials,
                        calories = row.calorie.takeIf { it > 0 },
                        isAvailable = row.status == DailySaleRowStatus.OPEN,
                        serverStatus = row.status.name,
                        isSelectedByUser = isSelected,
                        syncTimestampMs = now
                    )
                    offeringCount++
                }

                offeringDao.markStaleOfferingsInSlot(
                    accountUsername = user,
                    dateJalali = normDate,
                    mealType = mealType.name,
                    sourceType = NutritionSchemaConstants.SOURCE_DAILY_SALE,
                    syncTimestampMs = now
                )

                val dailyKey = "daily_${user}_${normDate}_${mealType.name}"
                val existingTx = transactionDao.findByIdempotencyKey(dailyKey)

                if (row.status == DailySaleRowStatus.PURCHASED) {
                    val selectedOpt = row.selectedFoodOption
                    val rawName = selectedOpt?.name ?: "غذای روزفروش"
                    val food = foodDao.resolveOrCreateCanonicalFood(
                        rawName = rawName,
                        sourceType = NutritionSchemaConstants.SOURCE_DAILY_SALE,
                        serverFoodId = selectedOpt?.id.orEmpty(),
                        rawServerLabel = selectedOpt?.rawLabel ?: rawName,
                        isHalfPortionHint = selectedOpt?.isHalfPortion ?: false,
                        calories = row.calorie.takeIf { it > 0 }
                    )
                    val verifiedPaid = when {
                        row.buyAmountRials > 0L -> row.buyAmountRials
                        selectedOpt?.priceRials == 0L -> 0L
                        else -> existingTx?.actualPaidRials
                    }
                    transactionDao.upsertByIdempotencyKey(
                        MealTransactionEntity(
                            accountUsername = user,
                            canonicalFoodId = food.canonicalFoodId,
                            snapshotFoodName = food.displayName,
                            snapshotDiningHall = row.selectedSelfName.ifBlank { "سلف دانشگاه" },
                            dateJalali = normDate,
                            mealType = mealType.name,
                            isHalfPortion = food.isHalfPortion,
                            quantity = row.selectedQuantityInt,
                            announcedPriceRials = selectedOpt?.priceRials ?: row.buyAmountRials,
                            actualPaidRials = verifiedPaid,
                            operationSource = existingTx?.operationSource ?: NutritionSchemaConstants.OP_DAILY_SALE_BUY,
                            status = NutritionSchemaConstants.TX_PURCHASED,
                            clientIdempotencyKey = dailyKey,
                            createdAtMs = existingTx?.createdAtMs ?: now,
                            updatedAtMs = now,
                            reconciledAtMs = now
                        )
                    )
                } else if (existingTx != null && existingTx.status == NutritionSchemaConstants.TX_UNCERTAIN) {
                    transactionDao.update(
                        existingTx.copy(
                            status = NutritionSchemaConstants.TX_FAILED,
                            updatedAtMs = now,
                            reconciledAtMs = now
                        )
                    )
                }
            }

            syncMetadataDao.upsert(
                SyncMetadataEntity(
                    accountUsername = user,
                    scopeKey = "DAILY_SALE:$normDate",
                    lastSyncedAtMs = now,
                    lastOutcome = "SUCCESS",
                    itemCount = offeringCount
                )
            )
        }
        repository.ensureDefaultTagsSeeded(user)
        WidgetUpdateDispatcher.dispatchUpdate(appContext)
    }

    override fun onDailySalePurchaseOutcome(
        accountUsername: String,
        stateBefore: DailySaleState,
        rowBefore: DailySaleRow,
        selectedFood: DailySaleFoodOption,
        quantity: Int,
        outcome: DailySalePurchaseOutcome?,
        isUncertain: Boolean
    ) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        if (user.isBlank()) return
        syncScope.launch {
            runCatching {
                onDailySalePurchaseOutcomeSuspending(
                    user = user,
                    stateBefore = stateBefore,
                    rowBefore = rowBefore,
                    selectedFood = selectedFood,
                    quantity = quantity,
                    outcome = outcome,
                    isUncertain = isUncertain
                )
            }.onFailure { err ->
                AppLogger.logWarn(
                    component = "NutritionSyncCoordinator",
                    operation = "SyncDailySalePurchaseFailed",
                    message = "DailySale purchase sync failed safely: ${err.javaClass.simpleName}"
                )
            }
        }
    }

    suspend fun onDailySalePurchaseOutcomeSuspending(
        user: String,
        stateBefore: DailySaleState,
        rowBefore: DailySaleRow,
        selectedFood: DailySaleFoodOption,
        quantity: Int,
        outcome: DailySalePurchaseOutcome?,
        isUncertain: Boolean
    ) {
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(
            outcome?.updatedState?.dateJalali?.takeIf { it.isNotBlank() } ?: stateBefore.dateJalali
        )
        if (!FoodBasketDateUtils.isValidJalaliDate(normDate)) return
        val mealType = rowBefore.meal.toDomainMealType()
        val now = System.currentTimeMillis()
        val dailyKey = "daily_${user}_${normDate}_${mealType.name}"

        database.withTransaction {
            accountDao.upsertProfile(user)
            val food = foodDao.resolveOrCreateCanonicalFood(
                rawName = selectedFood.name,
                sourceType = NutritionSchemaConstants.SOURCE_DAILY_SALE,
                serverFoodId = selectedFood.id,
                rawServerLabel = selectedFood.rawLabel,
                isHalfPortionHint = selectedFood.isHalfPortion,
                calories = rowBefore.calorie.takeIf { it > 0 }
            )
            val updatedRow = outcome?.updatedState?.rows?.firstOrNull { it.meal == rowBefore.meal }
            val paidRials = when {
                outcome?.isSuccess == true -> {
                    val serverAmount = updatedRow?.buyAmountRials?.takeIf { it > 0L }
                    val creditDelta = (stateBefore.creditRialsSigned - outcome.updatedState.creditRialsSigned)
                        .takeIf { it >= 0L }
                    serverAmount ?: creditDelta ?: if (selectedFood.priceRials == 0L) 0L else null
                }
                else -> null
            }

            val txStatus = when {
                outcome?.isSuccess == true -> NutritionSchemaConstants.TX_PURCHASED
                isUncertain -> NutritionSchemaConstants.TX_UNCERTAIN
                else -> NutritionSchemaConstants.TX_FAILED
            }

            transactionDao.upsertByIdempotencyKey(
                MealTransactionEntity(
                    accountUsername = user,
                    canonicalFoodId = food.canonicalFoodId,
                    snapshotFoodName = food.displayName,
                    snapshotDiningHall = rowBefore.selectedSelfName.ifBlank { "سلف دانشگاه" },
                    dateJalali = normDate,
                    mealType = mealType.name,
                    isHalfPortion = food.isHalfPortion,
                    quantity = quantity.coerceAtLeast(1),
                    announcedPriceRials = selectedFood.priceRials * quantity.coerceAtLeast(1),
                    actualPaidRials = paidRials,
                    operationSource = NutritionSchemaConstants.OP_DAILY_SALE_BUY,
                    status = txStatus,
                    clientIdempotencyKey = dailyKey,
                    updatedAtMs = now,
                    reconciledAtMs = if (outcome?.isSuccess == true) now else null
                )
            )
        }

        if (outcome != null) {
            syncDailySaleStateSuspending(user, outcome.updatedState)
        } else {
            WidgetUpdateDispatcher.dispatchUpdate(appContext)
        }
    }

    override fun onFoodBasketSlotSynced(accountUsername: String, slot: BasketSlot, item: BasketItemState?) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        if (user.isBlank()) return
        syncScope.launch {
            runCatching {
                syncFoodBasketSlotSuspending(user, slot, item)
            }.onFailure { err ->
                AppLogger.logWarn(
                    component = "NutritionSyncCoordinator",
                    operation = "SyncBasketSlotFailed",
                    message = "FoodBasket sync failed safely: ${err.javaClass.simpleName}"
                )
            }
        }
    }

    suspend fun syncFoodBasketSlotSuspending(user: String, slot: BasketSlot, item: BasketItemState?) {
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(slot.jalaliDate)
        if (!FoodBasketDateUtils.isValidJalaliDate(normDate)) return
        val now = System.currentTimeMillis()
        val mealType = slot.mealType.mealType
        val txKey = "basket_${user}_${normDate}_${mealType.name}_${slot.reserveType.formValue}"

        database.withTransaction {
            accountDao.upsertProfile(user)
            if (item != null && isMeaningfulFoodLabel(item.foodName)) {
                val food = foodDao.resolveOrCreateCanonicalFood(
                    rawName = item.foodName,
                    sourceType = NutritionSchemaConstants.SOURCE_FOOD_BASKET,
                    serverFoodId = "",
                    rawServerLabel = item.foodName,
                    isHalfPortionHint = item.foodName.contains("نیم")
                )
                val reserveRials = FoodNormalizationUtil.parsePriceRials(item.reservePrice)
                val saleRials = FoodNormalizationUtil.parsePriceRials(item.salePrice)
                val status = when (item.status) {
                    BasketStatus.IN_BASKET -> NutritionSchemaConstants.TX_IN_BASKET
                    BasketStatus.RESERVED -> NutritionSchemaConstants.TX_RESERVED
                    BasketStatus.NO_RESERVATION -> NutritionSchemaConstants.TX_CANCELLED
                    BasketStatus.UNKNOWN -> NutritionSchemaConstants.TX_UNCERTAIN
                }
                transactionDao.upsertByIdempotencyKey(
                    MealTransactionEntity(
                        accountUsername = user,
                        canonicalFoodId = food.canonicalFoodId,
                        snapshotFoodName = food.displayName,
                        snapshotDiningHall = item.selfName.ifBlank { "سلف دانشگاه" },
                        dateJalali = normDate,
                        mealType = mealType.name,
                        isHalfPortion = food.isHalfPortion,
                        quantity = item.count.coerceAtLeast(1),
                        announcedPriceRials = saleRials ?: reserveRials ?: 0L,
                        actualPaidRials = reserveRials,
                        operationSource = if (item.status == BasketStatus.IN_BASKET) {
                            NutritionSchemaConstants.OP_FOOD_BASKET_PUT
                        } else {
                            NutritionSchemaConstants.OP_FOOD_BASKET_CANCEL
                        },
                        status = status,
                        serverReferenceId = item.reservationId.takeIf { it.isNotBlank() },
                        clientIdempotencyKey = txKey,
                        updatedAtMs = now,
                        reconciledAtMs = now
                    )
                )
            }
            syncMetadataDao.upsert(
                SyncMetadataEntity(
                    accountUsername = user,
                    scopeKey = "FOOD_BASKET:$normDate",
                    lastSyncedAtMs = now,
                    lastOutcome = "SUCCESS",
                    itemCount = if (item != null) 1 else 0
                )
            )
        }
        WidgetUpdateDispatcher.dispatchUpdate(appContext)
    }

    override fun onFoodBasketActionOutcome(
        accountUsername: String,
        action: BasketActionButton,
        itemBefore: BasketItemState,
        updatedItem: BasketItemState?,
        isSuccess: Boolean,
        isUncertain: Boolean
    ) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        if (user.isBlank()) return
        syncScope.launch {
            runCatching {
                onFoodBasketActionOutcomeSuspending(user, action, itemBefore, updatedItem, isSuccess, isUncertain)
            }.onFailure { err ->
                AppLogger.logWarn(
                    component = "NutritionSyncCoordinator",
                    operation = "SyncBasketActionFailed",
                    message = "FoodBasket action sync failed safely: ${err.javaClass.simpleName}"
                )
            }
        }
    }

    suspend fun onFoodBasketActionOutcomeSuspending(
        user: String,
        action: BasketActionButton,
        itemBefore: BasketItemState,
        updatedItem: BasketItemState?,
        isSuccess: Boolean,
        isUncertain: Boolean
    ) {
        val effectiveItem = updatedItem ?: itemBefore
        val slot = effectiveItem.slot
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(slot.jalaliDate)
        if (!FoodBasketDateUtils.isValidJalaliDate(normDate)) return
        val now = System.currentTimeMillis()
        val mealType = slot.mealType.mealType
        val txKey = "basket_${user}_${normDate}_${mealType.name}_${slot.reserveType.formValue}"

        database.withTransaction {
            accountDao.upsertProfile(user)
            val food = foodDao.resolveOrCreateCanonicalFood(
                rawName = effectiveItem.foodName,
                sourceType = NutritionSchemaConstants.SOURCE_FOOD_BASKET,
                serverFoodId = "",
                rawServerLabel = effectiveItem.foodName,
                isHalfPortionHint = effectiveItem.foodName.contains("نیم")
            )
            val reserveRials = FoodNormalizationUtil.parsePriceRials(effectiveItem.reservePrice)
            val saleRials = FoodNormalizationUtil.parsePriceRials(effectiveItem.salePrice)
            val nextStatus = when {
                isUncertain -> NutritionSchemaConstants.TX_UNCERTAIN
                isSuccess && action == BasketActionButton.ACCEPT -> NutritionSchemaConstants.TX_IN_BASKET
                isSuccess && action == BasketActionButton.CANCEL -> NutritionSchemaConstants.TX_RESERVED
                else -> NutritionSchemaConstants.TX_FAILED
            }

            transactionDao.upsertByIdempotencyKey(
                MealTransactionEntity(
                    accountUsername = user,
                    canonicalFoodId = food.canonicalFoodId,
                    snapshotFoodName = food.displayName,
                    snapshotDiningHall = effectiveItem.selfName.ifBlank { "سلف دانشگاه" },
                    dateJalali = normDate,
                    mealType = mealType.name,
                    isHalfPortion = food.isHalfPortion,
                    quantity = effectiveItem.count.coerceAtLeast(1),
                    announcedPriceRials = saleRials ?: reserveRials ?: 0L,
                    actualPaidRials = reserveRials,
                    operationSource = if (action == BasketActionButton.ACCEPT) {
                        NutritionSchemaConstants.OP_FOOD_BASKET_PUT
                    } else {
                        NutritionSchemaConstants.OP_FOOD_BASKET_CANCEL
                    },
                    status = nextStatus,
                    serverReferenceId = effectiveItem.reservationId.takeIf { it.isNotBlank() },
                    clientIdempotencyKey = txKey,
                    updatedAtMs = now,
                    reconciledAtMs = if (isSuccess) now else null
                )
            )
        }
        WidgetUpdateDispatcher.dispatchUpdate(appContext)
    }

    private suspend fun upsertOfferingPreservingId(
        accountUsername: String,
        canonicalFoodId: Long,
        dateJalali: String,
        dayOfWeekIndex: Int,
        mealType: String,
        diningHallName: String,
        serverSelfId: String,
        serverFoodId: String,
        sourceType: String,
        announcedPriceRials: Long,
        calories: Int?,
        isAvailable: Boolean,
        serverStatus: String?,
        isSelectedByUser: Boolean,
        syncTimestampMs: Long
    ) {
        val existing = offeringDao.findUniqueOffering(
            accountUsername = accountUsername,
            dateJalali = dateJalali,
            mealType = mealType,
            serverSelfId = serverSelfId,
            canonicalFoodId = canonicalFoodId,
            sourceType = sourceType
        )
        offeringDao.upsertOffering(
            MenuOfferingEntity(
                offeringId = existing?.offeringId ?: 0L,
                accountUsername = accountUsername,
                canonicalFoodId = canonicalFoodId,
                dateJalali = dateJalali,
                dayOfWeekIndex = dayOfWeekIndex,
                mealType = mealType,
                diningHallName = diningHallName,
                serverSelfId = serverSelfId,
                serverFoodId = serverFoodId,
                sourceType = sourceType,
                announcedPriceRials = announcedPriceRials,
                isFree = announcedPriceRials <= 0L,
                calories = calories ?: existing?.calories,
                isAvailable = isAvailable,
                serverStatus = serverStatus,
                isSelectedByUser = isSelectedByUser,
                isRemovedFromLatestSync = false,
                lastSyncedAtMs = syncTimestampMs
            )
        )
    }

    private fun resolveUsername(primary: String, fallback: String): String {
        val normPrimary = FoodNormalizationUtil.normalizeAccountUsername(primary)
        if (normPrimary.isNotBlank()) return normPrimary
        return FoodNormalizationUtil.normalizeAccountUsername(fallback)
    }

    private fun isMeaningfulFoodLabel(raw: String): Boolean {
        val norm = FoodNormalizationUtil.normalizeFoodText(raw)
        if (norm.isBlank() || norm == "-") return false
        return norm != "رزرو نشده" &&
            norm != "تعریف نشده" &&
            norm != "نامشخص" &&
            norm != "وعده ای تعریف نشده است"
    }

    private fun com.example.data.model.DailySaleMeal.toDomainMealType(): MealType = when (this) {
        com.example.data.model.DailySaleMeal.BREAKFAST -> MealType.BREAKFAST
        com.example.data.model.DailySaleMeal.LUNCH -> MealType.LUNCH
        com.example.data.model.DailySaleMeal.DINNER -> MealType.DINNER
    }
}
