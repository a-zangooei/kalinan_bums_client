package com.example.data.parser

import com.example.data.model.DailySaleFoodOption
import com.example.data.model.DailySaleMeal
import com.example.data.model.DailySaleReloadResult
import com.example.data.model.DailySaleRow
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.DailySaleSelfOption
import com.example.data.model.DailySaleState
import com.example.data.model.DailySaleWindow
import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.WebFormsState
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

object DailySaleParser {

    private const val DEFAULT_FORM_ACTION = "./DailyReservation.aspx"
    private const val DEFAULT_VIEWSTATE_GENERATOR = "75B13D2C"

    private val WINDOW_REGEX = Regex(
        """(صبحانه|ناهار|شام)\s*[:：]\s*([0-9۰-۹٠-٩]{1,2}:[0-9۰-۹٠-٩]{2}(?::[0-9۰-۹٠-٩]{2})?)\s*(?:الی|تا|-|–)\s*([0-9۰-۹٠-٩]{1,2}:[0-9۰-۹٠-٩]{2}(?::[0-9۰-۹٠-٩]{2})?)"""
    )

    private val PRICE_IN_OPTION_REGEX = Regex("""(\d[\d,]*)\s*ریال""")
    private val TRAILING_PRICE_REGEX = Regex("""\s*\d[\d,]*\s*ریال\s*$""")
    private val JALALI_EXTRACT_REGEX = Regex("""(1\d{3}/\d{1,2}/\d{1,2})""")

    fun parseInitialPage(html: String): DailySaleState {
        val doc = Jsoup.parse(html)
        val formAction = doc.selectFirst("form#MainForm, form#aspnetForm")
            ?.attr("action")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_FORM_ACTION

        val viewState = doc.selectFirst("input[name=__VIEWSTATE]")?.`val`().orEmpty()
        val viewStateGenerator = doc.selectFirst("input[name=__VIEWSTATEGENERATOR]")
            ?.`val`()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_VIEWSTATE_GENERATOR
        val eventValidation = doc.selectFirst("input[name=__EVENTVALIDATION]")?.`val`().orEmpty()
        val lastFocusPresent = doc.selectFirst("input[name=__LASTFOCUS]") != null

        return parsePanelDocument(
            doc = doc,
            formAction = formAction,
            webFormsState = WebFormsState(
                viewState = viewState,
                viewStateGenerator = viewStateGenerator,
                eventValidation = eventValidation
            ),
            lastFocusPresent = lastFocusPresent,
            previousDefaultTodayJalali = ""
        )
    }

    fun parseUpdatePanelDelta(
        deltaResponse: DeltaResponse,
        previousState: DailySaleState
    ): DailySaleReloadResult {
        val mergedWebForms = WebFormsState(
            viewState = deltaResponse.hiddenFields["__VIEWSTATE"]
                ?.takeIf { it.isNotEmpty() }
                ?: previousState.webFormsState.viewState,
            viewStateGenerator = deltaResponse.hiddenFields["__VIEWSTATEGENERATOR"]
                ?.takeIf { it.isNotEmpty() }
                ?: previousState.webFormsState.viewStateGenerator.ifBlank { DEFAULT_VIEWSTATE_GENERATOR },
            eventValidation = deltaResponse.hiddenFields["__EVENTVALIDATION"]
                ?: previousState.webFormsState.eventValidation
        )

        val lastFocusPresent = deltaResponse.hiddenFields.containsKey("__LASTFOCUS")
        val resolvedFormAction = deltaResponse.formAction
            ?.takeIf { it.isNotBlank() }
            ?: previousState.formAction.ifBlank { DEFAULT_FORM_ACTION }

        val panelHtml = deltaResponse.updatePanels["UpdatePanel1"]
            ?: deltaResponse.updatePanels["ctl00\$UpdatePanel1"]
            ?: deltaResponse.updatePanels.values.firstOrNull { it.isNotBlank() }

        if (panelHtml.isNullOrBlank()) {
            return DailySaleReloadResult(
                state = previousState.copy(
                    formAction = resolvedFormAction,
                    webFormsState = mergedWebForms,
                    lastFocusPresent = lastFocusPresent
                ),
                toastType = deltaResponse.toastType,
                toastTitle = deltaResponse.toastTitle,
                toastMessage = deltaResponse.toastMessage
            )
        }

        val doc = Jsoup.parse(panelHtml)
        val updatedState = parsePanelDocument(
            doc = doc,
            formAction = resolvedFormAction,
            webFormsState = mergedWebForms,
            lastFocusPresent = lastFocusPresent,
            previousDefaultTodayJalali = previousState.defaultTodayJalali
        )

        return DailySaleReloadResult(
            state = updatedState,
            toastType = deltaResponse.toastType,
            toastTitle = deltaResponse.toastTitle,
            toastMessage = deltaResponse.toastMessage
        )
    }

