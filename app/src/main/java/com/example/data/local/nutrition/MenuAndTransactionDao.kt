package com.example.data.local.nutrition

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountProfileDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(profile: AccountProfileEntity): Long

    @Update
    suspend fun update(profile: AccountProfileEntity)

    @Transaction
    suspend fun upsertProfile(
        accountUsername: String,
        studentDisplayName: String = "",
        lastCreditRials: Long? = null,
        lastOnlineSyncAtMs: Long? = null
    ) {
        val existing = getProfileByUsername(accountUsername)
        val now = System.currentTimeMillis()
        if (existing == null) {
            insertIgnore(
                AccountProfileEntity(
                    accountUsername = accountUsername,
                    studentDisplayName = studentDisplayName.trim(),
                    lastCreditRials = lastCreditRials,
                    lastCreditUpdatedAtMs = if (lastCreditRials != null) now else null,
                    lastOnlineSyncAtMs = lastOnlineSyncAtMs ?: 0L
                )
            )
        } else {
            update(
                existing.copy(
                    studentDisplayName = studentDisplayName.trim().ifBlank { existing.studentDisplayName },
                    lastCreditRials = lastCreditRials ?: existing.lastCreditRials,
                    lastCreditUpdatedAtMs = if (lastCreditRials != null) now else existing.lastCreditUpdatedAtMs,
                    lastOnlineSyncAtMs = lastOnlineSyncAtMs ?: existing.lastOnlineSyncAtMs
                )
            )
        }
    }

    @Query("SELECT * FROM account_profiles ORDER BY lastOnlineSyncAtMs DESC, accountUsername ASC")
    fun observeAllProfiles(): Flow<List<AccountProfileEntity>>

    @Query("SELECT * FROM account_profiles ORDER BY lastOnlineSyncAtMs DESC, accountUsername ASC")
    suspend fun getAllProfiles(): List<AccountProfileEntity>

    @Query("SELECT * FROM account_profiles WHERE accountUsername = :accountUsername LIMIT 1")
    suspend fun getProfileByUsername(accountUsername: String): AccountProfileEntity?

    @Query("SELECT * FROM account_profiles WHERE accountUsername = :accountUsername LIMIT 1")
    fun observeProfile(accountUsername: String): Flow<AccountProfileEntity?>

    @Query("DELETE FROM account_profiles WHERE accountUsername = :accountUsername")
    suspend fun deleteProfile(accountUsername: String)

    @Query("DELETE FROM account_profiles")
    suspend fun deleteAllProfiles()
}

@Dao
interface FoodCatalogDao {
    @Query("SELECT * FROM foods WHERE normalizedKey = :normalizedKey LIMIT 1")
    suspend fun findByNormalizedKey(normalizedKey: String): FoodEntity?

    @Query("SELECT * FROM foods WHERE canonicalFoodId = :canonicalFoodId LIMIT 1")
    suspend fun getById(canonicalFoodId: Long): FoodEntity?

    @Query("SELECT * FROM foods WHERE canonicalFoodId = :canonicalFoodId LIMIT 1")
    fun observeById(canonicalFoodId: Long): Flow<FoodEntity?>

    @Query("SELECT * FROM foods ORDER BY displayName ASC")
    fun observeAllFoods(): Flow<List<FoodEntity>>

    @Query("SELECT * FROM foods ORDER BY displayName ASC")
    suspend fun getAllFoods(): List<FoodEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFoodIgnore(food: FoodEntity): Long

    @Update
    suspend fun updateFood(food: FoodEntity)

    @Query(
        """
        SELECT f.* FROM foods f
        INNER JOIN food_server_aliases a ON a.canonicalFoodId = f.canonicalFoodId
        WHERE a.sourceType = :sourceType
          AND a.serverFoodId = :serverFoodId
          AND a.rawServerLabel = :rawServerLabel
        LIMIT 1
        """
    )
    suspend fun findByAlias(
        sourceType: String,
        serverFoodId: String,
        rawServerLabel: String
    ): FoodEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlias(alias: FoodServerAliasEntity): Long

    @Query("SELECT * FROM food_server_aliases WHERE canonicalFoodId = :canonicalFoodId")
    suspend fun getAliasesForFood(canonicalFoodId: Long): List<FoodServerAliasEntity>

