package com.example.data.repository

import com.example.data.logger.AppLogger
import com.example.data.logger.LogContext
import com.example.data.logger.LogEntry
import com.example.data.logger.LogLevel
import com.example.data.model.DailySaleMeal
import com.example.data.model.DailySalePurchaseOutcome
import com.example.data.model.DailySaleReloadResult
import com.example.data.model.DailySaleRow
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.DailySaleSessionExpiredException
import com.example.data.model.DailySaleState
import com.example.data.model.DailySaleUncertainTimeoutException
import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MandatorySurveyException
import com.example.data.model.UnreadMessagesException
import com.example.data.network.CullinanHttpClient
import com.example.data.parser.DailySaleParser
import com.example.data.parser.DeltaParser
import com.example.data.parser.DeltaResponse
import com.example.data.parser.PageClassifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import java.io.IOException

interface DailySaleDataSource {
    suspend fun openPage(): Result<DailySaleState>
    suspend fun refreshDate(dateJalali: String, state: DailySaleState): Result<DailySaleReloadResult>
    suspend fun changeSelf(meal: DailySaleMeal, state: DailySaleState): Result<DailySaleReloadResult>
    suspend fun purchaseMeal(targetRow: DailySaleRow, state: DailySaleState): Result<DailySalePurchaseOutcome>
}

class DailySaleRepository : DailySaleDataSource {

