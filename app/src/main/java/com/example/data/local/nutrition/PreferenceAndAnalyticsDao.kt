package com.example.data.local.nutrition

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConsumptionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ConsumptionLogEntity): Long

    @Update
    suspend fun updateLog(log: ConsumptionLogEntity)

    @Query("DELETE FROM consumption_logs WHERE consumptionId = :consumptionId")
    suspend fun deleteLogById(consumptionId: Long)

    @Query(
        """
        SELECT * FROM consumption_logs
        WHERE accountUsername = :accountUsername
          AND linkedTransactionId = :transactionId
        LIMIT 1
        """
    )
    suspend fun findByLinkedTransaction(
        accountUsername: String,
        transactionId: Long
    ): ConsumptionLogEntity?

    @Transaction
    @Query(
        """
        SELECT * FROM consumption_logs
        WHERE accountUsername = :accountUsername
        ORDER BY consumedDateJalali DESC, loggedAtMs DESC
        """
    )
    fun observeAllLogsWithFood(accountUsername: String): Flow<List<ConsumptionWithFood>>

    @Transaction
    @Query(
        """
        SELECT * FROM consumption_logs
        WHERE accountUsername = :accountUsername
        ORDER BY consumedDateJalali DESC, loggedAtMs DESC
        """
    )
    suspend fun getAllLogsWithFood(accountUsername: String): List<ConsumptionWithFood>

    @Transaction
    @Query(
        """
        SELECT * FROM consumption_logs
        WHERE accountUsername = :accountUsername
          AND consumedDateJalali = :dateJalali
        ORDER BY loggedAtMs DESC
        """
    )
    fun observeLogsForDate(
        accountUsername: String,
        dateJalali: String
    ): Flow<List<ConsumptionWithFood>>

    @Transaction
    @Query(
        """
        SELECT * FROM consumption_logs
        WHERE accountUsername = :accountUsername
          AND consumedDateJalali = :dateJalali
        ORDER BY loggedAtMs DESC
        """
    )
    suspend fun getLogsForDate(
        accountUsername: String,
        dateJalali: String
    ): List<ConsumptionWithFood>

    @Query(
        """
        SELECT * FROM consumption_logs
        WHERE accountUsername = :accountUsername
          AND canonicalFoodId = :canonicalFoodId
        ORDER BY consumedDateJalali DESC, loggedAtMs DESC
        """
    )
    fun observeLogsForFood(
        accountUsername: String,
        canonicalFoodId: Long
    ): Flow<List<ConsumptionLogEntity>>

    @Query("DELETE FROM consumption_logs WHERE accountUsername = :accountUsername")
    suspend fun deleteByAccount(accountUsername: String)
}

@Dao
interface FoodPreferenceDao {
    @Query(
        """
        SELECT * FROM food_preferences
        WHERE accountUsername = :accountUsername
          AND canonicalFoodId = :canonicalFoodId
        LIMIT 1
        """
    )
    suspend fun getPreference(
        accountUsername: String,
        canonicalFoodId: Long
    ): FoodPreferenceEntity?

    @Transaction
    @Query(
        """
        SELECT * FROM food_preferences
        WHERE accountUsername = :accountUsername
          AND canonicalFoodId = :canonicalFoodId
        LIMIT 1
        """
    )
    fun observePreferenceWithTags(
        accountUsername: String,
        canonicalFoodId: Long
    ): Flow<FoodPreferenceWithTags?>

    @Transaction
    @Query(
        """
        SELECT * FROM food_preferences
        WHERE accountUsername = :accountUsername
        ORDER BY updatedAtMs DESC
        """
    )
    fun observeAllPreferencesWithTags(accountUsername: String): Flow<List<FoodPreferenceWithTags>>

    @Transaction
    @Query(
        """
        SELECT * FROM food_preferences
        WHERE accountUsername = :accountUsername
        ORDER BY updatedAtMs DESC
        """
    )
    suspend fun getAllPreferencesWithTags(accountUsername: String): List<FoodPreferenceWithTags>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreference(preference: FoodPreferenceEntity): Long

    @Query("SELECT * FROM food_tags WHERE accountUsername = :accountUsername ORDER BY isSystemTag DESC, name ASC")
    fun observeTagsForAccount(accountUsername: String): Flow<List<FoodTagEntity>>

    @Query("SELECT * FROM food_tags WHERE accountUsername = :accountUsername ORDER BY isSystemTag DESC, name ASC")
    suspend fun getTagsForAccount(accountUsername: String): List<FoodTagEntity>

    @Query("SELECT * FROM food_tags WHERE accountUsername = :accountUsername AND name = :name LIMIT 1")
    suspend fun findTagByName(accountUsername: String, name: String): FoodTagEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTagIgnore(tag: FoodTagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun attachTag(crossRef: FoodPreferenceTagCrossRef)

    @Query("DELETE FROM food_preference_tags WHERE preferenceId = :preferenceId AND tagId = :tagId")
    suspend fun detachTag(preferenceId: Long, tagId: Long)

    @Query("DELETE FROM food_preference_tags WHERE preferenceId = :preferenceId")
    suspend fun clearTagsForPreference(preferenceId: Long)

    @Query("DELETE FROM food_preferences WHERE accountUsername = :accountUsername")
    suspend fun deletePreferencesByAccount(accountUsername: String)

    @Query("DELETE FROM food_tags WHERE accountUsername = :accountUsername")
    suspend fun deleteTagsByAccount(accountUsername: String)
}

@Dao
interface SyncMetadataDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metadata: SyncMetadataEntity)

    @Query("SELECT * FROM sync_metadata WHERE accountUsername = :accountUsername AND scopeKey = :scopeKey LIMIT 1")
    suspend fun getByScope(accountUsername: String, scopeKey: String): SyncMetadataEntity?

    @Query("SELECT * FROM sync_metadata WHERE accountUsername = :accountUsername ORDER BY lastSyncedAtMs DESC")
    fun observeAllForAccount(accountUsername: String): Flow<List<SyncMetadataEntity>>

    @Query("DELETE FROM sync_metadata WHERE accountUsername = :accountUsername")
    suspend fun deleteByAccount(accountUsername: String)
}