    @Transaction
    suspend fun resolveOrCreateCanonicalFood(
        rawName: String,
        sourceType: String,
        serverFoodId: String = "",
        rawServerLabel: String = rawName,
        isHalfPortionHint: Boolean = false,
        calories: Int? = null,
        category: String? = null
    ): FoodEntity {
        val canonicalKey = FoodNormalizationUtil.buildCanonicalFoodKey(rawName, isHalfPortionHint)
        var existing = findByNormalizedKey(canonicalKey.normalizedKey)

        if (existing == null && serverFoodId.isNotBlank() && serverFoodId != "-1") {
            val aliased = findByAlias(sourceType, serverFoodId, rawServerLabel.trim())
            if (aliased != null && aliased.isHalfPortion == canonicalKey.isHalfPortion) {
                existing = aliased
            }
        }

        val resolved = if (existing == null) {
            val insertedId = insertFoodIgnore(
                FoodEntity(
                    normalizedKey = canonicalKey.normalizedKey,
                    displayName = canonicalKey.displayName,
                    isHalfPortion = canonicalKey.isHalfPortion,
                    category = category,
                    defaultCalories = calories?.takeIf { it > 0 }
                )
            )
            if (insertedId > 0L) {
                getById(insertedId)!!
            } else {
                findByNormalizedKey(canonicalKey.normalizedKey)!!
            }
        } else {
            val updatedCalories = calories?.takeIf { it > 0 } ?: existing.defaultCalories
            val updatedCategory = category?.takeIf { it.isNotBlank() } ?: existing.category
            if (updatedCalories != existing.defaultCalories || updatedCategory != existing.category) {
                val updated = existing.copy(
                    defaultCalories = updatedCalories,
                    category = updatedCategory
                )
                updateFood(updated)
                updated
            } else {
                existing
            }
        }

        val cleanLabel = rawServerLabel.trim()
        if (cleanLabel.isNotBlank()) {
            upsertAlias(
                FoodServerAliasEntity(
                    canonicalFoodId = resolved.canonicalFoodId,
                    sourceType = sourceType,
                    serverFoodId = serverFoodId.trim(),
                    rawServerLabel = cleanLabel,
                    lastSeenAtMs = System.currentTimeMillis()
                )
            )
        }
        return resolved
    }
}

@Dao
interface MenuOfferingDao {
    @Query(
        """
        SELECT * FROM menu_offerings
        WHERE accountUsername = :accountUsername
          AND dateJalali = :dateJalali
          AND mealType = :mealType
          AND serverSelfId = :serverSelfId
          AND canonicalFoodId = :canonicalFoodId
          AND sourceType = :sourceType
        LIMIT 1
        """
    )
    suspend fun findUniqueOffering(
        accountUsername: String,
        dateJalali: String,
        mealType: String,
        serverSelfId: String,
        canonicalFoodId: Long,
        sourceType: String
    ): MenuOfferingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOffering(offering: MenuOfferingEntity): Long

    @Query(
        """
        UPDATE menu_offerings
        SET isRemovedFromLatestSync = 1
        WHERE accountUsername = :accountUsername
          AND dateJalali = :dateJalali
          AND mealType = :mealType
          AND sourceType = :sourceType
          AND lastSyncedAtMs < :syncTimestampMs
        """
    )
    suspend fun markStaleOfferingsInSlot(
        accountUsername: String,
        dateJalali: String,
        mealType: String,
        sourceType: String,
        syncTimestampMs: Long
    )

    @Transaction
    @Query(
        """
        SELECT * FROM menu_offerings
        WHERE accountUsername = :accountUsername
          AND dateJalali = :dateJalali
          AND isRemovedFromLatestSync = 0
        ORDER BY mealType ASC, isSelectedByUser DESC, announcedPriceRials ASC
        """
    )
    fun observeOfferingsForDate(
        accountUsername: String,
        dateJalali: String
    ): Flow<List<MenuOfferingWithFood>>

    @Transaction
    @Query(
        """
        SELECT * FROM menu_offerings
        WHERE accountUsername = :accountUsername
          AND dateJalali = :dateJalali
          AND isRemovedFromLatestSync = 0
        ORDER BY mealType ASC, isSelectedByUser DESC, announcedPriceRials ASC
        """
    )
    suspend fun getOfferingsForDate(
        accountUsername: String,
        dateJalali: String
    ): List<MenuOfferingWithFood>

