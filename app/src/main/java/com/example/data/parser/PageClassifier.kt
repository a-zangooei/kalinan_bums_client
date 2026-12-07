package com.example.data.parser

import com.example.data.logger.AppLogger
import com.example.data.logger.LogEntry
import com.example.data.logger.LogLevel
import com.example.data.logger.NoticeDiagnostics
import com.example.data.logger.ParserDiagnostics
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

object PageClassifier {

    const val TYPE_RESERVATION = "RESERVATION"
    const val TYPE_LOGIN = "LOGIN"
    const val TYPE_NOTICE = "NOTICE"
    const val TYPE_MESSAGES = "MESSAGES"
    const val TYPE_SURVEY = "SURVEY"
    const val TYPE_PROFILE = "PROFILE"
    const val TYPE_FOOD_BASKET_SALE = "FOOD_BASKET_SALE"
    const val TYPE_DAILY_RESERVATION = "DAILY_RESERVATION"
    const val TYPE_ERROR = "ERROR"
    const val TYPE_UNKNOWN = "UNKNOWN"

    private val TOASTIFY_WARNING_REGEX = Regex(
        """toastify\s*\(\s*['"][^'"]*['"]\s*,\s*['"]([^'"]+)['"]"""
    )

    data class ClassificationResult(
        val pageType: String,
        val evidence: List<String>,
        val noticeActionUrl: String? = null,
        val noticeType: String? = null,
        val hasReservationGrid: Boolean = false,
        val isSessionExpired: Boolean = false,
        val hasUnreadMessages: Boolean = false,
        val unreadMessageCount: Int = 0,
        val hasPaginationControls: Boolean = false,
        val surveyMessage: String? = null,
        val surveyUrl: String? = null
    )

    /**
     * Pure, side-effect-free response classifier executed BEFORE menu parsing.
     * Guarantees a Notice, Survey, or Login page is never falsely identified as an empty reservation menu.
     */
    fun classify(
        html: String,
        httpStatusCode: Int = 200,
        finalUrl: String? = null,
        flowId: String? = null
    ): ClassificationResult {
        val result = classifyInternal(html, httpStatusCode, finalUrl)
        logClassification(result, html.length, httpStatusCode, finalUrl, flowId)
        return result
    }