    private fun parsePanelDocument(
        doc: Document,
        formAction: String,
        webFormsState: WebFormsState,
        lastFocusPresent: Boolean,
        previousDefaultTodayJalali: String
    ): DailySaleState {
        val rawTxtDate = doc.selectFirst("#cphMain_txtDate, input[name='ctl00\$cphMain\$txtDate']")
            ?.`val`()
            ?.trim()
            .orEmpty()
        val normalizedDate = FoodBasketDateUtils.normalizeJalaliDate(rawTxtDate)
            .ifBlank { FoodBasketDateUtils.currentTehranJalaliDate() }

        val todayLabel = doc.selectFirst("#cphMain_lblTodayDate")?.text()?.trim().orEmpty()
        val extractedTodayFromLabel = JALALI_EXTRACT_REGEX.find(
            FoodBasketDateUtils.toEnglishDigits(todayLabel)
        )?.groupValues?.getOrNull(1)?.let { FoodBasketDateUtils.normalizeJalaliDate(it) }.orEmpty()

        val defaultTodayJalali = when {
            previousDefaultTodayJalali.isNotBlank() -> previousDefaultTodayJalali
            extractedTodayFromLabel.isNotBlank() -> extractedTodayFromLabel
            normalizedDate.isNotBlank() -> normalizedDate
            else -> FoodBasketDateUtils.currentTehranJalaliDate()
        }

        val creditRaw = doc.selectFirst("#cphMain_lblCreditValue")?.text()?.trim().orEmpty()
        val creditSigned = parseSignedCreditRials(creditRaw)

        val messageBoxText = doc.selectFirst("#cphMain_messageBoxValue")?.text()?.trim().orEmpty()
        val windows = parseTimeWindows(messageBoxText)

        val alertBoxEl = doc.selectFirst("#cphMain_alertBox")
        val alertStyle = alertBoxEl?.attr("style")?.replace(" ", "")?.lowercase().orEmpty()
        val isAlertHidden = alertStyle.contains("display:none")
        val alertText = doc.selectFirst("#cphMain_alertBoxValue")?.text()?.trim().orEmpty()
        val visibleAlert = if (!isAlertHidden && alertText.isNotEmpty()) alertText else null

        val rows = DailySaleMeal.entries.map { meal ->
            parseMealRow(doc, meal)
        }

        return DailySaleState(
            formAction = formAction,
            dateJalali = normalizedDate,
            todayLabel = todayLabel,
            defaultTodayJalali = defaultTodayJalali,
            creditRialsSigned = creditSigned,
            rows = rows,
            windows = windows,
            alertMessage = visibleAlert,
            webFormsState = webFormsState,
            lastFocusPresent = lastFocusPresent
        )
    }

    private fun parseMealRow(doc: Document, meal: DailySaleMeal): DailySaleRow {
        val idx = meal.rowIndex
        val chkEl = doc.selectFirst("#cphMain_grdDailyReservation_chkReserve_$idx")
        val trEl = chkEl?.parents()?.firstOrNull { it.tagName().equals("tr", ignoreCase = true) }

        val selfSelect = doc.selectFirst("#cphMain_grdDailyReservation_drpSelf_$idx")
        val foodSelect = doc.selectFirst("#cphMain_grdDailyReservation_drpFood_$idx")
        val countSelect = doc.selectFirst("#cphMain_grdDailyReservation_drpFoodCount_$idx")

        val calorieText = doc.selectFirst("#cphMain_grdDailyReservation_lblCalorie_$idx")?.text()?.trim().orEmpty()
        val buyAmountText = doc.selectFirst("#cphMain_grdDailyReservation_lblBuyAmount_$idx")?.text()?.trim().orEmpty()
        val statusImgEl = doc.selectFirst("#cphMain_grdDailyReservation_imgStaus_$idx")
            ?: doc.selectFirst("#cphMain_grdDailyReservation_imgStatus_$idx")

        val isCheckboxDisabled = chkEl == null ||
            chkEl.hasAttr("disabled") ||
            trEl?.hasClass("aspNetDisabled") == true
        val isCheckboxChecked = chkEl?.hasAttr("checked") == true

        val imgSrc = statusImgEl?.attr("src").orEmpty()
        val statusTitle = statusImgEl?.attr("title")?.trim()?.takeIf { it.isNotBlank() }

        val status = when {
            (isCheckboxChecked && isCheckboxDisabled) ||
                imgSrc.contains("lockAcceptGreen", ignoreCase = true) -> DailySaleRowStatus.PURCHASED
            !isCheckboxDisabled -> DailySaleRowStatus.OPEN
            else -> DailySaleRowStatus.LOCKED
        }

        val (selfOptions, selectedSelfId) = parseSelfOptions(selfSelect)
        val (foodOptions, selectedFoodId) = parseFoodOptions(foodSelect)
        val (countOptions, selectedCount) = parseCountOptions(countSelect)

        val calorie = FoodBasketDateUtils.toEnglishDigits(calorieText)
            .filter { it.isDigit() }
            .toIntOrNull()
            ?: 0
        val buyAmountRials = FoodBasketDateUtils.toEnglishDigits(buyAmountText)
            .filter { it.isDigit() }
            .toLongOrNull()
            ?: 0L

        return DailySaleRow(
            meal = meal,
            status = status,
            selfOptions = selfOptions,
            foodOptions = foodOptions,
            countOptions = countOptions,
            selectedSelfId = selectedSelfId,
            selectedFoodId = selectedFoodId,
            selectedCount = selectedCount,
            calorie = calorie,
            buyAmountRials = buyAmountRials,
            statusTitle = statusTitle,
            isCheckboxDisabled = isCheckboxDisabled,
            isCheckboxChecked = isCheckboxChecked
        )
    }