    @Transaction
    @Query(
        """
        SELECT * FROM menu_offerings
        WHERE accountUsername = :accountUsername
          AND dateJalali >= :fromDateJalali
          AND dateJalali <= :toDateJalali
          AND isRemovedFromLatestSync = 0
        ORDER BY dateJalali ASC, mealType ASC
        """
    )
    fun observeOfferingsInRange(
        accountUsername: String,
        fromDateJalali: String,
        toDateJalali: String
    ): Flow<List<MenuOfferingWithFood>>

    @Transaction
    @Query(
        """
        SELECT * FROM menu_offerings
        WHERE accountUsername = :accountUsername
          AND dateJalali >= :fromDateJalali
          AND dateJalali <= :toDateJalali
          AND isRemovedFromLatestSync = 0
        ORDER BY dateJalali ASC, mealType ASC
        """
    )
    suspend fun getOfferingsInRange(
        accountUsername: String,
        fromDateJalali: String,
        toDateJalali: String
    ): List<MenuOfferingWithFood>

    @Transaction
    @Query(
        """
        SELECT * FROM menu_offerings
        WHERE accountUsername = :accountUsername
          AND canonicalFoodId = :canonicalFoodId
          AND isRemovedFromLatestSync = 0
        ORDER BY dateJalali DESC
        """
    )
    fun observeHistoryForFood(
        accountUsername: String,
        canonicalFoodId: Long
    ): Flow<List<MenuOfferingWithFood>>

    @Query(
        """
        SELECT DISTINCT dateJalali FROM menu_offerings
        WHERE accountUsername = :accountUsername
          AND isRemovedFromLatestSync = 0
        ORDER BY dateJalali DESC
        """
    )
    fun observeCachedDates(accountUsername: String): Flow<List<String>>

    @Query("DELETE FROM menu_offerings WHERE accountUsername = :accountUsername")
    suspend fun deleteByAccount(accountUsername: String)
}

@Dao
interface MealTransactionDao {
    @Query("SELECT * FROM meal_transactions WHERE clientIdempotencyKey = :key LIMIT 1")
    suspend fun findByIdempotencyKey(key: String): MealTransactionEntity?

    @Query(
        """
        SELECT * FROM meal_transactions
        WHERE accountUsername = :accountUsername
          AND dateJalali = :dateJalali
          AND mealType = :mealType
          AND status = :status
        ORDER BY updatedAtMs DESC
        LIMIT 1
        """
    )
    suspend fun findLatestBySlotAndStatus(
        accountUsername: String,
        dateJalali: String,
        mealType: String,
        status: String
    ): MealTransactionEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(tx: MealTransactionEntity): Long

    @Update
    suspend fun update(tx: MealTransactionEntity)

    @Transaction
    suspend fun upsertByIdempotencyKey(tx: MealTransactionEntity): Long {
        val existing = findByIdempotencyKey(tx.clientIdempotencyKey)
        return if (existing == null) {
            val inserted = insertIgnore(tx)
            if (inserted > 0L) inserted else findByIdempotencyKey(tx.clientIdempotencyKey)?.transactionId ?: 0L
        } else {
            val isSameFood = existing.canonicalFoodId == tx.canonicalFoodId
            val isReopenedFromCancelled = existing.status == NutritionSchemaConstants.TX_CANCELLED &&
                tx.status != NutritionSchemaConstants.TX_CANCELLED
            val preserveExistingActual = isSameFood && !isReopenedFromCancelled
            val mergedActual = tx.actualPaidRials ?: if (preserveExistingActual) existing.actualPaidRials else null
            val mergedName = if (isSameFood && existing.snapshotFoodName.isNotBlank()) {
                existing.snapshotFoodName
            } else {
                tx.snapshotFoodName.ifBlank { existing.snapshotFoodName }
            }
            val mergedPrice = if (!isSameFood || isReopenedFromCancelled || existing.announcedPriceRials <= 0L) {
                tx.announcedPriceRials
            } else {
                existing.announcedPriceRials
            }
            update(
                existing.copy(
                    canonicalFoodId = tx.canonicalFoodId,
                    snapshotFoodName = mergedName,
                    snapshotDiningHall = tx.snapshotDiningHall.ifBlank { existing.snapshotDiningHall },
                    isHalfPortion = tx.isHalfPortion,
                    quantity = tx.quantity,
                    announcedPriceRials = mergedPrice,
                    actualPaidRials = mergedActual,
                    operationSource = tx.operationSource,
                    status = tx.status,
                    serverReferenceId = tx.serverReferenceId ?: existing.serverReferenceId,
                    updatedAtMs = tx.updatedAtMs,
                    reconciledAtMs = tx.reconciledAtMs ?: existing.reconciledAtMs
                )
            )
            existing.transactionId
        }
    }

