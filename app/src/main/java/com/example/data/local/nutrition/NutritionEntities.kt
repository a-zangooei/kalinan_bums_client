package com.example.data.local.nutrition

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation

object NutritionSchemaConstants {
    const val SOURCE_WEEKLY = "WEEKLY"
    const val SOURCE_DAILY_SALE = "DAILY_SALE"
    const val SOURCE_FOOD_BASKET = "FOOD_BASKET"

    const val OP_WEEKLY_RESERVE = "WEEKLY_RESERVE"
    const val OP_WEEKLY_CANCEL = "WEEKLY_CANCEL"
    const val OP_DAILY_SALE_BUY = "DAILY_SALE_BUY"
    const val OP_FOOD_BASKET_PUT = "FOOD_BASKET_PUT"
    const val OP_FOOD_BASKET_CANCEL = "FOOD_BASKET_CANCEL"
    const val OP_SERVER_SNAPSHOT_DETECTED = "SERVER_SNAPSHOT_DETECTED"

    const val TX_RESERVED = "RESERVED"
    const val TX_PURCHASED = "PURCHASED"
    const val TX_CANCELLED = "CANCELLED"
    const val TX_IN_BASKET = "IN_BASKET"
    const val TX_UNCERTAIN = "UNCERTAIN"
    const val TX_FAILED = "FAILED"

    const val CONSUMPTION_SOURCE_MANUAL = "USER_MANUAL"
    const val CONSUMPTION_SOURCE_SERVER_DELIVERED = "SERVER_DELIVERED"

    const val SENTIMENT_FAVORITE = "FAVORITE"
    const val SENTIMENT_NEUTRAL = "NEUTRAL"
    const val SENTIMENT_DISLIKED = "DISLIKED"
}

@Entity(tableName = "account_profiles")
data class AccountProfileEntity(
    @PrimaryKey
    val accountUsername: String,
    val studentDisplayName: String = "",
    val lastCreditRials: Long? = null,
    val lastCreditUpdatedAtMs: Long? = null,
    val lastOnlineSyncAtMs: Long = 0L
)