    private fun classifyInternal(
        html: String,
        httpStatusCode: Int,
        finalUrl: String?
    ): ClassificationResult {
        if (httpStatusCode >= 500) {
            return ClassificationResult(
                pageType = TYPE_ERROR,
                evidence = listOf("HTTP_STATUS_$httpStatusCode", "SERVER_ERROR")
            )
        }

        if (finalUrl?.contains("Login.aspx", ignoreCase = true) == true) {
            return ClassificationResult(
                pageType = TYPE_LOGIN,
                evidence = listOf("URL_CONTAINS_LOGIN"),
                isSessionExpired = true
            )
        }

        if (html.isBlank()) {
            return ClassificationResult(pageType = TYPE_UNKNOWN, evidence = listOf("EMPTY_HTML"))
        }

        val doc: Document = Jsoup.parse(html)
        val evidence = mutableListOf<String>()

        // 1. Check for Login page
        val hasLoginInput = doc.select("input[name=txtUsernamePlain], input[name=btnLogin], #btnLogin").isNotEmpty()
        if (hasLoginInput) {
            evidence.add("HAS_LOGIN_INPUTS")
            return ClassificationResult(
                pageType = TYPE_LOGIN,
                evidence = evidence,
                isSessionExpired = true
            )
        }

        // 2. Check for Mandatory Notice (Multiple multi-selector criteria)
        val noticeBox = doc.select(".noticeBox, #cphMain_lblNotice, #btnAcceptNotice, #cphMain_pnlNotice, input[name*='btnAcceptNotice']")
        val noticeText = doc.select("#cphMain_lblNotice, .noticeContent, #lblNotice").text().trim()
        if (noticeBox.isNotEmpty() || (noticeText.isNotBlank() && doc.select("#cphMain_grdReservationLunch").isEmpty())) {
            evidence.add("NOTICE_SELECTORS_FOUND")
            val actionUrl = doc.select("form#aspnetForm, form#MainForm").attr("action")
            return ClassificationResult(
                pageType = TYPE_NOTICE,
                evidence = evidence,
                noticeActionUrl = actionUrl.ifBlank { null },
                noticeType = if (noticeText.contains("بدهی") || noticeText.contains("کسر")) "FINANCIAL" else "ANNOUNCEMENT"
            )
        }

        // 3. Check for Server Error / ASP.NET Yellow Screen / MAC failure
        val isYellowScreen = doc.select("h1, h2").text().contains("Server Error in '/' Application") ||
                html.contains("Validation of viewstate MAC failed", ignoreCase = true) ||
                html.contains("HttpException", ignoreCase = true)
        if (isYellowScreen) {
            evidence.add("ASPNET_SERVER_EXCEPTION")
            return ClassificationResult(pageType = TYPE_ERROR, evidence = evidence)
        }

        // 4. Check for Reservation Grid
        val hasLunchGrid = doc.select("#cphMain_grdReservationLunch").isNotEmpty()
        val hasWeekDate = doc.select("#cphMain_lblWeekDate").isNotEmpty()
        if (hasLunchGrid || hasWeekDate) {
            if (hasLunchGrid) evidence.add("HAS_LUNCH_GRID")
            if (hasWeekDate) evidence.add("HAS_WEEK_DATE")
            return ClassificationResult(
                pageType = TYPE_RESERVATION,
                evidence = evidence,
                hasReservationGrid = hasLunchGrid
            )
        }

        // 5. UpdatePanel fragment check
        if (html.startsWith("1|#||4|") || html.contains("|updatePanel|")) {
            evidence.add("DELTA_FRAGMENT")
            return ClassificationResult(pageType = TYPE_RESERVATION, evidence = evidence, hasReservationGrid = true)
        }

        // 6. Check for Mandatory Survey Page (Survey_Answer.aspx) BEFORE Messages Grid
        // Note: Survey_Answer.aspx also uses #cphMain_grdContent and shares the master sidebar links.
        val isSurveyUrl = finalUrl?.contains("Survey_Answer.aspx", ignoreCase = true) == true ||
                finalUrl?.contains("/Survey/", ignoreCase = true) == true
        val hasSurveyFormAction = doc.select("form#MainForm[action*='Survey'], form[action*='Survey_Answer']").isNotEmpty()
        val hasSurveyAccordion = doc.select("#cphMain_hdnSelectedAccordion").isNotEmpty() &&
                doc.select("#accordion1 h3").any { it.text().contains("نظرسنجی") }
        val hasSurveyViewButtons = doc.select("#cphMain_grdContent input[name*='imgbtnView']").isNotEmpty()
        if (isSurveyUrl || hasSurveyFormAction || hasSurveyAccordion || hasSurveyViewButtons) {
            evidence.add("SURVEY_PAGE")
            if (isSurveyUrl) evidence.add("URL_CONTAINS_SURVEY")
            if (hasSurveyFormAction) evidence.add("FORM_ACTION_SURVEY")
            if (hasSurveyAccordion) evidence.add("HAS_SURVEY_ACCORDION")
            if (hasSurveyViewButtons) evidence.add("HAS_SURVEY_VIEW_BUTTONS")

            val toastMsg = TOASTIFY_WARNING_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: "شرکت در نظرسنجی، برای استفاده از امکان رزرو در سامانه ضروری است."

            return ClassificationResult(
                pageType = TYPE_SURVEY,
                evidence = evidence,
                surveyMessage = toastMsg,
                surveyUrl = finalUrl?.takeIf { it.contains("Survey", ignoreCase = true) }
            )
        }

        // 7. Check for Messages Page (MyMessage.aspx or message-specific controls)
        val hasMessagesTable = doc.select("#cphMain_grdContent").isNotEmpty()
        val isMessagesUrl = finalUrl?.contains("MyMessage.aspx", ignoreCase = true) == true
        val hasMessagesFormAction = doc.select("form#MainForm[action*='MyMessage'], form[action*='MyMessage.aspx']").isNotEmpty()
        val hasMessageRows = doc.select("#cphMain_grdContent input[name*='imgbtnMessageText'], #cphMain_pMessage").isNotEmpty()
        val hasUnreadCountLabel = doc.select("#cphMain_lblUnreadCount").isNotEmpty()
        if (isMessagesUrl || hasMessagesFormAction || hasMessageRows || (hasMessagesTable && hasUnreadCountLabel)) {
            evidence.add("MESSAGES_PAGE")
            if (hasMessagesTable) evidence.add("HAS_MESSAGES_GRID")
            if (isMessagesUrl) evidence.add("URL_CONTAINS_MYMESSAGE")

            val rows = doc.select("#cphMain_grdContent tr").filter {
                it.select("input[name*='imgbtnMessageText']").isNotEmpty()
            }
            var unreadCount = 0
            for (row in rows) {
                val hasCloseIcon = row.select("img[src*='MsgClose']").isNotEmpty()
                val hasOpenIcon = row.select("img[src*='MsgOpen']").isNotEmpty()
                val cells = row.select("td")
                val readDate = if (cells.size > 6) cells[6].text().trim() else ""
                val isUnread = hasCloseIcon || (!hasOpenIcon && (readDate == "-" || readDate.isBlank()))
                if (isUnread) {
                    unreadCount++
                }
            }

            val hasPager = doc.select("#cphMain_grdContent tr.PagerStyle, .PagerStyle, tr[class*='Pager']").isNotEmpty()
            if (hasPager) evidence.add("HAS_PAGINATION_CONTROLS")

            return ClassificationResult(
                pageType = TYPE_MESSAGES,
                evidence = evidence,
                hasUnreadMessages = unreadCount > 0,
                unreadMessageCount = unreadCount,
                hasPaginationControls = hasPager
            )
        }

        // 7. Check for Profile Page (MyCullinan/MyProfile.aspx)
        val hasProfileForm = doc.select("form#MainForm[action*='MyProfile.aspx']").isNotEmpty()
        val hasProfileContents = doc.select("#cphMain_pnlContents").isNotEmpty()
        val hasNationalCodeLabel = doc.select("#cphMain_lblNationalCode").isNotEmpty()
        val hasProfileNameLabel = doc.select("#cphMain_lblName").isNotEmpty()
        val isProfileUrl = finalUrl?.contains("MyProfile.aspx", ignoreCase = true) == true
        if ((hasProfileContents && (hasNationalCodeLabel || hasProfileNameLabel)) ||
            (hasProfileForm && hasProfileContents) ||
            (isProfileUrl && hasProfileContents)
        ) {
            if (hasProfileForm) evidence.add("FORM_ACTION_MYPROFILE")
            if (hasNationalCodeLabel) evidence.add("HAS_NATIONAL_CODE_LABEL")
            if (hasProfileNameLabel) evidence.add("HAS_PROFILE_NAME_LABEL")
            if (isProfileUrl) evidence.add("URL_CONTAINS_MYPROFILE")
            return ClassificationResult(
                pageType = TYPE_PROFILE,
                evidence = evidence
            )
        }

        // 8. Check for Food Basket Sale Page (FoodBasket/FoodBasketSale.aspx)
        val hasFoodBasketForm = doc.select("form#MainForm[action*='FoodBasketSale']").isNotEmpty()
        val hasFoodBasketControls = doc.select("#cphMain_txtDate, #cphMain_btnFoodReload").size >= 2 ||
            doc.select("input[name='ctl00\$cphMain\$btnFoodReload']").isNotEmpty()
        val isFoodBasketUrl = finalUrl?.contains("FoodBasketSale.aspx", ignoreCase = true) == true
        if (hasFoodBasketControls || (isFoodBasketUrl && hasFoodBasketForm)) {
            if (hasFoodBasketForm) evidence.add("FORM_ACTION_FOOD_BASKET_SALE")
            if (hasFoodBasketControls) evidence.add("HAS_FOOD_BASKET_CONTROLS")
            if (isFoodBasketUrl) evidence.add("URL_CONTAINS_FOOD_BASKET_SALE")
            return ClassificationResult(
                pageType = TYPE_FOOD_BASKET_SALE,
                evidence = evidence
            )
        }

        // 9. Check for Daily Sale Reservation Page (Reservation/DailyReservation.aspx)
        val hasDailySaleForm = doc.select("form#MainForm[action*='DailyReservation']").isNotEmpty()
        val hasDailySaleGrid = doc.select("#cphMain_grdDailyReservation").isNotEmpty()
        val hasDailySaleGoToDate = doc.select("#cphMain_imgbtnGoToDate, input[name='ctl00\$cphMain\$imgbtnGoToDate']").isNotEmpty()
        val isDailySaleUrl = finalUrl?.contains("DailyReservation.aspx", ignoreCase = true) == true
        if (hasDailySaleGrid || (hasDailySaleGoToDate && (hasDailySaleForm || isDailySaleUrl))) {
            if (hasDailySaleForm) evidence.add("FORM_ACTION_DAILY_RESERVATION")
            if (hasDailySaleGrid) evidence.add("HAS_DAILY_RESERVATION_GRID")
            if (hasDailySaleGoToDate) evidence.add("HAS_DAILY_GO_TO_DATE")
            if (isDailySaleUrl) evidence.add("URL_CONTAINS_DAILY_RESERVATION")
            return ClassificationResult(
                pageType = TYPE_DAILY_RESERVATION,
                evidence = evidence
            )
        }

        evidence.add("NO_MATCHING_SIGNATURE")
        return ClassificationResult(pageType = TYPE_UNKNOWN, evidence = evidence)
    }