    @Query(
        """
        SELECT * FROM meal_transactions
        WHERE accountUsername = :accountUsername
        ORDER BY dateJalali DESC, updatedAtMs DESC
        """
    )
    fun observeTransactions(accountUsername: String): Flow<List<MealTransactionEntity>>

    @Query(
        """
        SELECT * FROM meal_transactions
        WHERE accountUsername = :accountUsername
        ORDER BY dateJalali DESC, updatedAtMs DESC
        """
    )
    suspend fun getTransactions(accountUsername: String): List<MealTransactionEntity>

    @Query(
        """
        SELECT * FROM meal_transactions
        WHERE accountUsername = :accountUsername
          AND dateJalali = :dateJalali
        ORDER BY updatedAtMs DESC
        """
    )
    fun observeTransactionsForDate(
        accountUsername: String,
        dateJalali: String
    ): Flow<List<MealTransactionEntity>>

    @Query(
        """
        SELECT * FROM meal_transactions
        WHERE accountUsername = :accountUsername
          AND dateJalali = :dateJalali
        ORDER BY updatedAtMs DESC
        """
    )
    suspend fun getTransactionsForDate(
        accountUsername: String,
        dateJalali: String
    ): List<MealTransactionEntity>

    @Query(
        """
        SELECT * FROM meal_transactions
        WHERE accountUsername = :accountUsername
          AND status = 'UNCERTAIN'
        ORDER BY updatedAtMs DESC
        """
    )
    suspend fun getUncertainTransactions(accountUsername: String): List<MealTransactionEntity>

    @Query(
        """
        SELECT
            mealType AS mealType,
            COALESCE(SUM(CASE WHEN actualPaidRials IS NOT NULL THEN actualPaidRials ELSE 0 END), 0) AS confirmedSpendRials,
            COALESCE(SUM(CASE WHEN actualPaidRials IS NULL THEN 1 ELSE 0 END), 0) AS unpricedCount,
            COUNT(*) AS itemCount
        FROM meal_transactions
        WHERE accountUsername = :accountUsername
          AND dateJalali >= :fromDateJalali
          AND dateJalali <= :toDateJalali
          AND status IN ('RESERVED', 'PURCHASED', 'IN_BASKET')
        GROUP BY mealType
        """
    )
    suspend fun getSpendBreakdownByMeal(
        accountUsername: String,
        fromDateJalali: String,
        toDateJalali: String
    ): List<MealSpendRow>

    @Query(
        """
        SELECT
            snapshotDiningHall AS diningHall,
            COALESCE(SUM(CASE WHEN actualPaidRials IS NOT NULL THEN actualPaidRials ELSE 0 END), 0) AS confirmedSpendRials,
            COALESCE(SUM(CASE WHEN actualPaidRials IS NULL THEN 1 ELSE 0 END), 0) AS unpricedCount,
            COUNT(*) AS itemCount
        FROM meal_transactions
        WHERE accountUsername = :accountUsername
          AND dateJalali >= :fromDateJalali
          AND dateJalali <= :toDateJalali
          AND status IN ('RESERVED', 'PURCHASED', 'IN_BASKET')
        GROUP BY snapshotDiningHall
        ORDER BY confirmedSpendRials DESC
        """
    )
    suspend fun getSpendBreakdownByHall(
        accountUsername: String,
        fromDateJalali: String,
        toDateJalali: String
    ): List<HallSpendRow>

    @Query("DELETE FROM meal_transactions WHERE accountUsername = :accountUsername")
    suspend fun deleteByAccount(accountUsername: String)
}
