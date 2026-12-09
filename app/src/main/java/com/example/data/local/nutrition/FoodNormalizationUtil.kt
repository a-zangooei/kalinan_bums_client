package com.example.data.local.nutrition

import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MealType

data class CanonicalFoodKey(
    val normalizedKey: String,
    val displayName: String,
    val isHalfPortion: Boolean
)

object FoodNormalizationUtil {

    private val PRICE_SUFFIX_REGEX = Regex("""\s*(?:\(?\s*\d[\d,]*\s*ریال\s*\)?|\(\s*رایگان\s*\)|رایگان|مصوب)\s*$""")
    private val INLINE_PRICE_REGEX = Regex("""(\d[\d,]*)\s*ریال""")
    private val HALF_PORTION_REGEX = Regex("""(?:\(?\s*نیم\s*[‌\u200C ]?\s*پرس\s*\)?)""")
    private val DIACRITICS_REGEX = Regex("""[\u064B-\u065F\u0670\u0640]""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    fun normalizeAccountUsername(raw: String): String {
        return FoodBasketDateUtils.toEnglishDigits(raw).trim()
    }

    fun normalizeFoodText(raw: String): String {
        val asciiDigits = FoodBasketDateUtils.toEnglishDigits(raw)
        return asciiDigits
            .replace('ي', 'ی')
            .replace('ى', 'ی')
            .replace('ك', 'ک')
            .replace('ة', 'ه')
            .replace('\u200C', ' ')
            .replace(DIACRITICS_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun buildCanonicalFoodKey(
        rawName: String,
        isHalfPortionHint: Boolean = false
    ): CanonicalFoodKey {
        var stripped = normalizeFoodText(rawName)
        while (PRICE_SUFFIX_REGEX.containsMatchIn(stripped)) {
            stripped = stripped.replace(PRICE_SUFFIX_REGEX, "").trim()
        }
        val detectedHalf = isHalfPortionHint || HALF_PORTION_REGEX.containsMatchIn(stripped)
        val baseClean = stripped
            .replace(HALF_PORTION_REGEX, " ")
            .replace("()", "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .ifBlank { stripped.ifBlank { "غذای نامشخص" } }

        val portionSuffix = if (detectedHalf) "_half" else "_full"
        val normalizedKey = "${baseClean.lowercase()}$portionSuffix"
        val displayName = if (detectedHalf && !baseClean.contains("نیم")) {
            "$baseClean (نیم پرس)"
        } else {
            baseClean
        }
        return CanonicalFoodKey(
            normalizedKey = normalizedKey,
            displayName = displayName,
            isHalfPortion = detectedHalf
        )
    }

    fun parsePriceRials(rawText: String?): Long? {
        if (rawText.isNullOrBlank()) return null
        val normalized = normalizeFoodText(rawText)
        if (normalized.isBlank() || normalized == "-") return null
        if (normalized.contains("رایگان")) return 0L
        val inlineMatch = INLINE_PRICE_REGEX.find(normalized)
        val digits = if (inlineMatch != null) {
            inlineMatch.groupValues[1].replace(",", "")
        } else {
            normalized.filter { it.isDigit() }
        }
        return digits.toLongOrNull()
    }

    fun formatRials(amountRials: Long): String {
        return if (amountRials <= 0L) "رایگان" else "%,d ریال".format(amountRials)
    }

    fun formatSignedRials(amountRials: Long): String {
        return when {
            amountRials == 0L -> "رایگان"
            amountRials < 0L -> "-%,d ریال".format(-amountRials)
            else -> "%,d ریال".format(amountRials)
        }
    }

    fun formatTomanApprox(amountRials: Long): String {
        if (amountRials == 0L) return "رایگان"
        val absTomans = kotlin.math.abs(amountRials) / 10L
        val prefix = if (amountRials < 0L) "-" else ""
        return "$prefix%,d تومان".format(absTomans)
    }

    fun mealTypeOrder(mealTypeName: String): Int = when (mealTypeName) {
        MealType.BREAKFAST.name -> 0
        MealType.LUNCH.name -> 1
        MealType.DINNER.name -> 2
        else -> 3
    }

    fun mealTypeTitlePersian(mealTypeName: String): String = when (mealTypeName) {
        MealType.BREAKFAST.name -> "صبحانه"
        MealType.LUNCH.name -> "ناهار"
        MealType.DINNER.name -> "شام"
        else -> mealTypeName
    }
}