    private fun logClassification(
        result: ClassificationResult,
        htmlLength: Int,
        httpStatusCode: Int,
        finalUrl: String?,
        flowId: String?
    ) {
        try {
            val level = when (result.pageType) {
                TYPE_ERROR, TYPE_UNKNOWN, TYPE_NOTICE -> LogLevel.WARN
                else -> LogLevel.DEBUG
            }
            AppLogger.log(
                LogEntry(
                    timestamp = "",
                    level = level,
                    component = "PageClassifier",
                    operation = "ClassifyResponse",
                    flowId = flowId,
                    errorCategory = if (result.pageType == TYPE_ERROR || result.pageType == TYPE_UNKNOWN) {
                        "CLASSIFY_${result.pageType}"
                    } else null,
                    parser = ParserDiagnostics(
                        pageType = result.pageType,
                        htmlLength = htmlLength
                    ),
                    notice = if (result.pageType == TYPE_NOTICE) {
                        NoticeDiagnostics(
                            isNoticeDetected = true,
                            noticeType = result.noticeType,
                            actionUrl = result.noticeActionUrl
                        )
                    } else null,
                    message = "Classified as ${result.pageType} (status=$httpStatusCode, len=$htmlLength, evidence=[${result.evidence.joinToString()}], unread=${result.unreadMessageCount}, url=${finalUrl ?: "N/A"})"
                )
            )
        } catch (_: Exception) {}
    }
}

