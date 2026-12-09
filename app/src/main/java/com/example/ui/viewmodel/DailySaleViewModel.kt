package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.nutrition.NutritionSyncSink
import com.example.data.logger.AppLogger
import com.example.data.model.DailySaleFoodOption
import com.example.data.model.DailySaleMeal
import com.example.data.model.DailySaleRow
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.DailySaleSessionExpiredException
import com.example.data.model.DailySaleState
import com.example.data.model.DailySaleUncertainTimeoutException
import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MandatorySurveyException
import com.example.data.model.UnreadMessagesException
import com.example.data.repository.DailySaleDataSource
import com.example.data.repository.DailySaleRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Immutable
data class PendingDailySalePurchase(
    val row: DailySaleRow,
    val selectedFood: DailySaleFoodOption,
    val selfName: String,
    val quantity: Int,
    val totalPriceRials: Long,
    val currentCreditRials: Long,
    val projectedCreditRials: Long
)

@Immutable
data class DailySaleFeedback(
    val message: String,
    val isSuccess: Boolean,
    val isWarning: Boolean = false
)

@Immutable
data class DailySaleUiState(
    val jalaliDateInput: String = "",
    val pageState: DailySaleState? = null,
    val isInitializingPage: Boolean = false,
    val isRefreshingDate: Boolean = false,
    val isUpdatingDropdown: Boolean = false,
    val isExecutingPurchase: Boolean = false,
    val isRecoveringFromTimeout: Boolean = false,
    val isPollingActive: Boolean = false,
    val pollAttemptCount: Int = 0,
    val maxPollAttempts: Int = DEFAULT_MAX_POLL_ATTEMPTS,
    val pendingPurchase: PendingDailySalePurchase? = null,
    val feedbackBanner: DailySaleFeedback? = null,
    val errorMessage: String? = null,
    val hasUnreadMessagesBlocked: Boolean = false,
    val surveyBlockInfo: SurveyBlockInfo? = null,
    val sessionExpiredMessage: String? = null
) {
    val isBusy: Boolean
        get() = isInitializingPage || isRefreshingDate || isUpdatingDropdown ||
            isExecutingPurchase || isRecoveringFromTimeout

    companion object {
        const val DEFAULT_MAX_POLL_ATTEMPTS = 60
    }
}