    private fun parseSelfOptions(selectEl: Element?): Pair<List<DailySaleSelfOption>, String> {
        if (selectEl == null) {
            return listOf(DailySaleSelfOption("-1", "-")) to "-1"
        }
        val optionEls = selectEl.select("option")
        if (optionEls.isEmpty()) {
            return listOf(DailySaleSelfOption("-1", "-")) to "-1"
        }
        val options = optionEls.map { opt ->
            DailySaleSelfOption(
                id = opt.attr("value").trim(),
                name = opt.text().trim().ifEmpty { "-" }
            )
        }
        val selected = optionEls.firstOrNull { it.hasAttr("selected") }
            ?.attr("value")?.trim()
            ?: options.first().id
        return options to selected
    }

    private fun parseFoodOptions(selectEl: Element?): Pair<List<DailySaleFoodOption>, String> {
        if (selectEl == null) {
            return listOf(DailySaleFoodOption("-1", "-", 0L, false, "-")) to "-1"
        }
        val optionEls = selectEl.select("option")
        if (optionEls.isEmpty()) {
            return listOf(DailySaleFoodOption("-1", "-", 0L, false, "-")) to "-1"
        }
        val options = optionEls.map { opt ->
            val id = opt.attr("value").trim()
            val rawText = opt.text().trim()
            val englishText = FoodBasketDateUtils.toEnglishDigits(rawText)
            val styleAttr = opt.attr("style").replace(" ", "").lowercase()
            val isHalfPortion = styleAttr.contains("color:#ff0000") ||
                styleAttr.contains("color:red") ||
                rawText.contains("نیم پرس") ||
                rawText.contains("نیم‌پرس")
            val priceRials = if (id == "-1") {
                0L
            } else {
                PRICE_IN_OPTION_REGEX.find(englishText)
                    ?.groupValues?.getOrNull(1)
                    ?.replace(",", "")
                    ?.toLongOrNull()
                    ?: 0L
            }
            val cleanName = if (id == "-1") {
                "-"
            } else {
                rawText.replace(TRAILING_PRICE_REGEX, "").trim().ifEmpty { rawText }
            }
            DailySaleFoodOption(
                id = id,
                name = cleanName,
                priceRials = priceRials,
                isHalfPortion = isHalfPortion,
                rawLabel = rawText
            )
        }
        val selected = optionEls.firstOrNull { it.hasAttr("selected") }
            ?.attr("value")?.trim()
            ?: options.first().id
        return options to selected
    }

    private fun parseCountOptions(selectEl: Element?): Pair<List<String>, String> {
        if (selectEl == null) {
            return listOf("0") to "0"
        }
        val optionEls = selectEl.select("option")
        if (optionEls.isEmpty()) {
            return listOf("0") to "0"
        }
        val options = optionEls.map { opt ->
            FoodBasketDateUtils.toEnglishDigits(opt.attr("value").trim()).ifEmpty {
                FoodBasketDateUtils.toEnglishDigits(opt.text().trim())
            }
        }
        val selected = optionEls.firstOrNull { it.hasAttr("selected") }
            ?.attr("value")?.trim()?.let { FoodBasketDateUtils.toEnglishDigits(it) }
            ?: options.first()
        return options to selected
    }

    fun parseSignedCreditRials(rawText: String): Long {
        if (rawText.isBlank()) return 0L
        val english = FoodBasketDateUtils.toEnglishDigits(rawText)
        val digits = english.filter { it.isDigit() }
        val absValue = digits.toLongOrNull() ?: 0L
        val isNegative = english.contains('-') || english.contains('−')
        return if (isNegative && absValue > 0L) -absValue else absValue
    }

    fun parseTimeWindows(rawText: String): List<DailySaleWindow> {
        if (rawText.isBlank()) return emptyList()
        return WINDOW_REGEX.findAll(rawText).mapNotNull { match ->
            val mealName = match.groupValues[1].trim()
            val start = FoodBasketDateUtils.toEnglishDigits(match.groupValues[2].trim())
            val end = FoodBasketDateUtils.toEnglishDigits(match.groupValues[3].trim())
            val meal = when (mealName) {
                "صبحانه" -> DailySaleMeal.BREAKFAST
                "ناهار" -> DailySaleMeal.LUNCH
                "شام" -> DailySaleMeal.DINNER
                else -> return@mapNotNull null
            }
            DailySaleWindow(meal = meal, startTime = start, endTime = end)
        }.toList()
    }
}
