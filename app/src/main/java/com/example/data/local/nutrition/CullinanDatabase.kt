package com.example.data.local.nutrition

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

object NutritionMigrations {
    /**
     * Registry of explicit schema migrations.
     * Policy: Never call fallbackToDestructiveMigration(); user ratings, notes,
     * personal lists, and consumption logs must survive schema upgrades.
     */
    val ALL_MIGRATIONS: Array<Migration> = emptyArray()
}

@Database(
    entities = [
        AccountProfileEntity::class,
        FoodEntity::class,
        FoodServerAliasEntity::class,
        MenuOfferingEntity::class,
        MealTransactionEntity::class,
        ConsumptionLogEntity::class,
        FoodPreferenceEntity::class,
        FoodTagEntity::class,
        FoodPreferenceTagCrossRef::class,
        SyncMetadataEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class CullinanDatabase : RoomDatabase() {
    abstract fun accountProfileDao(): AccountProfileDao
    abstract fun foodCatalogDao(): FoodCatalogDao
    abstract fun menuOfferingDao(): MenuOfferingDao
    abstract fun mealTransactionDao(): MealTransactionDao
    abstract fun consumptionDao(): ConsumptionDao
    abstract fun foodPreferenceDao(): FoodPreferenceDao
    abstract fun syncMetadataDao(): SyncMetadataDao

    companion object {
        const val DATABASE_NAME = "cullinan_nutrition.db"

        @Volatile
        private var INSTANCE: CullinanDatabase? = null

        fun getInstance(context: Context): CullinanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildPersistentDatabase(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }

        private fun buildPersistentDatabase(appContext: Context): CullinanDatabase {
            return Room.databaseBuilder(
                appContext,
                CullinanDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(*NutritionMigrations.ALL_MIGRATIONS)
                .build()
        }

        fun createInMemoryForTest(context: Context): CullinanDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                CullinanDatabase::class.java
            )
                .allowMainThreadQueries()
                .build()
        }
    }
}