class DailySaleViewModel(
    private val repository: DailySaleDataSource = DailySaleRepository(),
    private val pollIntervalMs: Long = 5_000L,
    private val maxPollAttempts: Int = DailySaleUiState.DEFAULT_MAX_POLL_ATTEMPTS,
    private val todayDateProvider: () -> String = { FoodBasketDateUtils.currentTehranJalaliDate() },
    private val nowElapsedMsProvider: () -> Long = { System.currentTimeMillis() },
    private val pollDelay: suspend (Long) -> Unit = { delay(it) },
    private val nutritionSyncSink: NutritionSyncSink? = null,
    private val accountUsernameProvider: () -> String = { "" }
) : ViewModel() {

    private val _uiState = MutableStateFlow(DailySaleUiState(maxPollAttempts = maxPollAttempts))
    val uiState: StateFlow<DailySaleUiState> = _uiState.asStateFlow()

    private val _isTransactionInProgress = MutableStateFlow(false)
    val isTransactionInProgress: StateFlow<Boolean> = _isTransactionInProgress.asStateFlow()

    private var pageLoadJob: Job? = null
    private var refreshDateJob: Job? = null
    private var dropdownJob: Job? = null
    private var pollingJob: Job? = null
    private var purchaseJob: Job? = null
    private var lastPurchaseActionMs: Long = 0L

    fun ensurePageLoaded() {
        val current = _uiState.value
        if (current.pageState == null && !current.isInitializingPage && !current.isExecutingPurchase) {
            refreshPage()
        }
    }

    fun refreshPage() {
        if (_uiState.value.isExecutingPurchase || _uiState.value.isRecoveringFromTimeout) return
        stopPolling(reason = "page_refresh")
        pageLoadJob?.cancel()
        pageLoadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInitializingPage = true,
                    errorMessage = null,
                    sessionExpiredMessage = null,
                    hasUnreadMessagesBlocked = false,
                    surveyBlockInfo = null
                )
            }
            val result = repository.openPage()
            result.onSuccess { loaded ->
                nutritionSyncSink?.onDailySaleStateSynced(accountUsernameProvider(), loaded)
                _uiState.update { prev ->
                    val effectiveDate = prev.jalaliDateInput.ifBlank { loaded.dateJalali }
                    prev.copy(
                        isInitializingPage = false,
                        pageState = loaded,
                        jalaliDateInput = effectiveDate,
                        pendingPurchase = null,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                applyFailureError(err, defaultMsg = "خطا در بارگذاری صفحه خرید روزفروش")
            }
        }
    }

    fun onDateChanged(newDate: String) {
        stopPolling(reason = "date_changed")
        val normalized = FoodBasketDateUtils.toEnglishDigits(newDate)
        _uiState.update {
            it.copy(
                jalaliDateInput = normalized,
                errorMessage = null
            )
        }
    }

    fun selectDateAndRefresh(dateJalali: String) {
        stopPolling(reason = "calendar_date_selected")
        val normalized = FoodBasketDateUtils.normalizeJalaliDate(dateJalali)
        _uiState.update {
            it.copy(
                jalaliDateInput = normalized,
                errorMessage = null
            )
        }
        refreshDateStatus()
    }

    fun fillTodayAndRefresh() {
        stopPolling(reason = "today_selected")
        val today = _uiState.value.pageState?.defaultTodayJalali?.takeIf { it.isNotBlank() }
            ?: todayDateProvider()
        _uiState.update {
            it.copy(
                jalaliDateInput = today,
                errorMessage = null
            )
        }
        if (_uiState.value.pageState != null) {
            refreshDateStatus()
        }
    }

    fun refreshDateStatus() {
        val current = _uiState.value
        if (current.isExecutingPurchase || current.isRecoveringFromTimeout) return
        val activePage = current.pageState
        if (activePage == null) {
            refreshPage()
            return
        }
        val normalizedDate = FoodBasketDateUtils.normalizeJalaliDate(
            current.jalaliDateInput.ifBlank { activePage.dateJalali }
        )
        if (!FoodBasketDateUtils.isValidJalaliDate(normalizedDate)) {
            _uiState.update {
                it.copy(errorMessage = "فرمت تاریخ جلالی نامعتبر است (مثال: 1405/09/15).")
            }
            return
        }

        stopPolling(reason = "manual_refresh")
        refreshDateJob?.cancel()
        refreshDateJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    jalaliDateInput = normalizedDate,
                    isRefreshingDate = true,
                    errorMessage = null,
                    feedbackBanner = null,
                    sessionExpiredMessage = null,
                    hasUnreadMessagesBlocked = false,
                    surveyBlockInfo = null
                )
            }
            val result = repository.refreshDate(normalizedDate, activePage)
            result.onSuccess { reload ->
                nutritionSyncSink?.onDailySaleStateSynced(accountUsernameProvider(), reload.state)
                _uiState.update { prev ->
                    prev.copy(
                        isRefreshingDate = false,
                        pageState = reload.state,
                        jalaliDateInput = reload.state.dateJalali.ifBlank { normalizedDate },
                        feedbackBanner = buildToastFeedback(
                            toastType = reload.toastType,
                            toastMessage = reload.toastMessage
                        ),
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                applyFailureError(err, defaultMsg = "خطا در استعلام وضعیت روزفروش از سرور")
            }
        }
    }

    fun startPolling() {
        val current = _uiState.value
        if (current.isPollingActive) return
        if (current.isExecutingPurchase || current.isRecoveringFromTimeout) return

        val activePage = current.pageState
        if (activePage == null) {
            _uiState.update {
                it.copy(errorMessage = "ابتدا صفحه روزفروش باید بارگذاری شود.")
            }
            return
        }
        if (activePage.rows.any { it.status == DailySaleRowStatus.OPEN }) {
            _uiState.update {
                it.copy(
                    feedbackBanner = DailySaleFeedback(
                        message = "هم‌اکنون حداقل یک وعده برای خرید باز است.",
                        isSuccess = true
                    )
                )
            }
            return
        }
        val targetDate = FoodBasketDateUtils.normalizeJalaliDate(
            current.jalaliDateInput.ifBlank { activePage.dateJalali }
        )
        if (!FoodBasketDateUtils.isValidJalaliDate(targetDate)) {
            _uiState.update {
                it.copy(errorMessage = "لطفاً پیش از شروع پایش یک تاریخ جلالی معتبر وارد کنید.")
            }
            return
        }

        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            AppLogger.logAction("DailySale controlled polling started (date=$targetDate, intervalMs=$pollIntervalMs)")
            _uiState.update {
                it.copy(
                    jalaliDateInput = targetDate,
                    isPollingActive = true,
                    pollAttemptCount = 0,
                    errorMessage = null,
                    feedbackBanner = null
                )
            }

            var attempt = 0
            while (isActive && attempt < maxPollAttempts) {
                val stateNow = _uiState.value
                val latestPage = stateNow.pageState
                if (!stateNow.isPollingActive ||
                    latestPage == null ||
                    stateNow.isExecutingPurchase ||
                    stateNow.isRecoveringFromTimeout
                ) {
                    break
                }

                attempt++
                _uiState.update { it.copy(pollAttemptCount = attempt) }

                val result = repository.refreshDate(targetDate, latestPage)
                var shouldStop = false
                result.onSuccess { reload ->
                    nutritionSyncSink?.onDailySaleStateSynced(accountUsernameProvider(), reload.state)
                    val hasUnlocked = reload.state.rows.any { it.status == DailySaleRowStatus.OPEN }
                    _uiState.update { prev ->
                        prev.copy(
                            pageState = reload.state,
                            jalaliDateInput = reload.state.dateJalali.ifBlank { targetDate },
                            feedbackBanner = when {
                                hasUnlocked -> DailySaleFeedback(
                                    message = "بازه خرید روزفروش باز شد! لطفاً غذا را بررسی و در صورت تمایل خرید را تأیید کنید.",
                                    isSuccess = true
                                )
                                !reload.toastMessage.isNullOrBlank() -> buildToastFeedback(
                                    toastType = reload.toastType,
                                    toastMessage = reload.toastMessage
                                )
                                else -> prev.feedbackBanner
                            }
                        )
                    }
                    if (hasUnlocked) {
                        shouldStop = true
                    }
                }.onFailure { err ->
                    applyFailureError(err, defaultMsg = "پایش وضعیت به‌دلیل خطای ارتباطی متوقف شد.")
                    shouldStop = true
                }

                if (shouldStop || attempt >= maxPollAttempts) {
                    if (!shouldStop && attempt >= maxPollAttempts) {
                        _uiState.update { prev ->
                            prev.copy(
                                feedbackBanner = DailySaleFeedback(
                                    message = "پایش کنترل‌شده پس از $maxPollAttempts استعلام بدون باز شدن وعده متوقف شد.",
                                    isSuccess = false,
                                    isWarning = true
                                )
                            )
                        }
                    }
                    break
                }

                pollDelay(pollIntervalMs)
            }

            _uiState.update { it.copy(isPollingActive = false) }
            AppLogger.logAction("DailySale controlled polling stopped (attempts=$attempt)")
        }
    }

    fun stopPolling(reason: String = "user_stopped") {
        val wasActive = _uiState.value.isPollingActive || pollingJob?.isActive == true
        pollingJob?.cancel()
        pollingJob = null
        if (wasActive) {
            _uiState.update { it.copy(isPollingActive = false) }
            AppLogger.logAction("DailySale polling cancelled (reason=$reason)")
        }
    }

    fun onTabVisibilityChanged(isActive: Boolean) {
        if (!isActive) {
            stopPolling(reason = "tab_inactive")
        }
    }

    fun selectSelf(meal: DailySaleMeal, selfId: String) {
        val activePage = _uiState.value.pageState ?: return
        if (_uiState.value.isExecutingPurchase || _uiState.value.isRecoveringFromTimeout) return

        val targetRow = activePage.rows.firstOrNull { it.meal == meal } ?: return
        if (targetRow.status != DailySaleRowStatus.OPEN || targetRow.selectedSelfId == selfId) return

        val updatedState = updateRowSelectionInState(activePage, meal) { row ->
            row.copy(selectedSelfId = selfId)
        }
        _uiState.update { it.copy(pageState = updatedState, errorMessage = null) }

        val validSelfCount = targetRow.selfOptions.count { it.isValidSelf }
        if (validSelfCount > 1) {
            dropdownJob?.cancel()
            dropdownJob = viewModelScope.launch {
                _uiState.update { it.copy(isUpdatingDropdown = true) }
                val res = repository.changeSelf(meal, updatedState)
                res.onSuccess { reload ->
                    _uiState.update { prev ->
                        prev.copy(
                            isUpdatingDropdown = false,
                            pageState = reload.state,
                            errorMessage = null
                        )
                    }
                }.onFailure { err ->
                    applyFailureError(err, defaultMsg = "خطا در دریافت لیست غذاهای سلف انتخاب‌شده")
                }
            }
        }
    }

    fun selectFood(meal: DailySaleMeal, foodId: String) {
        val activePage = _uiState.value.pageState ?: return
        if (_uiState.value.isExecutingPurchase || _uiState.value.isRecoveringFromTimeout) return

        val updatedState = updateRowSelectionInState(activePage, meal) { row ->
            if (row.status == DailySaleRowStatus.OPEN) row.copy(selectedFoodId = foodId) else row
        }
        _uiState.update { it.copy(pageState = updatedState, errorMessage = null) }
    }

    fun selectCount(meal: DailySaleMeal, count: String) {
        val activePage = _uiState.value.pageState ?: return
        if (_uiState.value.isExecutingPurchase || _uiState.value.isRecoveringFromTimeout) return

        val updatedState = updateRowSelectionInState(activePage, meal) { row ->
            if (row.status == DailySaleRowStatus.OPEN) row.copy(selectedCount = count) else row
        }
        _uiState.update { it.copy(pageState = updatedState, errorMessage = null) }
    }

    fun requestPurchaseConfirmation(meal: DailySaleMeal) {
        stopPolling(reason = "purchase_dialog_opened")
        val current = _uiState.value
        if (current.isBusy) return
        val activePage = current.pageState ?: return
        val row = activePage.rows.firstOrNull { it.meal == meal } ?: return
        if (row.status != DailySaleRowStatus.OPEN) {
            _uiState.update {
                it.copy(errorMessage = "این وعده برای خرید باز نیست.")
            }
            return
        }
        val selectedFood = row.selectedFoodOption
        if (selectedFood == null || !selectedFood.isValidFood) {
            _uiState.update {
                it.copy(errorMessage = "لطفاً ابتدا غذای مورد نظر خود را انتخاب کنید.")
            }
            return
        }

        val totalCost = row.estimatedTotalRials
        val currentCredit = activePage.creditRialsSigned
        _uiState.update {
            it.copy(
                pendingPurchase = PendingDailySalePurchase(
                    row = row,
                    selectedFood = selectedFood,
                    selfName = row.selectedSelfName,
                    quantity = row.selectedQuantityInt,
                    totalPriceRials = totalCost,
                    currentCreditRials = currentCredit,
                    projectedCreditRials = currentCredit - totalCost
                ),
                errorMessage = null
            )
        }
    }

    fun dismissPurchaseConfirmation() {
        _uiState.update { it.copy(pendingPurchase = null) }
    }

    fun confirmAndPurchase() {
        val current = _uiState.value
        val pending = current.pendingPurchase ?: return
        val activePage = current.pageState ?: return

        val nowMs = nowElapsedMsProvider()
        if (current.isExecutingPurchase ||
            current.isRecoveringFromTimeout ||
            _isTransactionInProgress.value ||
            (nowMs - lastPurchaseActionMs) < 600L
        ) {
            return
        }
        lastPurchaseActionMs = nowMs

        stopPolling(reason = "purchase_confirmed")
        _isTransactionInProgress.value = true
        _uiState.update {
            it.copy(
                pendingPurchase = null,
                isExecutingPurchase = true,
                errorMessage = null,
                feedbackBanner = null
            )
        }

        purchaseJob = viewModelScope.launch {
            try {
                val result = repository.purchaseMeal(
                    targetRow = pending.row,
                    state = activePage
                )
                result.onSuccess { outcome ->
                    nutritionSyncSink?.onDailySalePurchaseOutcome(
                        accountUsername = accountUsernameProvider(),
                        stateBefore = activePage,
                        rowBefore = pending.row,
                        selectedFood = pending.selectedFood,
                        quantity = pending.quantity,
                        outcome = outcome,
                        isUncertain = false
                    )
                    _uiState.update { prev ->
                        prev.copy(
                            isExecutingPurchase = false,
                            pageState = outcome.updatedState,
                            jalaliDateInput = outcome.updatedState.dateJalali.ifBlank { prev.jalaliDateInput },
                            feedbackBanner = DailySaleFeedback(
                                message = outcome.toastMessage,
                                isSuccess = outcome.isSuccess,
                                isWarning = !outcome.isSuccess && outcome.toastType.equals("warning", ignoreCase = true)
                            ),
                            errorMessage = null
                        )
                    }
                }.onFailure { err ->
                    if (err is DailySaleUncertainTimeoutException) {
                        nutritionSyncSink?.onDailySalePurchaseOutcome(
                            accountUsername = accountUsernameProvider(),
                            stateBefore = activePage,
                            rowBefore = pending.row,
                            selectedFood = pending.selectedFood,
                            quantity = pending.quantity,
                            outcome = null,
                            isUncertain = true
                        )
                        recoverAfterPurchaseTimeout(
                            targetMeal = pending.row.meal,
                            stateBeforePurchase = activePage
                        )
                    } else {
                        nutritionSyncSink?.onDailySalePurchaseOutcome(
                            accountUsername = accountUsernameProvider(),
                            stateBefore = activePage,
                            rowBefore = pending.row,
                            selectedFood = pending.selectedFood,
                            quantity = pending.quantity,
                            outcome = null,
                            isUncertain = false
                        )
                        applyFailureError(err, defaultMsg = "خطا در ثبت خرید روزفروش")
                    }
                }
            } finally {
                _isTransactionInProgress.value = false
                _uiState.update {
                    it.copy(
                        isExecutingPurchase = false,
                        isRecoveringFromTimeout = false
                    )
                }
            }
        }
    }

    private suspend fun recoverAfterPurchaseTimeout(
        targetMeal: DailySaleMeal,
        stateBeforePurchase: DailySaleState
    ) {
        _uiState.update {
            it.copy(
                isExecutingPurchase = false,
                isRecoveringFromTimeout = true,
                feedbackBanner = DailySaleFeedback(
                    message = "ارتباط شبکه هنگام ثبت خرید قطع شد؛ در حال استعلام وضعیت واقعی از سرور...",
                    isSuccess = false,
                    isWarning = true
                )
            )
        }

        val probeResult = repository.refreshDate(stateBeforePurchase.dateJalali, stateBeforePurchase)
        probeResult.onSuccess { reload ->
            nutritionSyncSink?.onDailySaleStateSynced(accountUsernameProvider(), reload.state)
            val recoveredRow = reload.state.rows.firstOrNull { it.meal == targetMeal }
            val wasPurchased = recoveredRow?.status == DailySaleRowStatus.PURCHASED
            _uiState.update { prev ->
                prev.copy(
                    isRecoveringFromTimeout = false,
                    pageState = reload.state,
                    feedbackBanner = if (wasPurchased) {
                        DailySaleFeedback(
                            message = "ارتباط حین ثبت قطع شد، اما استعلام مجدد نشان داد خرید ${targetMeal.titlePersian} در سرور ثبت شده است.",
                            isSuccess = true
                        )
                    } else {
                        DailySaleFeedback(
                            message = "ارتباط شبکه هنگام ثبت خرید قطع شد؛ وضعیت فعلی از سرور بازیابی شد و خریدی ثبت نشده است.",
                            isSuccess = false,
                            isWarning = true
                        )
                    }
                )
            }
        }.onFailure { probeErr ->
            applyFailureError(
                probeErr,
                defaultMsg = "ارتباط هنگام خرید قطع شد و استعلام وضعیت نیز با خطا مواجه گردید. لطفاً پیش از تلاش مجدد صفحه را تازه‌سازی کنید."
            )
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackBanner = null, errorMessage = null) }
    }

    fun cancelNonTransactionalRequests() {
        stopPolling(reason = "cancel_non_transactional")
        pageLoadJob?.cancel()
        refreshDateJob?.cancel()
        dropdownJob?.cancel()
        _uiState.update {
            it.copy(
                isInitializingPage = false,
                isRefreshingDate = false,
                isUpdatingDropdown = false,
                isPollingActive = false
            )
        }
    }

    fun clearSession() {
        stopPolling(reason = "clear_session")
        pageLoadJob?.cancel()
        refreshDateJob?.cancel()
        dropdownJob?.cancel()
        purchaseJob?.cancel()
        _isTransactionInProgress.value = false
        lastPurchaseActionMs = 0L
        _uiState.value = DailySaleUiState(maxPollAttempts = maxPollAttempts)
    }

    private fun updateRowSelectionInState(
        state: DailySaleState,
        meal: DailySaleMeal,
        transform: (DailySaleRow) -> DailySaleRow
    ): DailySaleState {
        return state.copy(
            rows = state.rows.map { row ->
                if (row.meal == meal) transform(row) else row
            }
        )
    }

    private fun buildToastFeedback(toastType: String?, toastMessage: String?): DailySaleFeedback? {
        if (toastMessage.isNullOrBlank()) return null
        val isSuccess = toastType.equals("success", ignoreCase = true)
        val isWarning = toastType.equals("warning", ignoreCase = true) || toastType.equals("info", ignoreCase = true)
        return DailySaleFeedback(
            message = toastMessage,
            isSuccess = isSuccess,
            isWarning = isWarning
        )
    }

    private fun applyFailureError(err: Throwable, defaultMsg: String) {
        if (err is CancellationException) throw err
        when (err) {
            is DailySaleSessionExpiredException -> {
                _uiState.update {
                    it.copy(
                        isInitializingPage = false,
                        isRefreshingDate = false,
                        isUpdatingDropdown = false,
                        isExecutingPurchase = false,
                        isRecoveringFromTimeout = false,
                        isPollingActive = false,
                        sessionExpiredMessage = err.message ?: "نشست کاربری شما منقضی شده است."
                    )
                }
            }
            is UnreadMessagesException -> {
                _uiState.update {
                    it.copy(
                        isInitializingPage = false,
                        isRefreshingDate = false,
                        isUpdatingDropdown = false,
                        isExecutingPurchase = false,
                        isRecoveringFromTimeout = false,
                        isPollingActive = false,
                        hasUnreadMessagesBlocked = true
                    )
                }
            }
            is MandatorySurveyException -> {
                _uiState.update {
                    it.copy(
                        isInitializingPage = false,
                        isRefreshingDate = false,
                        isUpdatingDropdown = false,
                        isExecutingPurchase = false,
                        isRecoveringFromTimeout = false,
                        isPollingActive = false,
                        surveyBlockInfo = SurveyBlockInfo(
                            message = err.surveyMessage,
                            surveyUrl = err.surveyUrl
                        )
                    )
                }
            }
            else -> {
                _uiState.update {
                    it.copy(
                        isInitializingPage = false,
                        isRefreshingDate = false,
                        isUpdatingDropdown = false,
                        isExecutingPurchase = false,
                        isRecoveringFromTimeout = false,
                        isPollingActive = false,
                        errorMessage = err.message ?: defaultMsg
                    )
                }
            }
        }
    }
}
