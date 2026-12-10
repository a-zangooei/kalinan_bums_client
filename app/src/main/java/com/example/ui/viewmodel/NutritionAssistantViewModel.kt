package com.example.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.nutrition.AccountProfileEntity
import com.example.data.local.nutrition.AnalyticsPeriod
import com.example.data.local.nutrition.CanonicalFoodProfile
import com.example.data.local.nutrition.ConsumptionLogEntity
import com.example.data.local.nutrition.CullinanDatabase
import com.example.data.local.nutrition.ExpenseSummary
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.FoodTagEntity
import com.example.data.local.nutrition.HabitAnalyticsSummary
import com.example.data.local.nutrition.HistoryMealEntry
import com.example.data.local.nutrition.MealRecommenderEngine
import com.example.data.local.nutrition.MealTransactionEntity
import com.example.data.local.nutrition.MenuOfferingWithFood
import com.example.data.local.nutrition.NutritionAnalyticsEngine
import com.example.data.local.nutrition.NutritionBackupManager
import com.example.data.local.nutrition.NutritionPreferencesDataStore
import com.example.data.local.nutrition.NutritionSchemaConstants
import com.example.data.local.nutrition.OfflineCachedWeekSummary
import com.example.data.local.nutrition.PlannedMealPreview
import com.example.data.local.nutrition.RecommendedFoodCandidate
import com.example.data.local.nutrition.RecommenderSettings
import com.example.data.local.nutrition.RoomNutritionRepository
import com.example.data.local.nutrition.SyncMetadataEntity
import com.example.data.local.nutrition.TodayWidgetSnapshot
import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MealType
import com.example.data.model.WeeklyMenu
import com.example.widget.WidgetUpdateDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class OfflineMenuUiState(
    val isLoading: Boolean = false,
    val menu: WeeklyMenu? = null,
    val availableWeeks: List<OfflineCachedWeekSummary> = emptyList(),
    val selectedWeekIndex: Int = 0,
    val selectedDayIndex: Int = 0,
    val selectedMealFilter: MealType? = null,
    val lastSyncedAtMs: Long? = null
)

@Immutable
data class NutritionHubUiState(
    val accountUsername: String = "",
    val todayDateJalali: String = "",
    val selectedPeriod: AnalyticsPeriod = AnalyticsPeriod.CURRENT_WEEK,
    val isLocalStudentOnly: Boolean = false,
    val recommenderSettings: RecommenderSettings = RecommenderSettings(),
    val todaySnapshot: TodayWidgetSnapshot? = null,
    val upcomingRecommendations: List<RecommendedFoodCandidate> = emptyList(),
    val excludedRecommendations: List<RecommendedFoodCandidate> = emptyList(),
    val weeklyPlanPreview: List<PlannedMealPreview> = emptyList(),
    val expenseSummary: ExpenseSummary? = null,
    val habitSummary: HabitAnalyticsSummary? = null,
    val foodProfiles: List<CanonicalFoodProfile> = emptyList(),
    val historyEntries: List<HistoryMealEntry> = emptyList(),
    val tags: List<FoodTagEntity> = emptyList(),
    val syncMetadata: List<SyncMetadataEntity> = emptyList(),
    val allLocalProfiles: List<AccountProfileEntity> = emptyList(),
    val feedbackMessage: String? = null
)

