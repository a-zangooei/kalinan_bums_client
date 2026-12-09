package com.example.data.local.nutrition

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.nutritionAssistantDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "nutrition_assistant_settings"
)

@Immutable
data class RecommenderSettings(
    val ratingWeight: Float = 0.35f,
    val priorityWeight: Float = 0.25f,
    val costWeight: Float = 0.15f,
    val noveltyWeight: Float = 0.15f,
    val hallWeight: Float = 0.10f,
    val repeatPenaltyWeight: Float = 0.25f,
    val minRepeatIntervalDays: Int = 7,
    val weeklyBudgetRials: Long? = null,
    val ratingScaleMax: Int = 5,
    val excludeDislikedInRecommendations: Boolean = true
)

class NutritionPreferencesDataStore(context: Context) {

    private val dataStore = context.applicationContext.nutritionAssistantDataStore

    val settingsFlow: Flow<RecommenderSettings> = dataStore.data.map { prefs ->
        RecommenderSettings(
            ratingWeight = prefs[KEY_RATING_WEIGHT] ?: 0.35f,
            priorityWeight = prefs[KEY_PRIORITY_WEIGHT] ?: 0.25f,
            costWeight = prefs[KEY_COST_WEIGHT] ?: 0.15f,
            noveltyWeight = prefs[KEY_NOVELTY_WEIGHT] ?: 0.15f,
            hallWeight = prefs[KEY_HALL_WEIGHT] ?: 0.10f,
            repeatPenaltyWeight = prefs[KEY_REPEAT_PENALTY_WEIGHT] ?: 0.25f,
            minRepeatIntervalDays = (prefs[KEY_MIN_REPEAT_DAYS] ?: 7).coerceIn(1, 30),
            weeklyBudgetRials = prefs[KEY_WEEKLY_BUDGET_RIALS]?.takeIf { it > 0L },
            ratingScaleMax = if ((prefs[KEY_RATING_SCALE_MAX] ?: 5) == 10) 10 else 5,
            excludeDislikedInRecommendations = prefs[KEY_EXCLUDE_DISLIKED] ?: true
        )
    }

    suspend fun getSettings(): RecommenderSettings = settingsFlow.first()

    suspend fun updateSettings(transform: (RecommenderSettings) -> RecommenderSettings) {
        dataStore.edit { prefs ->
            val current = RecommenderSettings(
                ratingWeight = prefs[KEY_RATING_WEIGHT] ?: 0.35f,
                priorityWeight = prefs[KEY_PRIORITY_WEIGHT] ?: 0.25f,
                costWeight = prefs[KEY_COST_WEIGHT] ?: 0.15f,
                noveltyWeight = prefs[KEY_NOVELTY_WEIGHT] ?: 0.15f,
                hallWeight = prefs[KEY_HALL_WEIGHT] ?: 0.10f,
                repeatPenaltyWeight = prefs[KEY_REPEAT_PENALTY_WEIGHT] ?: 0.25f,
                minRepeatIntervalDays = (prefs[KEY_MIN_REPEAT_DAYS] ?: 7).coerceIn(1, 30),
                weeklyBudgetRials = prefs[KEY_WEEKLY_BUDGET_RIALS]?.takeIf { it > 0L },
                ratingScaleMax = if ((prefs[KEY_RATING_SCALE_MAX] ?: 5) == 10) 10 else 5,
                excludeDislikedInRecommendations = prefs[KEY_EXCLUDE_DISLIKED] ?: true
            )
            val updated = transform(current)
            prefs[KEY_RATING_WEIGHT] = updated.ratingWeight.coerceIn(0f, 1f)
            prefs[KEY_PRIORITY_WEIGHT] = updated.priorityWeight.coerceIn(0f, 1f)
            prefs[KEY_COST_WEIGHT] = updated.costWeight.coerceIn(0f, 1f)
            prefs[KEY_NOVELTY_WEIGHT] = updated.noveltyWeight.coerceIn(0f, 1f)
            prefs[KEY_HALL_WEIGHT] = updated.hallWeight.coerceIn(0f, 1f)
            prefs[KEY_REPEAT_PENALTY_WEIGHT] = updated.repeatPenaltyWeight.coerceIn(0f, 1f)
            prefs[KEY_MIN_REPEAT_DAYS] = updated.minRepeatIntervalDays.coerceIn(1, 30)
            if (updated.weeklyBudgetRials != null && updated.weeklyBudgetRials > 0L) {
                prefs[KEY_WEEKLY_BUDGET_RIALS] = updated.weeklyBudgetRials
            } else {
                prefs.remove(KEY_WEEKLY_BUDGET_RIALS)
            }
            prefs[KEY_RATING_SCALE_MAX] = if (updated.ratingScaleMax == 10) 10 else 5
            prefs[KEY_EXCLUDE_DISLIKED] = updated.excludeDislikedInRecommendations
        }
    }

    suspend fun resetToDefaults() {
        dataStore.edit { it.clear() }
    }

    companion object {
        private val KEY_RATING_WEIGHT = floatPreferencesKey("rating_weight")
        private val KEY_PRIORITY_WEIGHT = floatPreferencesKey("priority_weight")
        private val KEY_COST_WEIGHT = floatPreferencesKey("cost_weight")
        private val KEY_NOVELTY_WEIGHT = floatPreferencesKey("novelty_weight")
        private val KEY_HALL_WEIGHT = floatPreferencesKey("hall_weight")
        private val KEY_REPEAT_PENALTY_WEIGHT = floatPreferencesKey("repeat_penalty_weight")
        private val KEY_MIN_REPEAT_DAYS = intPreferencesKey("min_repeat_days")
        private val KEY_WEEKLY_BUDGET_RIALS = longPreferencesKey("weekly_budget_rials")
        private val KEY_RATING_SCALE_MAX = intPreferencesKey("rating_scale_max")
        private val KEY_EXCLUDE_DISLIKED = booleanPreferencesKey("exclude_disliked")
    }
}