@Entity(
    tableName = "foods",
    indices = [
        Index(value = ["normalizedKey"], unique = true)
    ]
)
data class FoodEntity(
    @PrimaryKey(autoGenerate = true)
    val canonicalFoodId: Long = 0L,
    val normalizedKey: String,
    val displayName: String,
    val isHalfPortion: Boolean = false,
    val category: String? = null,
    val defaultCalories: Int? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "food_server_aliases",
    foreignKeys = [
        ForeignKey(
            entity = FoodEntity::class,
            parentColumns = ["canonicalFoodId"],
            childColumns = ["canonicalFoodId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["canonicalFoodId"]),
        Index(value = ["sourceType", "serverFoodId", "rawServerLabel"], unique = true)
    ]
)
data class FoodServerAliasEntity(
    @PrimaryKey(autoGenerate = true)
    val aliasId: Long = 0L,
    val canonicalFoodId: Long,
    val sourceType: String,
    val serverFoodId: String,
    val rawServerLabel: String,
    val lastSeenAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "menu_offerings",
    foreignKeys = [
        ForeignKey(
            entity = FoodEntity::class,
            parentColumns = ["canonicalFoodId"],
            childColumns = ["canonicalFoodId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = AccountProfileEntity::class,
            parentColumns = ["accountUsername"],
            childColumns = ["accountUsername"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["canonicalFoodId"]),
        Index(value = ["accountUsername"]),
        Index(
            value = ["accountUsername", "dateJalali", "mealType", "serverSelfId", "canonicalFoodId", "sourceType"],
            unique = true
        ),
        Index(value = ["accountUsername", "dateJalali", "mealType"])
    ]
)
data class MenuOfferingEntity(
    @PrimaryKey(autoGenerate = true)
    val offeringId: Long = 0L,
    val accountUsername: String,
    val canonicalFoodId: Long,
    val dateJalali: String,
    val dayOfWeekIndex: Int,
    val mealType: String,
    val diningHallName: String,
    val serverSelfId: String,
    val serverFoodId: String,
    val sourceType: String,
    val announcedPriceRials: Long,
    val isFree: Boolean,
    val calories: Int? = null,
    val isAvailable: Boolean = true,
    val serverStatus: String? = null,
    val isSelectedByUser: Boolean = false,
    val isRemovedFromLatestSync: Boolean = false,
    val lastSyncedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "meal_transactions",
    foreignKeys = [
        ForeignKey(
            entity = FoodEntity::class,
            parentColumns = ["canonicalFoodId"],
            childColumns = ["canonicalFoodId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = AccountProfileEntity::class,
            parentColumns = ["accountUsername"],
            childColumns = ["accountUsername"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["canonicalFoodId"]),
        Index(value = ["accountUsername"]),
        Index(value = ["clientIdempotencyKey"], unique = true),
        Index(value = ["accountUsername", "dateJalali", "mealType", "status"])
    ]
)
data class MealTransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val transactionId: Long = 0L,
    val accountUsername: String,
    val canonicalFoodId: Long,
    val snapshotFoodName: String,
    val snapshotDiningHall: String,
    val dateJalali: String,
    val mealType: String,
    val isHalfPortion: Boolean = false,
    val quantity: Int = 1,
    val announcedPriceRials: Long = 0L,
    val actualPaidRials: Long? = null,
    val operationSource: String,
    val status: String,
    val serverReferenceId: String? = null,
    val clientIdempotencyKey: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val reconciledAtMs: Long? = null
)

@Entity(
    tableName = "consumption_logs",
    foreignKeys = [
        ForeignKey(
            entity = FoodEntity::class,
            parentColumns = ["canonicalFoodId"],
            childColumns = ["canonicalFoodId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = AccountProfileEntity::class,
            parentColumns = ["accountUsername"],
            childColumns = ["accountUsername"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MealTransactionEntity::class,
            parentColumns = ["transactionId"],
            childColumns = ["linkedTransactionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["canonicalFoodId"]),
        Index(value = ["accountUsername"]),
        Index(value = ["linkedTransactionId"]),
        Index(value = ["accountUsername", "consumedDateJalali", "mealType"])
    ]
)
data class ConsumptionLogEntity(
    @PrimaryKey(autoGenerate = true)
    val consumptionId: Long = 0L,
    val accountUsername: String,
    val canonicalFoodId: Long,
    val linkedTransactionId: Long? = null,
    val consumedDateJalali: String,
    val mealType: String,
    val quantity: Int = 1,
    val wasConsumed: Boolean = true,
    val experienceRating: Int? = null,
    val note: String? = null,
    val sourceBadge: String = NutritionSchemaConstants.CONSUMPTION_SOURCE_MANUAL,
    val loggedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "food_preferences",
    foreignKeys = [
        ForeignKey(
            entity = FoodEntity::class,
            parentColumns = ["canonicalFoodId"],
            childColumns = ["canonicalFoodId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountProfileEntity::class,
            parentColumns = ["accountUsername"],
            childColumns = ["accountUsername"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["canonicalFoodId"]),
        Index(value = ["accountUsername"]),
        Index(value = ["accountUsername", "canonicalFoodId"], unique = true)
    ]
)
data class FoodPreferenceEntity(
    @PrimaryKey(autoGenerate = true)
    val preferenceId: Long = 0L,
    val accountUsername: String,
    val canonicalFoodId: Long,
    val personalRating: Int? = null,
    val ratingScaleMax: Int = 5,
    val sentiment: String = NutritionSchemaConstants.SENTIMENT_NEUTRAL,
    val isInPersonalList: Boolean = false,
    val priorityRank: Int = 3,
    val customCategory: String? = null,
    val personalNote: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "food_tags",
    foreignKeys = [
        ForeignKey(
            entity = AccountProfileEntity::class,
            parentColumns = ["accountUsername"],
            childColumns = ["accountUsername"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["accountUsername"]),
        Index(value = ["accountUsername", "name"], unique = true)
    ]
)
data class FoodTagEntity(
    @PrimaryKey(autoGenerate = true)
    val tagId: Long = 0L,
    val accountUsername: String,
    val name: String,
    val isSystemTag: Boolean = false,
    val colorToken: String? = null
)

@Entity(
    tableName = "food_preference_tags",
    primaryKeys = ["preferenceId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = FoodPreferenceEntity::class,
            parentColumns = ["preferenceId"],
            childColumns = ["preferenceId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FoodTagEntity::class,
            parentColumns = ["tagId"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["preferenceId"]),
        Index(value = ["tagId"])
    ]
)
data class FoodPreferenceTagCrossRef(
    val preferenceId: Long,
    val tagId: Long
)

@Entity(
    tableName = "sync_metadata",
    primaryKeys = ["accountUsername", "scopeKey"],
    foreignKeys = [
        ForeignKey(
            entity = AccountProfileEntity::class,
            parentColumns = ["accountUsername"],
            childColumns = ["accountUsername"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["accountUsername"])
    ]
)
data class SyncMetadataEntity(
    val accountUsername: String,
    val scopeKey: String,
    val lastSyncedAtMs: Long,
    val lastOutcome: String,
    val itemCount: Int = 0,
    val staleAfterMs: Long = 6 * 60 * 60 * 1000L
)

data class FoodPreferenceWithTags(
    @Embedded val preference: FoodPreferenceEntity,
    @Relation(
        parentColumn = "preferenceId",
        entity = FoodTagEntity::class,
        entityColumn = "tagId",
        associateBy = Junction(
            value = FoodPreferenceTagCrossRef::class,
            parentColumn = "preferenceId",
            entityColumn = "tagId"
        )
    )
    val tags: List<FoodTagEntity>
)

data class MenuOfferingWithFood(
    @Embedded val offering: MenuOfferingEntity,
    @Relation(
        parentColumn = "canonicalFoodId",
        entityColumn = "canonicalFoodId"
    )
    val food: FoodEntity
)

data class ConsumptionWithFood(
    @Embedded val log: ConsumptionLogEntity,
    @Relation(
        parentColumn = "canonicalFoodId",
        entityColumn = "canonicalFoodId"
    )
    val food: FoodEntity
)

data class MealSpendRow(
    val mealType: String,
    val confirmedSpendRials: Long,
    val unpricedCount: Int,
    val itemCount: Int
)

data class HallSpendRow(
    val diningHall: String,
    val confirmedSpendRials: Long,
    val unpricedCount: Int,
    val itemCount: Int
)
