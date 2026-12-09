package com.example.widget

import android.content.Context
import android.content.Intent
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.example.MainActivity
import com.example.data.local.UserPreferences
import com.example.data.local.nutrition.CullinanDatabase
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.RoomNutritionRepository
import com.example.data.local.nutrition.TodayMealSummaryItem
import com.example.data.local.nutrition.TodayWidgetSnapshot
import com.example.data.model.FoodBasketDateUtils
import com.example.ui.theme.AmberSecondary
import com.example.ui.theme.AmberSecondaryContainer
import com.example.ui.theme.BackgroundLight
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.SurfaceLight
import com.example.ui.theme.SurfaceVariantLight
import com.example.ui.theme.TealOnPrimaryContainer
import com.example.ui.theme.TealPrimary
import com.example.ui.theme.TealPrimaryContainer

private val WidgetLightColors = lightColorScheme(
    primary = TealPrimary,
    onPrimary = Color.White,
    primaryContainer = TealPrimaryContainer,
    onPrimaryContainer = TealOnPrimaryContainer,
    secondary = AmberSecondary,
    secondaryContainer = AmberSecondaryContainer,
    background = BackgroundLight,
    surface = SurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onBackground = Color(0xFF1A1C1E),
    onSurface = Color(0xFF1A1C1E),
    onSurfaceVariant = Color(0xFF546E7A)
)

private val WidgetDarkColors = darkColorScheme(
    primary = Color(0xFF80CBC4),
    onPrimary = Color(0xFF003730),
    primaryContainer = Color(0xFF004D40),
    onPrimaryContainer = Color(0xFFA7FFEB),
    secondary = Color(0xFFFFB74D),
    background = DarkBackground,
    surface = DarkSurface,
    surfaceVariant = DarkSurfaceVariant,
    onBackground = Color(0xFFEDE0D4),
    onSurface = Color(0xFFEDE0D4),
    onSurfaceVariant = Color(0xFFB0BEC5)
)

private val CullinanWidgetColors = ColorProviders(
    light = WidgetLightColors,
    dark = WidgetDarkColors
)

class TodayMealsWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = loadTodayWidgetSnapshot(context)
        provideContent {
            GlanceTheme(colors = CullinanWidgetColors) {
                TodayMealsWidgetContent(snapshot = snapshot)
            }
        }
    }

    companion object {
        const val EXTRA_WIDGET_OPEN_TAB = "extra_widget_open_tab"
        const val EXTRA_WIDGET_TARGET_DATE = "extra_widget_target_date"
        const val TARGET_TAB_RESERVATION = "reservation"
        const val TARGET_TAB_NUTRITION = "nutrition"

        suspend fun loadTodayWidgetSnapshot(
            context: Context,
            database: CullinanDatabase = CullinanDatabase.getInstance(context),
            userPreferences: UserPreferences = UserPreferences(context),
            todayJalali: String = FoodBasketDateUtils.currentTehranJalaliDate()
        ): TodayWidgetSnapshot? {
            val repo = RoomNutritionRepository(database)
            val profiles = repo.getAllProfiles()
            if (profiles.isEmpty()) return null

            val preferredUser = FoodNormalizationUtil.normalizeAccountUsername(
                userPreferences.lastActiveNutritionUsername
            )
            val targetUsername = profiles
                .firstOrNull { it.accountUsername == preferredUser }
                ?.accountUsername
                ?: profiles.first().accountUsername

            return repo.getTodayWidgetSnapshot(
                accountUsername = targetUsername,
                todayDateJalali = todayJalali,
                isLocalStudentOnly = userPreferences.isLocalStudentOnly
            )
        }
    }
}