    override suspend fun openPage(): Result<DailySaleState> = withContext(Dispatchers.IO) {
        val flowId = AppLogger.generateFlowId("daily_get")
        AppLogger.log(
            LogEntry(
                timestamp = "",
                level = LogLevel.INFO,
                component = "DailySaleRepository",
                operation = "OpenDailySalePage",
                flowId = flowId,
                message = "Fetching DailyReservation.aspx initial form"
            )
        )

        CullinanHttpClient.portalSessionMutex.withLock {
            try {
                val request = Request.Builder()
                    .url(CullinanHttpClient.DAILY_RESERVATION_URL)
                    .get()
                    .header("Referer", CullinanHttpClient.DEFAULT_PAGE_URL)
                    .tag(LogContext::class.java, LogContext(flowId, "DailySaleGetPage"))
                    .build()

                var isSuccessful = false
                var responseCode = 0
                var finalUrl = ""
                var html = ""
                CullinanHttpClient.executeCall(request).use { response ->
                    isSuccessful = response.isSuccessful
                    responseCode = response.code
                    finalUrl = response.request.url.toString()
                    if (isSuccessful) {
                        html = response.body?.string() ?: ""
                    }
                }

                if (!isSuccessful) {
                    AppLogger.logError(
                        tag = "DailySaleRepository",
                        message = "OpenDailySalePage failed with HTTP $responseCode",
                        flowId = flowId,
                        operation = "OpenDailySalePageHttpError",
                        errorCategory = "DAILY_SALE_HTTP_$responseCode"
                    )
                    return@withLock Result.failure(Exception("خطا در بارگذاری صفحه خرید روزفروش ($responseCode)"))
                }

                val classification = PageClassifier.classify(html, responseCode, finalUrl, flowId = flowId)
                if (classification.pageType != PageClassifier.TYPE_DAILY_RESERVATION) {
                    return@withLock Result.failure(mapGateOrInvalidPageException(classification))
                }

                val state = DailySaleParser.parseInitialPage(html)
                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = LogLevel.INFO,
                        component = "DailySaleRepository",
                        operation = "OpenDailySalePageSuccess",
                        flowId = flowId,
                        message = "Loaded DailyReservation.aspx (httpStatus=$responseCode, date=${state.dateJalali}, openCount=${state.rows.count { it.status == DailySaleRowStatus.OPEN }}, vsLen=${state.webFormsState.viewState.length})"
                    )
                )
                Result.success(state)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.logError(
                    tag = "DailySaleRepository",
                    message = "OpenDailySalePage exception: ${e.javaClass.simpleName}",
                    throwable = e,
                    flowId = flowId,
                    operation = "OpenDailySalePageException",
                    errorCategory = "DAILY_SALE_GET_ERROR"
                )
                Result.failure(e)
            }
        }
    }

    override suspend fun refreshDate(
        dateJalali: String,
        state: DailySaleState
    ): Result<DailySaleReloadResult> = withContext(Dispatchers.IO) {
        val normalizedDate = FoodBasketDateUtils.normalizeJalaliDate(dateJalali)
        val flowId = AppLogger.generateFlowId("daily_goto")

        if (state.webFormsState.viewState.isBlank()) {
            return@withContext Result.failure(Exception("وضعیت فرم صفحه آماده نیست؛ لطفاً صفحه را تازه‌سازی کنید."))
        }

        AppLogger.log(
            LogEntry(
                timestamp = "",
                level = LogLevel.INFO,
                component = "DailySaleRepository",
                operation = "DailySaleGoToDate",
                flowId = flowId,
                message = "Querying DailyReservation date=$normalizedDate"
            )
        )

        CullinanHttpClient.portalSessionMutex.withLock {
            try {
                val formBody = DailySaleFormBuilder.buildGoToDateBody(
                    dateJalali = normalizedDate,
                    state = state
                )
                val postResult = executeDeltaPost(
                    formBody = formBody,
                    flowId = flowId,
                    operationTag = "DailySaleGoToDate",
                    isFinancialMutation = false
                )

                val reloadResult = DailySaleParser.parseUpdatePanelDelta(
                    deltaResponse = postResult.deltaResponse,
                    previousState = state
                )

                val openMeals = reloadResult.state.rows
                    .filter { it.status == DailySaleRowStatus.OPEN }
                    .joinToString(",") { it.meal.name.lowercase() }
                    .ifBlank { "none" }
                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = LogLevel.INFO,
                        component = "DailySaleRepository",
                        operation = "DailySaleGoToDateSuccess",
                        flowId = flowId,
                        message = "GoToDate completed (httpStatus=${postResult.responseCode}, openMeals=$openMeals, toastType=${reloadResult.toastType ?: "none"}, hasAlert=${!reloadResult.state.alertMessage.isNullOrBlank()}, vsLen=${reloadResult.state.webFormsState.viewState.length})"
                    )
                )

                Result.success(reloadResult)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.logError(
                    tag = "DailySaleRepository",
                    message = "DailySaleGoToDate failed: ${e.javaClass.simpleName}",
                    throwable = e,
                    flowId = flowId,
                    operation = "DailySaleGoToDateFailure",
                    errorCategory = "DAILY_SALE_GOTO_ERROR"
                )
                Result.failure(e)
            }
        }
    }

    override suspend fun changeSelf(
        meal: DailySaleMeal,
        state: DailySaleState
    ): Result<DailySaleReloadResult> = withContext(Dispatchers.IO) {
        val flowId = AppLogger.generateFlowId("daily_self")
        if (state.webFormsState.viewState.isBlank()) {
            return@withContext Result.failure(Exception("وضعیت فرم صفحه آماده نیست؛ لطفاً صفحه را تازه‌سازی کنید."))
        }

        CullinanHttpClient.portalSessionMutex.withLock {
            try {
                val formBody = DailySaleFormBuilder.buildDropdownChangeBody(
                    controlName = DailySaleFormBuilder.drpSelfControlName(meal),
                    state = state
                )
                val postResult = executeDeltaPost(
                    formBody = formBody,
                    flowId = flowId,
                    operationTag = "DailySaleChangeSelf",
                    isFinancialMutation = false
                )
                val result = DailySaleParser.parseUpdatePanelDelta(
                    deltaResponse = postResult.deltaResponse,
                    previousState = state
                )
                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = LogLevel.INFO,
                        component = "DailySaleRepository",
                        operation = "DailySaleChangeSelfSuccess",
                        flowId = flowId,
                        message = "Self dropdown refreshed (meal=${meal.name.lowercase()}, httpStatus=${postResult.responseCode}, vsLen=${result.state.webFormsState.viewState.length})"
                    )
                )
                Result.success(result)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.logError(
                    tag = "DailySaleRepository",
                    message = "DailySaleChangeSelf failed: ${e.javaClass.simpleName}",
                    throwable = e,
                    flowId = flowId,
                    operation = "DailySaleChangeSelfFailure",
                    errorCategory = "DAILY_SALE_SELF_CHANGE_ERROR"
                )
                Result.failure(e)
            }
        }
    }

    /**
     * Executes a single non-retried financial purchase POST (btnSave).
     * Never retries automatically; wraps IOExceptions as DailySaleUncertainTimeoutException
     * so the ViewModel recovers server truth with imgbtnGoToDate before any further action.
     */
    override suspend fun purchaseMeal(
        targetRow: DailySaleRow,
        state: DailySaleState
    ): Result<DailySalePurchaseOutcome> = withContext(Dispatchers.IO) {
        val flowId = AppLogger.generateFlowId("daily_save")

        if (targetRow.status != DailySaleRowStatus.OPEN) {
            return@withContext Result.failure(Exception("این وعده در حال حاضر باز نیست و امکان خرید ندارد."))
        }
        val selectedFood = targetRow.selectedFoodOption
        if (selectedFood == null || !selectedFood.isValidFood) {
            return@withContext Result.failure(Exception("غذای معتبری برای خرید انتخاب نشده است."))
        }
        if (state.webFormsState.viewState.isBlank()) {
            return@withContext Result.failure(Exception("اطلاعات فرم صفحه منقضی شده است؛ لطفاً ابتدا تازه‌سازی کنید."))
        }

        val mealTag = targetRow.meal.name.lowercase()
        AppLogger.log(
            LogEntry(
                timestamp = "",
                level = LogLevel.INFO,
                component = "DailySaleRepository",
                operation = "DailySalePurchase",
                flowId = flowId,
                message = "Executing DailyReservation btnSave (date=${state.dateJalali}, meal=$mealTag)"
            )
        )

        CullinanHttpClient.portalSessionMutex.withLock {
            try {
                val formBody = DailySaleFormBuilder.buildSaveBody(
                    targetMeal = targetRow.meal,
                    state = state
                )
                val postResult = executeDeltaPost(
                    formBody = formBody,
                    flowId = flowId,
                    operationTag = "DailySalePurchase",
                    isFinancialMutation = true
                )

                val parsedAfterSave = DailySaleParser.parseUpdatePanelDelta(
                    deltaResponse = postResult.deltaResponse,
                    previousState = state
                )

                val toastType = postResult.deltaResponse.toastType.orEmpty()
                val toastTitle = postResult.deltaResponse.toastTitle.orEmpty()
                val toastMessage = postResult.deltaResponse.toastMessage.orEmpty()
                val alertMessage = parsedAfterSave.state.alertMessage

                val updatedRow = parsedAfterSave.state.rows.firstOrNull { it.meal == targetRow.meal }
                val isSuccess = toastType.equals("success", ignoreCase = true) ||
                    (toastType.isBlank() && updatedRow?.status == DailySaleRowStatus.PURCHASED)

                val displayMessage = when {
                    toastMessage.isNotBlank() -> toastMessage
                    !alertMessage.isNullOrBlank() -> alertMessage
                    isSuccess -> "خرید روزفروش با موفقیت انجام شد"
                    else -> "پاسخ سرور برای ثبت خرید نامشخص بود."
                }

                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = if (isSuccess) LogLevel.INFO else LogLevel.WARN,
                        component = "DailySaleRepository",
                        operation = "DailySalePurchaseCompleted",
                        flowId = flowId,
                        message = "DailySale purchase completed (meal=$mealTag, httpStatus=${postResult.responseCode}, isSuccess=$isSuccess, toastType=${toastType.ifBlank { "none" }}, rowStatus=${updatedRow?.status?.name ?: "UNKNOWN"}, vsLen=${parsedAfterSave.state.webFormsState.viewState.length})"
                    )
                )

                Result.success(
                    DailySalePurchaseOutcome(
                        targetMeal = targetRow.meal,
                        isSuccess = isSuccess,
                        toastType = toastType,
                        toastTitle = toastTitle,
                        toastMessage = displayMessage,
                        updatedState = parsedAfterSave.state,
                        alertMessage = alertMessage
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: DailySaleUncertainTimeoutException) {
                AppLogger.logWarn(
                    component = "DailySaleRepository",
                    operation = "DailySalePurchaseUncertainTimeout",
                    message = "Network interruption during btnSave (meal=$mealTag); recovering state via imgbtnGoToDate",
                    flowId = flowId,
                    errorCategory = "DAILY_SALE_MUTATION_TIMEOUT"
                )
                Result.failure(e)
            } catch (e: Exception) {
                AppLogger.logError(
                    tag = "DailySaleRepository",
                    message = "DailySalePurchase failed: ${e.javaClass.simpleName}",
                    throwable = e,
                    flowId = flowId,
                    operation = "DailySalePurchaseFailure",
                    errorCategory = "DAILY_SALE_SAVE_ERROR"
                )
                Result.failure(e)
            }
        }
    }

    private data class DeltaPostExecution(
        val responseCode: Int,
        val deltaResponse: DeltaResponse
    )

    private fun executeDeltaPost(
        formBody: FormBody,
        flowId: String,
        operationTag: String,
        isFinancialMutation: Boolean
    ): DeltaPostExecution {
        val request = Request.Builder()
            .url(CullinanHttpClient.DAILY_RESERVATION_URL)
            .post(formBody)
            .header("X-MicrosoftAjax", "Delta=true")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Cache-Control", "no-cache")
            .header("Accept", "*/*")
            .header("Origin", CullinanHttpClient.BASE_URL)
            .header("Referer", CullinanHttpClient.DAILY_RESERVATION_URL)
            .tag(LogContext::class.java, LogContext(flowId, operationTag))
            .build()

        var isSuccessful = false
        var responseCode = 0
        var finalUrl = ""
        var rawText = ""

        try {
            val call = if (isFinancialMutation) {
                CullinanHttpClient.executeCallNoRetry(request)
            } else {
                CullinanHttpClient.executeCall(request)
            }
            call.use { response ->
                isSuccessful = response.isSuccessful
                responseCode = response.code
                finalUrl = response.request.url.toString()
                if (isSuccessful) {
                    rawText = response.body?.string() ?: ""
                }
            }
        } catch (ioe: IOException) {
            if (isFinancialMutation) {
                throw DailySaleUncertainTimeoutException(
                    message = "ارتباط شبکه هنگام ثبت خرید روزفروش قطع شد؛ در حال بررسی وضعیت واقعی از سرور...",
                    cause = ioe
                )
            }
            throw ioe
        }

        if (!isSuccessful) {
            throw Exception("خطا در ارتباط با سرویس روزفروش ($responseCode)")
        }

        val isFullHtmlFallback = (rawText.contains("<!DOCTYPE", ignoreCase = true) || rawText.contains("<html", ignoreCase = true)) &&
            !rawText.contains("|updatePanel|") && !rawText.contains("|hiddenField|")
        if (isFullHtmlFallback) {
            val classification = PageClassifier.classify(rawText, responseCode, finalUrl, flowId = flowId)
            throw mapGateOrInvalidPageException(classification)
        }

        val deltaResponse = DeltaParser.parse(rawText, flowId = flowId)
        if (deltaResponse.isSessionExpired) {
            throw DailySaleSessionExpiredException()
        }

        val redirectUrl = deltaResponse.redirectUrl
        if (!redirectUrl.isNullOrBlank()) {
            when {
                redirectUrl.contains("Login.aspx", ignoreCase = true) -> throw DailySaleSessionExpiredException()
                redirectUrl.contains("MyMessage.aspx", ignoreCase = true) -> throw UnreadMessagesException(1)
                redirectUrl.contains("Survey", ignoreCase = true) -> throw MandatorySurveyException(
                    surveyMessage = "شرکت در نظرسنجی سامانه قبل از ادامه الزامی است.",
                    surveyUrl = CullinanHttpClient.SURVEY_URL
                )
            }
        }

        if (!deltaResponse.errorMessage.isNullOrBlank()) {
            throw Exception("خطای سرور روزفروش: ${deltaResponse.errorMessage}")
        }

        return DeltaPostExecution(responseCode = responseCode, deltaResponse = deltaResponse)
    }

    private fun mapGateOrInvalidPageException(classification: PageClassifier.ClassificationResult): Exception {
        return when (classification.pageType) {
            PageClassifier.TYPE_LOGIN -> DailySaleSessionExpiredException()
            PageClassifier.TYPE_MESSAGES -> UnreadMessagesException(classification.unreadMessageCount)
            PageClassifier.TYPE_SURVEY -> MandatorySurveyException(
                surveyMessage = classification.surveyMessage
                    ?: "شرکت در نظرسنجی، برای استفاده از امکانات سامانه ضروری است.",
                surveyUrl = classification.surveyUrl ?: CullinanHttpClient.SURVEY_URL
            )
            PageClassifier.TYPE_NOTICE -> Exception("اطلاعیه سامانه دسترسی به خرید روزفروش را مسدود کرده است.")
            else -> Exception("پاسخ سرور برای صفحه خرید روزفروش معتبر نبود. لطفاً صفحه را تازه‌سازی کنید.")
        }
    }
}
