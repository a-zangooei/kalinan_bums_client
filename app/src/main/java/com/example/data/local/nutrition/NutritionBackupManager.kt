package com.example.data.local.nutrition

import androidx.room.withTransaction
import com.example.data.model.FoodBasketDateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class NutritionBackupImportResult(
    val importedPreferencesCount: Int,
    val importedConsumptionLogsCount: Int,
    val importedTransactionsCount: Int
)

/**
 * Exports and imports personal nutrition data (preferences, ratings, tags, personal food list,
 * consumption logs, and optional transaction history) as JSON without any auth secrets or cookies.
 */
class NutritionBackupManager(
    private val database: CullinanDatabase
) {
    private val accountDao = database.accountProfileDao()
    private val foodDao = database.foodCatalogDao()
    private val preferenceDao = database.foodPreferenceDao()
    private val consumptionDao = database.consumptionDao()
    private val transactionDao = database.mealTransactionDao()

    suspend fun exportAccountToJson(accountUsername: String): String = withContext(Dispatchers.IO) {
        val user = FoodNormalizationUtil.normalizeAccountUsername(accountUsername)
        val profile = accountDao.getProfileByUsername(user)
        val prefsWithTags = preferenceDao.getAllPreferencesWithTags(user)
        val logsWithFood = consumptionDao.getAllLogsWithFood(user)
        val transactions = transactionDao.getTransactions(user)

        val referencedFoodIds = buildSet {
            prefsWithTags.forEach { add(it.preference.canonicalFoodId) }
            logsWithFood.forEach { add(it.food.canonicalFoodId) }
            transactions.forEach { add(it.canonicalFoodId) }
        }
        val foodsMap = foodDao.getAllFoods()
            .filter { it.canonicalFoodId in referencedFoodIds }
            .associateBy { it.canonicalFoodId }

        val root = JSONObject().apply {
            put("schemaVersion", 1)
            put("exportedAtMs", System.currentTimeMillis())
            put("accountUsername", user)
            put("studentDisplayName", profile?.studentDisplayName.orEmpty())

            val prefsArray = JSONArray()
            for (item in prefsWithTags) {
                val food = foodsMap[item.preference.canonicalFoodId] ?: continue
                prefsArray.put(
                    JSONObject().apply {
                        put("foodNormalizedKey", food.normalizedKey)
                        put("foodDisplayName", food.displayName)
                        put("isHalfPortion", food.isHalfPortion)
                        put("personalRating", item.preference.personalRating ?: JSONObject.NULL)
                        put("ratingScaleMax", item.preference.ratingScaleMax)
                        put("sentiment", item.preference.sentiment)
                        put("isInPersonalList", item.preference.isInPersonalList)
                        put("priorityRank", item.preference.priorityRank)
                        put("customCategory", item.preference.customCategory ?: JSONObject.NULL)
                        put("personalNote", item.preference.personalNote ?: JSONObject.NULL)
                        put("updatedAtMs", item.preference.updatedAtMs)
                        put("tags", JSONArray(item.tags.map { it.name }))
                    }
                )
            }
            put("foodPreferences", prefsArray)

            val logsArray = JSONArray()
            for (logItem in logsWithFood) {
                logsArray.put(
                    JSONObject().apply {
                        put("foodNormalizedKey", logItem.food.normalizedKey)
                        put("foodDisplayName", logItem.food.displayName)
                        put("isHalfPortion", logItem.food.isHalfPortion)
                        put("consumedDateJalali", logItem.log.consumedDateJalali)
                        put("mealType", logItem.log.mealType)
                        put("quantity", logItem.log.quantity)
                        put("wasConsumed", logItem.log.wasConsumed)
                        put("experienceRating", logItem.log.experienceRating ?: JSONObject.NULL)
                        put("note", logItem.log.note ?: JSONObject.NULL)
                        put("sourceBadge", logItem.log.sourceBadge)
                        put("loggedAtMs", logItem.log.loggedAtMs)
                    }
                )
            }
            put("consumptionLogs", logsArray)

            val txArray = JSONArray()
            for (tx in transactions) {
                val food = foodsMap[tx.canonicalFoodId]
                txArray.put(
                    JSONObject().apply {
                        put("foodNormalizedKey", food?.normalizedKey ?: "")
                        put("snapshotFoodName", tx.snapshotFoodName)
                        put("snapshotDiningHall", tx.snapshotDiningHall)
                        put("dateJalali", tx.dateJalali)
                        put("mealType", tx.mealType)
                        put("isHalfPortion", tx.isHalfPortion)
                        put("quantity", tx.quantity)
                        put("announcedPriceRials", tx.announcedPriceRials)
                        put("actualPaidRials", tx.actualPaidRials ?: JSONObject.NULL)
                        put("operationSource", tx.operationSource)
                        put("status", tx.status)
                        put("serverReferenceId", tx.serverReferenceId ?: JSONObject.NULL)
                        put("clientIdempotencyKey", tx.clientIdempotencyKey)
                        put("createdAtMs", tx.createdAtMs)
                        put("updatedAtMs", tx.updatedAtMs)
                    }
                )
            }
            put("mealTransactions", txArray)
        }
        root.toString(2)
    }

    suspend fun importAccountFromJson(
        jsonString: String,
        targetUsernameOverride: String? = null
    ): NutritionBackupImportResult = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonString)
        val rawUser = targetUsernameOverride?.takeIf { it.isNotBlank() }
            ?: root.optString("accountUsername", "")
        val user = FoodNormalizationUtil.normalizeAccountUsername(rawUser)
        require(user.isNotBlank()) { "شناسه حساب کاربری در فایل پشتیبان معتبر نیست." }
        val displayName = root.optString("studentDisplayName", "")

        var importedPrefs = 0
        var importedLogs = 0
        var importedTx = 0

        database.withTransaction {
            accountDao.upsertProfile(accountUsername = user, studentDisplayName = displayName)

            val prefsArray = root.optJSONArray("foodPreferences") ?: JSONArray()
            for (i in 0 until prefsArray.length()) {
                val obj = prefsArray.optJSONObject(i) ?: continue
                val foodName = obj.optString("foodDisplayName", "").ifBlank { continue }
                val isHalf = obj.optBoolean("isHalfPortion", false)
                val resolvedFood = foodDao.resolveOrCreateCanonicalFood(
                    rawName = foodName,
                    sourceType = "BACKUP_IMPORT",
                    isHalfPortionHint = isHalf
                )
                val existingPref = preferenceDao.getPreference(user, resolvedFood.canonicalFoodId)
                val rating = if (obj.isNull("personalRating")) null else obj.optInt("personalRating")
                val scaleMax = if (obj.optInt("ratingScaleMax", 5) == 10) 10 else 5
                val prefId = preferenceDao.upsertPreference(
                    FoodPreferenceEntity(
                        preferenceId = existingPref?.preferenceId ?: 0L,
                        accountUsername = user,
                        canonicalFoodId = resolvedFood.canonicalFoodId,
                        personalRating = rating?.coerceIn(1, scaleMax),
                        ratingScaleMax = scaleMax,
                        sentiment = obj.optString("sentiment", NutritionSchemaConstants.SENTIMENT_NEUTRAL),
                        isInPersonalList = obj.optBoolean("isInPersonalList", false),
                        priorityRank = obj.optInt("priorityRank", 3).coerceIn(1, 5),
                        customCategory = obj.optString("customCategory", "").takeIf { !obj.isNull("customCategory") && it.isNotBlank() },
                        personalNote = obj.optString("personalNote", "").takeIf { !obj.isNull("personalNote") && it.isNotBlank() },
                        updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                    )
                )
                val resolvedPrefId = preferenceDao.getPreference(user, resolvedFood.canonicalFoodId)?.preferenceId ?: prefId
                val tagsJson = obj.optJSONArray("tags") ?: JSONArray()
                for (t in 0 until tagsJson.length()) {
                    val tagName = tagsJson.optString(t, "").trim()
                    if (tagName.isBlank()) continue
                    val tagId = preferenceDao.findTagByName(user, tagName)?.tagId
                        ?: preferenceDao.insertTagIgnore(
                            FoodTagEntity(accountUsername = user, name = tagName, isSystemTag = false)
                        ).takeIf { it > 0L }
                        ?: preferenceDao.findTagByName(user, tagName)?.tagId
                        ?: continue
                    preferenceDao.attachTag(FoodPreferenceTagCrossRef(resolvedPrefId, tagId))
                }
                importedPrefs++
            }

            val txArray = root.optJSONArray("mealTransactions") ?: JSONArray()
            for (i in 0 until txArray.length()) {
                val obj = txArray.optJSONObject(i) ?: continue
                val snapshotName = obj.optString("snapshotFoodName", "").ifBlank { continue }
                val date = FoodBasketDateUtils.normalizeJalaliDate(obj.optString("dateJalali", ""))
                val mealType = obj.optString("mealType", "")
                val key = obj.optString("clientIdempotencyKey", "").ifBlank {
                    "import_${user}_${date}_${mealType}_$i"
                }
                val resolvedFood = foodDao.resolveOrCreateCanonicalFood(
                    rawName = snapshotName,
                    sourceType = "BACKUP_IMPORT",
                    isHalfPortionHint = obj.optBoolean("isHalfPortion", false)
                )
                val actualPaid = if (obj.isNull("actualPaidRials")) null else obj.optLong("actualPaidRials")
                val serverRef = if (obj.isNull("serverReferenceId")) null else obj.optString("serverReferenceId", "").takeIf { it.isNotBlank() }
                transactionDao.upsertByIdempotencyKey(
                    MealTransactionEntity(
                        accountUsername = user,
                        canonicalFoodId = resolvedFood.canonicalFoodId,
                        snapshotFoodName = snapshotName,
                        snapshotDiningHall = obj.optString("snapshotDiningHall", ""),
                        dateJalali = date,
                        mealType = mealType,
                        isHalfPortion = obj.optBoolean("isHalfPortion", false),
                        quantity = obj.optInt("quantity", 1).coerceAtLeast(1),
                        announcedPriceRials = obj.optLong("announcedPriceRials", 0L),
                        actualPaidRials = actualPaid,
                        operationSource = obj.optString("operationSource", NutritionSchemaConstants.OP_SERVER_SNAPSHOT_DETECTED),
                        status = obj.optString("status", NutritionSchemaConstants.TX_RESERVED),
                        serverReferenceId = serverRef,
                        clientIdempotencyKey = key,
                        createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                        updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                    )
                )
                importedTx++
            }

            val existingLogs = consumptionDao.getAllLogsWithFood(user)
            val existingFingerprints = existingLogs.map {
                "${it.log.consumedDateJalali}|${it.log.mealType}|${it.food.normalizedKey}|${it.log.loggedAtMs}"
            }.toMutableSet()

            val logsArray = root.optJSONArray("consumptionLogs") ?: JSONArray()
            for (i in 0 until logsArray.length()) {
                val obj = logsArray.optJSONObject(i) ?: continue
                val foodName = obj.optString("foodDisplayName", "").ifBlank { continue }
                val isHalf = obj.optBoolean("isHalfPortion", false)
                val resolvedFood = foodDao.resolveOrCreateCanonicalFood(
                    rawName = foodName,
                    sourceType = "BACKUP_IMPORT",
                    isHalfPortionHint = isHalf
                )
                val date = FoodBasketDateUtils.normalizeJalaliDate(obj.optString("consumedDateJalali", ""))
                val mealType = obj.optString("mealType", "")
                val loggedAt = obj.optLong("loggedAtMs", System.currentTimeMillis())
                val fp = "$date|$mealType|${resolvedFood.normalizedKey}|$loggedAt"
                if (fp in existingFingerprints) continue

                consumptionDao.insertLog(
                    ConsumptionLogEntity(
                        accountUsername = user,
                        canonicalFoodId = resolvedFood.canonicalFoodId,
                        linkedTransactionId = null,
                        consumedDateJalali = date,
                        mealType = mealType,
                        quantity = obj.optInt("quantity", 1).coerceAtLeast(1),
                        wasConsumed = obj.optBoolean("wasConsumed", true),
                        experienceRating = if (obj.isNull("experienceRating")) null else obj.optInt("experienceRating"),
                        note = obj.optString("note", "").takeIf { !obj.isNull("note") && it.isNotBlank() },
                        sourceBadge = obj.optString("sourceBadge", NutritionSchemaConstants.CONSUMPTION_SOURCE_MANUAL),
                        loggedAtMs = loggedAt
                    )
                )
                existingFingerprints.add(fp)
                importedLogs++
            }
        }

        NutritionBackupImportResult(
            importedPreferencesCount = importedPrefs,
            importedConsumptionLogsCount = importedLogs,
            importedTransactionsCount = importedTx
        )
    }
}