@Composable
private fun TodayMealsWidgetContent(snapshot: TodayWidgetSnapshot?) {
    val context = LocalContext.current
    val todayDate = snapshot?.todayDateJalali ?: FoodBasketDateUtils.currentTehranJalaliDate()
    val dayTitle = snapshot?.dayNamePersian?.takeIf { it.isNotBlank() }
        ?: FoodBasketDateUtils.persianDayName(todayDate)

    val openReservationAction = buildOpenAppAction(
        context = context,
        targetTab = TodayMealsWidget.TARGET_TAB_RESERVATION,
        targetDateJalali = todayDate
    )
    val openNutritionAction = buildOpenAppAction(
        context = context,
        targetTab = TodayMealsWidget.TARGET_TAB_NUTRITION,
        targetDateJalali = todayDate
    )

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(16.dp)
            .padding(12.dp)
            .clickable(openReservationAction),
        horizontalAlignment = Alignment.End
    ) {
        // Header Row
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .background(GlanceTheme.colors.primaryContainer)
                    .cornerRadius(8.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .clickable(openNutritionAction)
            ) {
                Text(
                    text = "دستیار تغذیه",
                    style = TextStyle(
                        color = GlanceTheme.colors.onPrimaryContainer,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }

            Spacer(modifier = GlanceModifier.defaultWeight())

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (dayTitle.isNotBlank()) "غذای امروز • $dayTitle" else "غذای امروز",
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End
                    )
                )
                Text(
                    text = buildString {
                        append(todayDate)
                        val name = snapshot?.studentDisplayName?.takeIf { it.isNotBlank() }
                        if (name != null) {
                            append(" • ")
                            append(name)
                        }
                    },
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 10.sp,
                        textAlign = TextAlign.End
                    )
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        if (snapshot == null || !snapshot.hasCachedTodayMenu) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .background(GlanceTheme.colors.surfaceVariant)
                    .cornerRadius(12.dp)
                    .padding(12.dp)
                    .clickable(openReservationAction),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "منوی امروز همگام‌سازی نشده است",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    )
                    Spacer(modifier = GlanceModifier.height(4.dp))
                    Text(
                        text = "برای مشاهده یا دریافت برنامه غذایی لمس کنید",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 10.sp,
                            textAlign = TextAlign.Center
                        )
                    )
                }
            }
        } else {
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight(),
                verticalAlignment = Alignment.Top
            ) {
                snapshot.meals.forEachIndexed { index, meal ->
                    MealSummaryWidgetRow(
                        meal = meal,
                        onClick = openReservationAction
                    )
                    if (index < snapshot.meals.lastIndex) {
                        Spacer(modifier = GlanceModifier.height(5.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun MealSummaryWidgetRow(
    meal: TodayMealSummaryItem,
    onClick: Action
) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(GlanceTheme.colors.surfaceVariant)
            .cornerRadius(10.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clickable(onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val statusText = when {
            meal.consumptionStateLabel != null -> meal.consumptionStateLabel
            meal.reservationStatusLabel != null -> meal.reservationStatusLabel
            else -> "ثبت‌نشده"
        }
        val badgeBg = if (meal.isReservedOrPurchased) {
            GlanceTheme.colors.primaryContainer
        } else {
            GlanceTheme.colors.surface
        }
        val badgeText = if (meal.isReservedOrPurchased) {
            GlanceTheme.colors.onPrimaryContainer
        } else {
            GlanceTheme.colors.onSurfaceVariant
        }

        Box(
            modifier = GlanceModifier
                .background(badgeBg)
                .cornerRadius(6.dp)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = statusText,
                style = TextStyle(
                    color = badgeText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            )
        }

        Spacer(modifier = GlanceModifier.width(8.dp))

        Column(
            modifier = GlanceModifier.defaultWeight(),
            horizontalAlignment = Alignment.End
        ) {
            val foodLabel = meal.foodName?.takeIf { it.isNotBlank() } ?: "رزرو نشده"
            Text(
                text = "${meal.titlePersian}: $foodLabel",
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 11.sp,
                    fontWeight = if (meal.isReservedOrPurchased) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.End
                ),
                maxLines = 1
            )
            val metaParts = buildList {
                meal.diningHall?.takeIf { it.isNotBlank() }?.let { add(it) }
                val effectivePrice = meal.actualPaidRials ?: meal.announcedPriceRials
                if (effectivePrice != null) {
                    add(FoodNormalizationUtil.formatRials(effectivePrice))
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" • "),
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 9.sp,
                        textAlign = TextAlign.End
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

private fun buildOpenAppAction(
    context: Context,
    targetTab: String,
    targetDateJalali: String
): Action {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(TodayMealsWidget.EXTRA_WIDGET_OPEN_TAB, targetTab)
        putExtra(TodayMealsWidget.EXTRA_WIDGET_TARGET_DATE, targetDateJalali)
    }
    return actionStartActivity(intent)
}