private data class AccountContext(
    val username: String = "",
    val isLocalStudentOnly: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class NutritionAssistantViewModel @JvmOverloads constructor(
    application: Application,
    private val database: CullinanDatabase = CullinanDatabase.getInstance(application),
    private val repository: RoomNutritionRepository = RoomNutritionRepository(database),
    private val prefsStore: NutritionPreferencesDataStore = NutritionPreferencesDataStore(application),
    private val backupManager: NutritionBackupManager = NutritionBackupManager(database),
    private val todayDateProvider: () -> String = { FoodBasketDateUtils.currentTehranJalaliDate() }
) : AndroidViewModel(application) {

    private val accountContext = MutableStateFlow(AccountContext())
    private val selectedPeriod = MutableStateFlow(AnalyticsPeriod.CURRENT_WEEK)
    private val feedbackMessage = MutableStateFlow<String?>(null)

    private val _uiState = MutableStateFlow(NutritionHubUiState(todayDateJalali = todayDateProvider()))
    val uiState: StateFlow<NutritionHubUiState> = _uiState.asStateFlow()

    private val _offlineMenuState = MutableStateFlow(OfflineMenuUiState())
    val offlineMenuState: StateFlow<OfflineMenuUiState> = _offlineMenuState.asStateFlow()

    init {
        viewModelScope.launch {
            observeAccountPipeline().collect { state ->
                _uiState.value = state
            }
        }
    }

    fun setActiveAccount(username: String, isLocalStudentOnly: Boolean) {
        val norm = FoodNormalizationUtil.normalizeAccountUsername(username)
        val previousUsername = accountContext.value.username
        if (norm != previousUsername) {
            feedbackMessage.value = null
        }
        accountContext.value = AccountContext(username = norm, isLocalStudentOnly = isLocalStudentOnly)
        if (norm.isNotBlank()) {
            viewModelScope.launch {
                repository.ensureDefaultTagsSeeded(norm)
            }
            loadOfflineMenus(norm, 0)
        }
    }

    fun clearSession() {
        accountContext.value = AccountContext()
        _offlineMenuState.value = OfflineMenuUiState()
        feedbackMessage.value = null
    }

    fun loadOfflineMenus(username: String = accountContext.value.username, weekIndex: Int = 0) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(username)
        if (user.isBlank()) return
        viewModelScope.launch {
            _offlineMenuState.update { it.copy(isLoading = true) }
            val result = repository.getCachedOfflineWeeklyMenus(user, weekIndex)
            _offlineMenuState.update { prev ->
                prev.copy(
                    isLoading = false,
                    menu = result.menu,
                    availableWeeks = result.availableWeeks,
                    selectedWeekIndex = result.selectedWeekIndex,
                    selectedDayIndex = 0,
                    lastSyncedAtMs = result.lastSyncedAtMs
                )
            }
        }
    }

    fun selectOfflineDay(index: Int) {
        _offlineMenuState.update { it.copy(selectedDayIndex = index.coerceIn(0, 6)) }
    }

    fun selectOfflineMealFilter(filter: MealType?) {
        val lunchOnly = accountContext.value.isLocalStudentOnly
        val resolved = if (lunchOnly) MealType.LUNCH else filter
        _offlineMenuState.update { it.copy(selectedMealFilter = resolved) }
    }

    fun setPeriod(period: AnalyticsPeriod) {
        selectedPeriod.value = period
    }

    fun clearFeedback() {
        feedbackMessage.value = null
    }

    fun markEntryConsumed(entry: HistoryMealEntry, wasConsumed: Boolean, rating: Int? = null, note: String? = null) {
        val user = accountContext.value.username
        if (user.isBlank()) return
        val mealEnum = MealType.entries.firstOrNull { it.name == entry.mealType } ?: MealType.LUNCH
        viewModelScope.launch {
            repository.logConsumption(
                accountUsername = user,
                canonicalFoodId = entry.canonicalFoodId,
                dateJalali = entry.dateJalali,
                mealType = mealEnum,
                wasConsumed = wasConsumed,
                linkedTransactionId = entry.transaction?.transactionId,
                quantity = entry.transaction?.quantity ?: 1,
                experienceRating = rating,
                note = note
            )
            WidgetUpdateDispatcher.dispatchUpdate(getApplication())
            feedbackMessage.value = if (wasConsumed) {
                "وضعیت مصرف واقعی ثبت شد."
            } else {
                "به‌عنوان «رزرو‌شده ولی مصرف‌نشده» ثبت شد."
            }
        }
    }

    fun logManualFoodConsumption(
        foodName: String,
        dateJalali: String,
        mealType: MealType,
        experienceRating: Int?,
        note: String?
    ) {
        val user = accountContext.value.username
        if (user.isBlank() || foodName.isBlank()) return
        val normDate = FoodBasketDateUtils.normalizeJalaliDate(dateJalali)
        if (!FoodBasketDateUtils.isValidJalaliDate(normDate)) {
            feedbackMessage.value = "فرمت تاریخ جلالی معتبر نیست."
            return
        }
        viewModelScope.launch {
            repository.logManualFoodByName(
                accountUsername = user,
                foodName = foodName,
                dateJalali = normDate,
                mealType = mealType,
                experienceRating = experienceRating,
                note = note
            )
            WidgetUpdateDispatcher.dispatchUpdate(getApplication())
            feedbackMessage.value = "غذای مصرف‌شده در تاریخچه ثبت شد."
        }
    }

    fun deleteConsumptionLog(consumptionId: Long) {
        viewModelScope.launch {
            repository.deleteConsumptionLog(consumptionId)
            WidgetUpdateDispatcher.dispatchUpdate(getApplication())
            feedbackMessage.value = "رکورد مصرف حذف شد."
        }
    }

    fun saveFoodPreference(
        canonicalFoodId: Long,
        personalRating: Int?,
        ratingScaleMax: Int,
        sentiment: String,
        isInPersonalList: Boolean,
        priorityRank: Int,
        customCategory: String?,
        personalNote: String?,
        selectedTagNames: List<String>
    ) {
        val user = accountContext.value.username
        if (user.isBlank()) return
        viewModelScope.launch {
            repository.updateFoodPreference(
                accountUsername = user,
                canonicalFoodId = canonicalFoodId,
                personalRating = personalRating,
                ratingScaleMax = ratingScaleMax,
                sentiment = sentiment,
                isInPersonalList = isInPersonalList,
                priorityRank = priorityRank,
                customCategory = customCategory,
                personalNote = personalNote,
                selectedTagNames = selectedTagNames
            )
            feedbackMessage.value = "ترجیحات و امتیاز غذا ذخیره شد."
        }
    }

    fun togglePersonalList(canonicalFoodId: Long, inList: Boolean, priorityRank: Int? = null) {
        val user = accountContext.value.username
        if (user.isBlank()) return
        viewModelScope.launch {
            repository.setPersonalListMembership(
                accountUsername = user,
                canonicalFoodId = canonicalFoodId,
                inList = inList,
                priorityRank = priorityRank
            )
            feedbackMessage.value = if (inList) {
                "به فهرست غذایی شخصی اضافه شد."
            } else {
                "از فهرست غذایی شخصی حذف شد."
            }
        }
    }

    fun updateRecommenderSettings(transform: (RecommenderSettings) -> RecommenderSettings) {
        viewModelScope.launch {
            prefsStore.updateSettings(transform)
            feedbackMessage.value = "تنظیمات پیشنهاددهی بروزرسانی شد."
        }
    }

    suspend fun exportBackupJson(): Result<String> {
        val user = accountContext.value.username
        if (user.isBlank()) return Result.failure(IllegalStateException("حساب فعالی انتخاب نشده است."))
        return runCatching { backupManager.exportAccountToJson(user) }
    }

    fun importBackupJson(json: String) {
        val user = accountContext.value.username
        if (user.isBlank()) return
        viewModelScope.launch {
            runCatching {
                backupManager.importAccountFromJson(
                    jsonString = json,
                    targetUsernameOverride = user
                )
            }.onSuccess { summary ->
                WidgetUpdateDispatcher.dispatchUpdate(getApplication())
                loadOfflineMenus(user, 0)
                feedbackMessage.value =
                    "بازیابی انجام شد: ${summary.importedPreferencesCount} ترجیح، ${summary.importedConsumptionLogsCount} مصرف، ${summary.importedTransactionsCount} تراکنش."
            }.onFailure { err ->
                feedbackMessage.value = "خطا در خواندن فایل پشتیبان: ${err.message ?: "ساختار نامعتبر"}"
            }
        }
    }

    fun clearAccountData(targetUsername: String) {
        val norm = FoodNormalizationUtil.normalizeAccountUsername(targetUsername)
        if (norm.isBlank()) return
        viewModelScope.launch {
            repository.clearAccountData(norm)
            WidgetUpdateDispatcher.dispatchUpdate(getApplication())
            if (norm == accountContext.value.username) {
                _offlineMenuState.value = OfflineMenuUiState()
            } else {
                loadOfflineMenus(accountContext.value.username, 0)
            }
            feedbackMessage.value = "داده‌های محلی حساب $norm پاک‌سازی شد."
        }
    }

    fun clearAllNutritionDatabase() {
        viewModelScope.launch {
            repository.clearAllNutritionData()
            WidgetUpdateDispatcher.dispatchUpdate(getApplication())
            _offlineMenuState.value = OfflineMenuUiState()
            feedbackMessage.value = "تمام داده‌های پایگاه داده تغذیه پاک‌سازی شد."
        }
    }

    fun observeFoodOfferingHistory(canonicalFoodId: Long): Flow<List<MenuOfferingWithFood>> {
        val user = accountContext.value.username
        if (user.isBlank()) return flowOf(emptyList())
        return database.menuOfferingDao().observeHistoryForFood(user, canonicalFoodId)
    }

    private fun observeAccountPipeline(): Flow<NutritionHubUiState> {
        return combine(
            accountContext,
            selectedPeriod,
            prefsStore.settingsFlow,
            repository.observeAllProfiles(),
            feedbackMessage
        ) { ctx, period, settings, allProfiles, feedback ->
            PipelineInputs(ctx, period, settings, allProfiles, feedback)
        }.flatMapLatest { inputs ->
            val user = inputs.ctx.username
            val today = todayDateProvider()
            if (user.isBlank()) {
                return@flatMapLatest flowOf(
                    NutritionHubUiState(
                        todayDateJalali = today,
                        selectedPeriod = inputs.period,
                        isLocalStudentOnly = inputs.ctx.isLocalStudentOnly,
                        recommenderSettings = inputs.settings,
                        allLocalProfiles = inputs.allProfiles,
                        feedbackMessage = inputs.feedback
                    )
                )
            }

            val weekAhead = FoodBasketDateUtils.addDaysJalali(today, 6) ?: today
            val coreFlow = combine(
                repository.observeAllFoodProfiles(user),
                repository.observeTransactions(user),
                repository.observeConsumptionLogs(user),
                repository.observeTags(user),
                repository.observeSyncMetadata(user)
            ) { profiles, tx, logsWithFood, tags, syncMeta ->
                CoreAccountData(profiles, tx, logsWithFood, tags, syncMeta)
            }

            coreFlow.combine(
                repository.observeOfferingsInRange(user, today, weekAhead)
            ) { core, upcomingOfferings ->
                buildHubUiState(
                    inputs = inputs,
                    today = today,
                    core = core,
                    upcomingOfferings = upcomingOfferings
                )
            }
        }
    }

    private fun buildHubUiState(
        inputs: PipelineInputs,
        today: String,
        core: CoreAccountData,
        upcomingOfferings: List<MenuOfferingWithFood>
    ): NutritionHubUiState {
        val user = inputs.ctx.username
        val lunchOnly = inputs.ctx.isLocalStudentOnly
        val logsOnly = core.logsWithFood.map { it.log }
        val prefsMap = core.foodProfiles.mapNotNull { fp ->
            fp.preference?.let { fp.food.canonicalFoodId to it }
        }.toMap()
        val foodsOnly = core.foodProfiles.map { it.food }

        val expenseSummary = NutritionAnalyticsEngine.computeExpenseSummary(
            period = inputs.period,
            transactions = core.transactions,
            weeklyBudgetRials = inputs.settings.weeklyBudgetRials,
            todayJalali = today
        )
        val habitSummary = NutritionAnalyticsEngine.computeHabitAnalytics(
            period = inputs.period,
            foods = foodsOnly,
            transactions = core.transactions,
            consumptionLogs = logsOnly,
            preferences = prefsMap.values.toList(),
            todayJalali = today
        )

        val recentHalls = core.transactions
            .filter { it.status == NutritionSchemaConstants.TX_RESERVED || it.status == NutritionSchemaConstants.TX_PURCHASED }
            .groupBy { it.snapshotDiningHall }
            .entries
            .sortedByDescending { it.value.size }
            .take(2)
            .map { it.key }
            .toSet()

        val filteredUpcoming = upcomingOfferings.filter {
            it.offering.isAvailable &&
                !it.offering.isRemovedFromLatestSync &&
                (!lunchOnly || it.offering.mealType == MealType.LUNCH.name)
        }
        val todayOfferings = filteredUpcoming.filter { it.offering.dateJalali == today }
        val rankingInput = if (todayOfferings.isNotEmpty()) todayOfferings else filteredUpcoming
        val allRanked = MealRecommenderEngine.rankCandidates(
            offerings = rankingInput,
            preferencesByFoodId = prefsMap,
            consumedLogs = logsOnly,
            recentPreferredHalls = recentHalls,
            settings = inputs.settings,
            referenceDateJalali = today,
            includeExcluded = true
        )

        val weeklyPlanPreview = MealRecommenderEngine.buildWeeklyPlanPreview(
            offerings = filteredUpcoming,
            preferencesByFoodId = prefsMap,
            consumedLogs = logsOnly,
            recentPreferredHalls = recentHalls,
            settings = inputs.settings,
            isLunchOnlyMode = lunchOnly,
            todayJalali = today
        )

        val todaySnapshot = buildTodaySnapshotFromMemory(
            accountUsername = user,
            profile = inputs.allProfiles.firstOrNull { it.accountUsername == user },
            todayDate = today,
            isLocalStudentOnly = lunchOnly,
            todayOfferings = upcomingOfferings.filter { it.offering.dateJalali == today },
            todayTx = core.transactions.filter { it.dateJalali == today },
            todayLogs = core.logsWithFood.filter { it.log.consumedDateJalali == today }
        )

        val historyEntries = buildHistoryEntries(
            transactions = core.transactions,
            logsWithFood = core.logsWithFood
        )

        return NutritionHubUiState(
            accountUsername = user,
            todayDateJalali = today,
            selectedPeriod = inputs.period,
            isLocalStudentOnly = lunchOnly,
            recommenderSettings = inputs.settings,
            todaySnapshot = todaySnapshot,
            upcomingRecommendations = allRanked.filter { it.excludedReason == null }.take(10),
            excludedRecommendations = allRanked.filter { it.excludedReason != null },
            weeklyPlanPreview = weeklyPlanPreview,
            expenseSummary = expenseSummary,
            habitSummary = habitSummary,
            foodProfiles = core.foodProfiles,
            historyEntries = historyEntries,
            tags = core.tags,
            syncMetadata = core.syncMeta,
            allLocalProfiles = inputs.allProfiles,
            feedbackMessage = inputs.feedback
        )
    }

    private fun buildHistoryEntries(
        transactions: List<MealTransactionEntity>,
        logsWithFood: List<com.example.data.local.nutrition.ConsumptionWithFood>
    ): List<HistoryMealEntry> {
        val logsByTxId = logsWithFood.filter { it.log.linkedTransactionId != null }
            .groupBy { it.log.linkedTransactionId!! }

        val entries = mutableListOf<HistoryMealEntry>()
        for (tx in transactions) {
            val linkedLogs = logsByTxId[tx.transactionId].orEmpty().map { it.log }
            val resLabel = when (tx.status) {
                NutritionSchemaConstants.TX_RESERVED -> "رزرو‌شده"
                NutritionSchemaConstants.TX_PURCHASED -> "خرید روزفروش"
                NutritionSchemaConstants.TX_IN_BASKET -> "در سبد فروش"
                NutritionSchemaConstants.TX_CANCELLED -> "لغوشده"
                NutritionSchemaConstants.TX_UNCERTAIN -> "نامشخص (نیازمند بررسی)"
                else -> "ناموفق"
            }
            val latestLog = linkedLogs.maxByOrNull { it.loggedAtMs }
            val consLabel = when {
                latestLog?.wasConsumed == true -> "مصرف‌شده"
                latestLog?.wasConsumed == false -> "رزرو شد ولی مصرف نشد"
                else -> "ثبت‌نشده"
            }
            entries.add(
                HistoryMealEntry(
                    transaction = tx,
                    consumptionLogs = linkedLogs,
                    foodDisplayName = tx.snapshotFoodName,
                    canonicalFoodId = tx.canonicalFoodId,
                    mealType = tx.mealType,
                    dateJalali = tx.dateJalali,
                    diningHall = tx.snapshotDiningHall,
                    reservationStatusLabel = resLabel,
                    consumptionStatusLabel = consLabel
                )
            )
        }

        val unlinkedLogs = logsWithFood.filter { it.log.linkedTransactionId == null }
        for (item in unlinkedLogs) {
            entries.add(
                HistoryMealEntry(
                    transaction = null,
                    consumptionLogs = listOf(item.log),
                    foodDisplayName = item.food.displayName,
                    canonicalFoodId = item.food.canonicalFoodId,
                    mealType = item.log.mealType,
                    dateJalali = item.log.consumedDateJalali,
                    diningHall = "ثبت دستی",
                    reservationStatusLabel = "بدون رزرو قبلی",
                    consumptionStatusLabel = if (item.log.wasConsumed) "مصرف‌شده (بدون رزرو)" else "مصرف‌نشده"
                )
            )
        }

        return entries.sortedWith(
            compareByDescending<HistoryMealEntry> { it.dateJalali }
                .thenBy { FoodNormalizationUtil.mealTypeOrder(it.mealType) }
        )
    }

    private fun buildTodaySnapshotFromMemory(
        accountUsername: String,
        profile: AccountProfileEntity?,
        todayDate: String,
        isLocalStudentOnly: Boolean,
        todayOfferings: List<MenuOfferingWithFood>,
        todayTx: List<MealTransactionEntity>,
        todayLogs: List<com.example.data.local.nutrition.ConsumptionWithFood>
    ): TodayWidgetSnapshot {
        val visibleTypes = if (isLocalStudentOnly) {
            listOf(MealType.LUNCH)
        } else {
            listOf(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER)
        }
        val items = visibleTypes.map { mealType ->
            val activeTx = todayTx.firstOrNull {
                it.mealType == mealType.name &&
                    (it.status == NutritionSchemaConstants.TX_PURCHASED ||
                        it.status == NutritionSchemaConstants.TX_RESERVED ||
                        it.status == NutritionSchemaConstants.TX_IN_BASKET)
            }
            val selectedOff = todayOfferings.firstOrNull {
                it.offering.mealType == mealType.name && it.offering.isSelectedByUser
            }
            val log = todayLogs.firstOrNull { it.log.mealType == mealType.name }
            com.example.data.local.nutrition.TodayMealSummaryItem(
                mealType = mealType,
                titlePersian = mealType.titlePersian,
                foodName = activeTx?.snapshotFoodName ?: selectedOff?.food?.displayName ?: log?.food?.displayName,
                canonicalFoodId = activeTx?.canonicalFoodId ?: selectedOff?.food?.canonicalFoodId ?: log?.food?.canonicalFoodId,
                diningHall = activeTx?.snapshotDiningHall ?: selectedOff?.offering?.diningHallName,
                announcedPriceRials = activeTx?.announcedPriceRials ?: selectedOff?.offering?.announcedPriceRials,
                actualPaidRials = activeTx?.actualPaidRials,
                reservationStatusLabel = when {
                    activeTx?.status == NutritionSchemaConstants.TX_IN_BASKET -> "در سبد فروش"
                    activeTx?.status == NutritionSchemaConstants.TX_PURCHASED -> "خرید روزفروش"
                    activeTx?.status == NutritionSchemaConstants.TX_RESERVED -> "رزرو‌شده"
                    selectedOff != null -> "رزرو‌شده"
                    todayOfferings.any { it.offering.mealType == mealType.name } -> "رزرو نشده"
                    else -> null
                },
                isReservedOrPurchased = activeTx != null || selectedOff != null,
                isInBasket = activeTx?.status == NutritionSchemaConstants.TX_IN_BASKET,
                consumptionStateLabel = when {
                    log?.log?.wasConsumed == true -> "مصرف‌شده"
                    log?.log?.wasConsumed == false -> "مصرف‌نشده"
                    else -> null
                },
                wasConsumed = log?.log?.wasConsumed,
                calories = selectedOff?.offering?.calories ?: selectedOff?.food?.defaultCalories
            )
        }
        return TodayWidgetSnapshot(
            accountUsername = accountUsername,
            studentDisplayName = profile?.studentDisplayName.orEmpty(),
            todayDateJalali = todayDate,
            dayNamePersian = FoodBasketDateUtils.persianDayName(todayDate),
            isLocalStudentOnly = isLocalStudentOnly,
            hasCachedTodayMenu = todayOfferings.isNotEmpty() || todayTx.isNotEmpty(),
            lastSyncedAtMs = todayOfferings.maxOfOrNull { it.offering.lastSyncedAtMs } ?: profile?.lastOnlineSyncAtMs,
            meals = items
        )
    }

    private data class PipelineInputs(
        val ctx: AccountContext,
        val period: AnalyticsPeriod,
        val settings: RecommenderSettings,
        val allProfiles: List<AccountProfileEntity>,
        val feedback: String?
    )

    private data class CoreAccountData(
        val foodProfiles: List<CanonicalFoodProfile>,
        val transactions: List<MealTransactionEntity>,
        val logsWithFood: List<com.example.data.local.nutrition.ConsumptionWithFood>,
        val tags: List<FoodTagEntity>,
        val syncMeta: List<SyncMetadataEntity>
    )
}
