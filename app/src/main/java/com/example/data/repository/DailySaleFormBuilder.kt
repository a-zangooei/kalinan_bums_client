package com.example.data.repository

import com.example.data.model.DailySaleMeal
import com.example.data.model.DailySaleRow
import com.example.data.model.DailySaleState
import com.example.data.model.FoodBasketDateUtils
import okhttp3.FormBody

object DailySaleFormBuilder {

    private const val SCRIPT_MANAGER = "ctl00\$ScriptManager"
    private const val UPDATE_PANEL = "ctl00\$UpdatePanel1"
    private const val TXT_DATE = "ctl00\$cphMain\$txtDate"
    private const val BTN_GO_TO_DATE = "ctl00\$cphMain\$imgbtnGoToDate"
    private const val BTN_SAVE = "ctl00\$cphMain\$btnSave"

    /**
     * Builds the 19-field Microsoft AJAX Delta POST body for imgbtnGoToDate (date query / refresh).
     * Mirrors browser AJAX serialization: includes ALL 9 row selects even when disabled,
     * omits unchecked checkboxes, and attaches valid image button coordinates (0..32).
     */
    fun buildGoToDateBody(
        dateJalali: String,
        state: DailySaleState,
        clickX: Int = 18,
        clickY: Int = 12
    ): FormBody {
        val normalizedDate = FoodBasketDateUtils.normalizeJalaliDate(dateJalali)
        val builder = FormBody.Builder(Charsets.UTF_8)
            .add(SCRIPT_MANAGER, "$UPDATE_PANEL|$BTN_GO_TO_DATE")
            .add(TXT_DATE, normalizedDate)

        appendAllRowSelects(builder, rows = state.rows, checkedMeal = null)

        appendAspNetStateFields(
            builder = builder,
            state = state,
            eventTarget = ""
        )

        builder.add("$BTN_GO_TO_DATE.x", clickX.coerceIn(0, 32).toString())
        builder.add("$BTN_GO_TO_DATE.y", clickY.coerceIn(0, 32).toString())
        return builder.build()
    }

    /**
     * Builds the 20-field Microsoft AJAX Delta POST body for btnSave (purchase).
     * Sets chkReserve=on strictly on [targetMeal], preserves all 9 row selects with user
     * selections, forwards __LASTFOCUS="" when present in the prior Delta response, and omits .x/.y.
     */
    fun buildSaveBody(
        targetMeal: DailySaleMeal,
        state: DailySaleState
    ): FormBody {
        val normalizedDate = FoodBasketDateUtils.normalizeJalaliDate(state.dateJalali)
        val builder = FormBody.Builder(Charsets.UTF_8)
            .add(SCRIPT_MANAGER, "$UPDATE_PANEL|$BTN_SAVE")
            .add(TXT_DATE, normalizedDate)

        appendAllRowSelects(builder, rows = state.rows, checkedMeal = targetMeal)

        appendAspNetStateFields(
            builder = builder,
            state = state,
            eventTarget = ""
        )

        builder.add(BTN_SAVE, "ذخیره")
        return builder.build()
    }

    /**
     * Builds an autopostback AJAX Delta request when a dropdown (e.g. drpSelf) changes in an OPEN row.
     */
    fun buildDropdownChangeBody(
        controlName: String,
        state: DailySaleState
    ): FormBody {
        val normalizedDate = FoodBasketDateUtils.normalizeJalaliDate(state.dateJalali)
        val builder = FormBody.Builder(Charsets.UTF_8)
            .add(SCRIPT_MANAGER, "$UPDATE_PANEL|$controlName")
            .add(TXT_DATE, normalizedDate)

        appendAllRowSelects(builder, rows = state.rows, checkedMeal = null)

        appendAspNetStateFields(
            builder = builder,
            state = state,
            eventTarget = controlName
        )

        return builder.build()
    }

    fun drpSelfControlName(meal: DailySaleMeal): String {
        return "ctl00\$cphMain\$grdDailyReservation\$${meal.controlPrefix}\$drpSelf"
    }

    private fun appendAllRowSelects(
        builder: FormBody.Builder,
        rows: List<DailySaleRow>,
        checkedMeal: DailySaleMeal?
    ) {
        val rowByMeal = rows.associateBy { it.meal }
        for (meal in DailySaleMeal.entries) {
            val prefix = "ctl00\$cphMain\$grdDailyReservation\$${meal.controlPrefix}"
            val row = rowByMeal[meal]
            if (checkedMeal == meal) {
                builder.add("$prefix\$chkReserve", "on")
            }
            builder.add("$prefix\$drpSelf", row?.selectedSelfId ?: "-1")
            builder.add("$prefix\$drpFood", row?.selectedFoodId ?: "-1")
            builder.add("$prefix\$drpFoodCount", row?.selectedCount ?: "0")
        }
    }

    private fun appendAspNetStateFields(
        builder: FormBody.Builder,
        state: DailySaleState,
        eventTarget: String
    ) {
        builder.add("__EVENTTARGET", eventTarget)
        builder.add("__EVENTARGUMENT", "")
        builder.add("__VIEWSTATE", state.webFormsState.viewState)
        builder.add("__VIEWSTATEGENERATOR", state.webFormsState.viewStateGenerator.ifBlank { "75B13D2C" })
        if (state.lastFocusPresent) {
            builder.add("__LASTFOCUS", "")
        }
        builder.add("__VIEWSTATEENCRYPTED", "")
        val eventValidation = state.webFormsState.eventValidation
        if (!eventValidation.isNullOrEmpty()) {
            builder.add("__EVENTVALIDATION", eventValidation)
        }
        builder.add("__ASYNCPOST", "true")
    }
}
