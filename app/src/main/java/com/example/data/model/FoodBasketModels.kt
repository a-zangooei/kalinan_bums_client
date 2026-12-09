package com.example.data.model

import androidx.compose.runtime.Immutable
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Modular sub-mode inside the Food Basket tab.
 * Currently only SALE is active; BUY can plug into the same screen/ViewModel in the future.
 */
enum class BasketSubMode(val titlePersian: String) {
    SALE("فروش به سبد غذایی")
}

enum class BasketReserveType(
    val formValue: String,
    val titlePersian: String
) {
    WEEKLY("0", "رزرو هفتگی"),
    DAILY_SALE("1", "روزفروش");

    companion object {
        fun fromFormValue(value: String?): BasketReserveType {
            return entries.firstOrNull { it.formValue == value?.trim() } ?: WEEKLY
        }
    }
}

enum class BasketMealType(
    val formValue: String,
    val titlePersian: String,
    val mealType: MealType
) {
    BREAKFAST("1", "صبحانه", MealType.BREAKFAST),
    LUNCH("2", "ناهار", MealType.LUNCH),
    DINNER("3", "شام", MealType.DINNER);

    companion object {
        fun fromFormValue(value: String?): BasketMealType {
            return entries.firstOrNull { it.formValue == value?.trim() } ?: BREAKFAST
        }

        fun fromMealType(mealType: MealType): BasketMealType {
            return entries.first { it.mealType == mealType }
        }
    }
}

enum class BasketActionButton(
    val controlId: String,
    val controlName: String,
    val defaultButtonValue: String
) {
    ACCEPT(
        controlId = "cphMain_btnAccept",
        controlName = "ctl00\$cphMain\$btnAccept",
        defaultButtonValue = "فروش به سبد غذا"
    ),
    CANCEL(
        controlId = "cphMain_btnCancel",
        controlName = "ctl00\$cphMain\$btnCancel",
        defaultButtonValue = "حذف از سبد غذا"
    )
}

enum class BasketStatus(val titlePersian: String) {
    RESERVED("این غذا رزرو شده است"),
    IN_BASKET("این غذا در سبد غذایی برای فروش قرار دارد"),
    NO_RESERVATION("برای این تاریخ و وعده رزروی یافت نشد"),
    UNKNOWN("وضعیت نامشخص")
}

@Immutable
data class BasketSlot(
    val jalaliDate: String,
    val mealType: BasketMealType,
    val reserveType: BasketReserveType = BasketReserveType.WEEKLY
)

@Immutable
data class QuickReservedSlot(
    val dayName: String,
    val jalaliDate: String,
    val mealType: BasketMealType,
    val foodName: String,
    val diningHall: String,
    val priceFormatted: String,
    val count: Int,
    val isLockedInWeeklyMenu: Boolean
)

@Immutable
data class BasketItemState(
    val slot: BasketSlot,
    val reservationId: String,
    val status: BasketStatus,
    val actionButton: BasketActionButton,
    val buttonLabel: String,
    val serverStatusLabel: String,
    val foodName: String,
    val selfName: String,
    val count: Int,
    val reservePrice: String,
    val salePrice: String
)

@Immutable
data class BasketPageSession(
    val formAction: String = "./FoodBasketSale.aspx",
    val defaultDateJalali: String = "",
    val selectedReserveType: BasketReserveType = BasketReserveType.WEEKLY,
    val selectedMealType: BasketMealType = BasketMealType.BREAKFAST,
    val webFormsState: WebFormsState = WebFormsState(
        viewState = "",
        viewStateGenerator = "92079A9C",
        eventValidation = ""
    ),
    val hasResultPanel: Boolean = false,
    val currentReservationId: String? = null,
    val alertMessage: String? = null
)

@Immutable
data class BasketReloadResult(
    val slot: BasketSlot,
    val item: BasketItemState?,
    val updatedSession: BasketPageSession,
    val alertMessage: String? = null,
    val toastType: String? = null,
    val toastMessage: String? = null
)

@Immutable
data class BasketActionOutcome(
    val action: BasketActionButton,
    val isSuccess: Boolean,
    val toastType: String,
    val toastTitle: String,
    val toastMessage: String,
    val updatedItem: BasketItemState?,
    val updatedSession: BasketPageSession,
    val alertMessage: String? = null
)

