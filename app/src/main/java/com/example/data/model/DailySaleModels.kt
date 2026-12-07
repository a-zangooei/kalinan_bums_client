package com.example.data.model

import androidx.compose.runtime.Immutable

enum class DailySaleMeal(
    val rowIndex: Int,
    val controlPrefix: String,
    val titlePersian: String
) {
    BREAKFAST(rowIndex = 0, controlPrefix = "ctl02", titlePersian = "صبحانه"),
    LUNCH(rowIndex = 1, controlPrefix = "ctl03", titlePersian = "ناهار"),
    DINNER(rowIndex = 2, controlPrefix = "ctl04", titlePersian = "شام");

    companion object {
        fun fromRowIndex(index: Int): DailySaleMeal {
            return entries.firstOrNull { it.rowIndex == index } ?: BREAKFAST
        }

        fun fromPrefix(prefix: String): DailySaleMeal? {
            return entries.firstOrNull { it.controlPrefix.equals(prefix, ignoreCase = true) }
        }
    }
}

enum class DailySaleRowStatus {
    LOCKED,
    OPEN,
    PURCHASED
}

@Immutable
data class DailySaleSelfOption(
    val id: String,
    val name: String
) {
    val isValidSelf: Boolean
        get() = id.isNotBlank() && id != "-1" && name.isNotBlank() && name != "-"
}

@Immutable
data class DailySaleFoodOption(
    val id: String,
    val name: String,
    val priceRials: Long,
    val isHalfPortion: Boolean,
    val rawLabel: String = name
) {
    val isValidFood: Boolean
        get() = id.isNotBlank() && id != "-1" && name.isNotBlank() && name != "-"
}

@Immutable
data class DailySaleRow(
    val meal: DailySaleMeal,
    val status: DailySaleRowStatus,
    val selfOptions: List<DailySaleSelfOption>,
    val foodOptions: List<DailySaleFoodOption>,
    val countOptions: List<String>,
    val selectedSelfId: String,
    val selectedFoodId: String,
    val selectedCount: String,
    val calorie: Int = 0,
    val buyAmountRials: Long = 0L,
    val statusTitle: String? = null,
    val isCheckboxDisabled: Boolean = true,
    val isCheckboxChecked: Boolean = false
) {
    val selectedFoodOption: DailySaleFoodOption?
        get() = foodOptions.firstOrNull { it.id == selectedFoodId && it.isValidFood }
            ?: foodOptions.firstOrNull { it.isValidFood }

    val selectedSelfName: String
        get() = selfOptions.firstOrNull { it.id == selectedSelfId && it.isValidSelf }?.name
            ?: selfOptions.firstOrNull { it.isValidSelf }?.name
            ?: "-"

    val selectedQuantityInt: Int
        get() = selectedCount.toIntOrNull()?.takeIf { it > 0 } ?: 1

    val estimatedTotalRials: Long
        get() = (selectedFoodOption?.priceRials ?: 0L) * selectedQuantityInt.toLong()

    val hasOfferedFood: Boolean
        get() = foodOptions.any { it.isValidFood }
}

@Immutable
data class DailySaleWindow(
    val meal: DailySaleMeal,
    val startTime: String,
    val endTime: String
)

@Immutable
data class DailySaleState(
    val formAction: String = "./DailyReservation.aspx",
    val dateJalali: String = "",
    val todayLabel: String = "",
    val defaultTodayJalali: String = "",
    val creditRialsSigned: Long = 0L,
    val rows: List<DailySaleRow> = emptyList(),
    val windows: List<DailySaleWindow> = emptyList(),
    val alertMessage: String? = null,
    val webFormsState: WebFormsState = WebFormsState(
        viewState = "",
        viewStateGenerator = "75B13D2C",
        eventValidation = ""
    ),
    val lastFocusPresent: Boolean = false
)

@Immutable
data class DailySaleReloadResult(
    val state: DailySaleState,
    val toastType: String? = null,
    val toastTitle: String? = null,
    val toastMessage: String? = null
)

@Immutable
data class DailySalePurchaseOutcome(
    val targetMeal: DailySaleMeal,
    val isSuccess: Boolean,
    val toastType: String,
    val toastTitle: String,
    val toastMessage: String,
    val updatedState: DailySaleState,
    val alertMessage: String? = null
)

class DailySaleSessionExpiredException(
    message: String = "نشست کاری شما در سامانه منقضی شده است. لطفاً مجدداً وارد شوید."
) : Exception(message)

class DailySaleUncertainTimeoutException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)