class BasketUncertainTimeoutException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

object FoodBasketDateUtils {

    private val JALALI_SERVER_PATTERN = Regex(
        """^((0[1-9]|[12][0-9]|3[01])[- /.](0[1-9]|1[012])[- /.](1)\d\d\d|(1)\d\d\d[- /.](0[1-9]|1[012])[- /.](0[1-9]|[12][0-9]|3[01]))$"""
    )

    private val TEHRAN_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Tehran")
    private val LEAP_MOD_33 = intArrayOf(1, 5, 9, 13, 17, 22, 26, 30)

    // Exact anchor: Jalali 1405/01/01 == Gregorian 2026-03-21 == Saturday (dayIndex = 0)
    private const val ANCHOR_JALALI_YEAR = 1405
    private const val ANCHOR_GREGORIAN_JDN = 2461121L // gregorianToJdn(2026, 3, 21)

    fun toEnglishDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '۰'..'۹' -> sb.append(('0'.code + (ch.code - '۰'.code)).toChar())
                in '٠'..'٩' -> sb.append(('0'.code + (ch.code - '٠'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun normalizeJalaliDate(input: String): String {
        val ascii = toEnglishDigits(input).trim()
        val matchYmd = Regex("""^(1\d{3})[-/.](\d{1,2})[-/.](\d{1,2})$""").matchEntire(ascii)
        if (matchYmd != null) {
            val y = matchYmd.groupValues[1]
            val m = matchYmd.groupValues[2].padStart(2, '0')
            val d = matchYmd.groupValues[3].padStart(2, '0')
            return "$y/$m/$d"
        }
        return ascii
    }

    fun isValidJalaliDate(input: String): Boolean {
        val normalized = normalizeJalaliDate(input)
        return JALALI_SERVER_PATTERN.matches(normalized)
    }

    fun parseJalaliParts(input: String): Triple<Int, Int, Int>? {
        val normalized = normalizeJalaliDate(input)
        val match = Regex("""^(1\d{3})/(\d{2})/(\d{2})$""").matchEntire(normalized) ?: return null
        val y = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        val d = match.groupValues[3].toIntOrNull() ?: return null
        if (m !in 1..12) return null
        val maxDay = jalaliMonthLength(y, m)
        if (d !in 1..maxDay) return null
        return Triple(y, m, d)
    }

    fun compareJalaliDates(first: String, second: String): Int? {
        val a = parseJalaliParts(first) ?: return null
        val b = parseJalaliParts(second) ?: return null
        return when {
            a.first != b.first -> a.first.compareTo(b.first)
            a.second != b.second -> a.second.compareTo(b.second)
            else -> a.third.compareTo(b.third)
        }
    }

    fun isJalaliLeapYear(year: Int): Boolean {
        val mod = ((year % 33) + 33) % 33
        return mod in LEAP_MOD_33
    }

    fun jalaliMonthLength(year: Int, month: Int): Int = when (month) {
        in 1..6 -> 31
        in 7..11 -> 30
        12 -> if (isJalaliLeapYear(year)) 30 else 29
        else -> 0
    }

    /**
     * Returns Persian week index: 0 = شنبه, 1 = یکشنبه, ..., 5 = پنجشنبه, 6 = جمعه.
     */
    fun jalaliToDayOfWeekIndex(jalaliDate: String): Int? {
        val (y, m, d) = parseJalaliParts(jalaliDate) ?: return null
        val epochDays = jalaliToEpochDays(y, m, d)
        return ((epochDays % 7L + 7L) % 7L).toInt()
    }

    fun isThursdayOrFriday(jalaliDate: String): Boolean {
        val dayIdx = jalaliToDayOfWeekIndex(jalaliDate) ?: return false
        return dayIdx == 5 || dayIdx == 6
    }

    fun addDaysJalali(jalaliDate: String, daysToAdd: Int): String? {
        val (y, m, d) = parseJalaliParts(jalaliDate) ?: return null
        val targetEpochDays = jalaliToEpochDays(y, m, d) + daysToAdd.toLong()
        return epochDaysToJalali(targetEpochDays)
    }

    /**
     * Computes the inclusive end date for Food Basket quick sale suggestions:
     * - Saturday..Wednesday (0..4): Friday of the current week.
     * - Thursday..Friday (5..6): Friday of the next week.
     */
    fun computeSuggestionWindowEndDate(todayJalali: String): String? {
        val dayIndex = jalaliToDayOfWeekIndex(todayJalali) ?: return null
        val daysUntilWindowEnd = if (dayIndex >= 5) {
            (6 - dayIndex) + 7
        } else {
            6 - dayIndex
        }
        return addDaysJalali(todayJalali, daysUntilWindowEnd)
    }

    fun isDateInSuggestionWindow(
        candidateDate: String,
        todayJalali: String,
        windowEndJalali: String
    ): Boolean {
        val cmpStart = compareJalaliDates(candidateDate, todayJalali) ?: return false
        val cmpEnd = compareJalaliDates(candidateDate, windowEndJalali) ?: return false
        return cmpStart >= 0 && cmpEnd <= 0
    }

    fun daysBetweenJalali(olderJalali: String, newerJalali: String): Int? {
        val (y1, m1, d1) = parseJalaliParts(olderJalali) ?: return null
        val (y2, m2, d2) = parseJalaliParts(newerJalali) ?: return null
        return (jalaliToEpochDays(y2, m2, d2) - jalaliToEpochDays(y1, m1, d1)).toInt()
    }

    fun persianDayName(jalaliDate: String): String {
        return when (jalaliToDayOfWeekIndex(jalaliDate)) {
            0 -> "شنبه"
            1 -> "یکشنبه"
            2 -> "دوشنبه"
            3 -> "سه‌شنبه"
            4 -> "چهارشنبه"
            5 -> "پنجشنبه"
            6 -> "جمعه"
            else -> ""
        }
    }

    fun currentTehranJalaliDate(nowMillis: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance(TEHRAN_TIME_ZONE, Locale.US).apply {
            timeInMillis = nowMillis
        }
        val gYear = cal.get(Calendar.YEAR)
        val gMonth = cal.get(Calendar.MONTH) + 1
        val gDay = cal.get(Calendar.DAY_OF_MONTH)
        val epochDays = gregorianToJdn(gYear, gMonth, gDay) - ANCHOR_GREGORIAN_JDN
        return epochDaysToJalali(epochDays)
    }

    private fun jalaliYearLength(year: Int): Long = if (isJalaliLeapYear(year)) 366L else 365L

    private fun jalaliToEpochDays(year: Int, month: Int, day: Int): Long {
        var totalDays = 0L
        if (year >= ANCHOR_JALALI_YEAR) {
            for (yr in ANCHOR_JALALI_YEAR until year) {
                totalDays += jalaliYearLength(yr)
            }
        } else {
            for (yr in year until ANCHOR_JALALI_YEAR) {
                totalDays -= jalaliYearLength(yr)
            }
        }
        for (mo in 1 until month) {
            totalDays += jalaliMonthLength(year, mo).toLong()
        }
        totalDays += (day - 1).toLong()
        return totalDays
    }

    private fun epochDaysToJalali(epochDays: Long): String {
        var y = ANCHOR_JALALI_YEAR
        var remaining = epochDays
        while (remaining < 0L) {
            y -= 1
            remaining += jalaliYearLength(y)
        }
        while (remaining >= jalaliYearLength(y)) {
            remaining -= jalaliYearLength(y)
            y += 1
        }
        var m = 1
        var d = 1
        for (month in 1..12) {
            val len = jalaliMonthLength(y, month).toLong()
            if (remaining < len) {
                m = month
                d = remaining.toInt() + 1
                break
            }
            remaining -= len
        }
        return String.format(Locale.US, "%04d/%02d/%02d", y, m, d)
    }

    private fun gregorianToJdn(year: Int, month: Int, day: Int): Long {
        val a = (14 - month) / 12
        val y = year + 4800 - a
        val m = month + 12 * a - 3
        return day.toLong() +
            (153 * m + 2) / 5 +
            365L * y +
            y / 4 -
            y / 100 +
            y / 400 -
            32045L
    }
}
