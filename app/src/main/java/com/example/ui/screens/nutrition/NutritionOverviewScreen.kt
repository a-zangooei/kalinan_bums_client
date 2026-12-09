package com.example.ui.screens.nutrition

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.PlannedMealPreview
import com.example.data.local.nutrition.RecommendedFoodCandidate
import com.example.ui.theme.AmberSecondary
import com.example.ui.theme.TealPrimary
import com.example.ui.viewmodel.NutritionHubUiState
import kotlin.math.roundToInt

@Composable
fun NutritionOverviewScreen(
    uiState: NutritionHubUiState,
    onOpenHistory: () -> Unit,
    onOpenPersonalList: () -> Unit,
    onOpenHabitAnalytics: () -> Unit,
    onOpenExpenseReports: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFoodDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showExcludedDisliked by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("nutrition_overview_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "today_snapshot_card") {
            TodaySnapshotHeaderCard(uiState = uiState, onOpenFoodDetail = onOpenFoodDetail)
        }

        item(key = "navigation_tiles") {
            NutritionNavigationGrid(
                onOpenHistory = onOpenHistory,
                onOpenPersonalList = onOpenPersonalList,
                onOpenHabitAnalytics = onOpenHabitAnalytics,
                onOpenExpenseReports = onOpenExpenseReports,
                onOpenSettings = onOpenSettings
            )
        }

        item(key = "expense_quick_kpi") {
            ExpenseQuickCard(uiState = uiState, onClick = onOpenExpenseReports)
        }

        item(key = "recommendations_header") {
            SectionTitleRow(
                icon = Icons.Default.AutoAwesome,
                title = "پیشنهادهای هوشمند وعده‌های پیش‌رو",
                subtitle = "فقط پیشنهادی • بدون رزرو خودکار"
            )
        }

        if (uiState.upcomingRecommendations.isEmpty()) {
            item(key = "recommendations_empty") {
                EmptyAdvisoryCard(
                    message = "هنوز وعده‌ای از منوهای آینده همگام‌سازی نشده است. پس از مشاهده برنامه هفتگی یا روزفروش، رتبه‌بندی هوشمند غذاها اینجا نمایش داده می‌شود."
                )
            }
        } else {
            items(
                items = uiState.upcomingRecommendations,
                key = { "rec_${it.dateJalali}_${it.mealType.name}_${it.canonicalFoodId}" }
            ) { candidate ->
                RecommendationCandidateCard(
                    candidate = candidate,
                    onClick = { onOpenFoodDetail(candidate.canonicalFoodId) }
                )
            }
        }

        if (uiState.excludedRecommendations.isNotEmpty()) {
            item(key = "excluded_toggle") {
                TextButton(
                    onClick = { showExcludedDisliked = !showExcludedDisliked },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("toggle_excluded_disliked_button")
                ) {
                    Icon(
                        imageVector = if (showExcludedDisliked) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (showExcludedDisliked) {
                            "پنهان کردن غذاهای نامطلوب حذف‌شده (${uiState.excludedRecommendations.size})"
                        } else {
                            "نمایش غذاهای نامطلوب حذف‌شده از پیشنهادها (${uiState.excludedRecommendations.size})"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                AnimatedVisibility(visible = showExcludedDisliked) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.excludedRecommendations.forEach { candidate ->
                            RecommendationCandidateCard(
                                candidate = candidate,
                                onClick = { onOpenFoodDetail(candidate.canonicalFoodId) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "weekly_plan_header") {
            SectionTitleRow(
                icon = Icons.Default.CalendarMonth,
                title = "پیش‌نمایش برنامه غذایی هفته",
                subtitle = "فقط پیشنهادی • بدون ثبت خودکار"
            )
        }

        if (uiState.weeklyPlanPreview.isEmpty()) {
            item(key = "weekly_plan_empty") {
                EmptyAdvisoryCard(
                    message = "برای پیش‌نمایش برنامه هفته، منوی هفته جاری یا آینده را یک‌بار همگام‌سازی کنید."
                )
            }
        } else {
            items(
                items = uiState.weeklyPlanPreview,
                key = { "plan_${it.dateJalali}_${it.mealType.name}" }
            ) { slot ->
                WeeklyPlanSlotCard(
                    slot = slot,
                    onClick = { onOpenFoodDetail(slot.recommended.canonicalFoodId) }
                )
            }
        }
    }
}

@Composable
private fun TodaySnapshotHeaderCard(
    uiState: NutritionHubUiState,
    onOpenFoodDetail: (Long) -> Unit
) {
    val snapshot = uiState.todaySnapshot
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "نمای تغذیه امروز",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = buildString {
                            append(snapshot?.dayNamePersian?.takeIf { it.isNotBlank() } ?: "")
                            if (isNotEmpty()) append(" • ")
                            append(uiState.todayDateJalali)
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (uiState.accountUsername.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Text(
                            text = snapshot?.studentDisplayName?.takeIf { it.isNotBlank() } ?: uiState.accountUsername,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (snapshot == null || snapshot.meals.all { it.foodName.isNullOrBlank() && it.reservationStatusLabel == null }) {
                Text(
                    text = "برای امروز هنوز وعده‌ای در پایگاه داده محلی ثبت نشده است.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                snapshot.meals.forEach { meal ->
                    val foodId = meal.canonicalFoodId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .then(
                                if (foodId != null) {
                                    Modifier.clickable { onOpenFoodDetail(foodId) }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 4.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${meal.titlePersian}: ${meal.foodName ?: "رزرو نشده"}",
                                fontSize = 13.sp,
                                fontWeight = if (meal.isReservedOrPurchased) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            meal.diningHall?.takeIf { it.isNotBlank() }?.let { hall ->
                                Text(
                                    text = hall,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        val badge = meal.consumptionStateLabel ?: meal.reservationStatusLabel ?: "نامشخص"
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (meal.isReservedOrPurchased) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = badge,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (meal.isReservedOrPurchased) TealPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NutritionNavigationGrid(
    onOpenHistory: () -> Unit,
    onOpenPersonalList: () -> Unit,
    onOpenHabitAnalytics: () -> Unit,
    onOpenExpenseReports: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NavTile(
                title = "تاریخچه و مصرف",
                subtitle = "ثبت مصرف واقعی و دستی",
                icon = Icons.Default.History,
                tag = "tile_nutrition_history",
                onClick = onOpenHistory,
                modifier = Modifier.weight(1f)
            )
            NavTile(
                title = "فهرست شخصی",
                subtitle = "امتیاز، تگ و اولویت غذا",
                icon = Icons.Default.Bookmark,
                tag = "tile_nutrition_personal_list",
                onClick = onOpenPersonalList,
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NavTile(
                title = "تحلیل عادت غذایی",
                subtitle = "تنوع، محبوب‌ها و آمار",
                icon = Icons.Default.Analytics,
                tag = "tile_nutrition_habit_analytics",
                onClick = onOpenHabitAnalytics,
                modifier = Modifier.weight(1f)
            )
            NavTile(
                title = "گزارش هزینه‌ها",
                subtitle = "پرداختی واقعی و بودجه",
                icon = Icons.Default.Payments,
                tag = "tile_nutrition_expenses",
                onClick = onOpenExpenseReports,
                modifier = Modifier.weight(1f)
            )
        }
        NavTile(
            title = "تنظیمات پیشنهاددهی و پشتیبان‌گیری JSON",
            subtitle = "وزن‌دهی امتیاز، بودجه هفتگی، خروجی/بازیابی و پاک‌سازی",
            icon = Icons.Default.Settings,
            tag = "tile_nutrition_settings",
            onClick = onOpenSettings,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun NavTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(14.dp))
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TealPrimary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ExpenseQuickCard(uiState: NutritionHubUiState, onClick: () -> Unit) {
    val exp = uiState.expenseSummary ?: return
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("overview_expense_summary_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "خلاصه هزینه (${exp.period.titlePersian})",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("پرداخت واقعی قطعی", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "${FoodNormalizationUtil.formatRials(exp.confirmedActualSpendRials)} (${FoodNormalizationUtil.formatTomanApprox(exp.confirmedActualSpendRials)})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TealPrimary
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("ارزش مصوب منوها", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = FoodNormalizationUtil.formatRials(exp.announcedValueRials),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (exp.unpricedTransactionsCount > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = AmberSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${exp.unpricedTransactionsCount} تراکنش بدون مبلغ پرداختی قطعی (در هزینه قطعی جمع نشده)",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecommendationCandidateCard(
    candidate: RecommendedFoodCandidate,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag("recommendation_card_${candidate.canonicalFoodId}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = candidate.displayName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${candidate.mealType.titlePersian} • ${candidate.dateJalali} • ${candidate.diningHall} • ${FoodNormalizationUtil.formatRials(candidate.announcedPriceRials)}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (candidate.excludedReason == null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "امتیاز ${candidate.score.roundToInt()}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (candidate.excludedReason != null) {
                Text(
                    text = candidate.excludedReason,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (candidate.isUnrated) {
                        ReasonPill(text = "بدون امتیاز قبلی", highlighted = false)
                    } else if (candidate.personalRating != null) {
                        ReasonPill(
                            text = "امتیاز شما: ${candidate.personalRating}/${candidate.ratingScaleMax}",
                            highlighted = true
                        )
                    }
                    candidate.reasons.filter { it != "بدون امتیاز قبلی" }.forEach { reason ->
                        ReasonPill(text = reason, highlighted = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyPlanSlotCard(slot: PlannedMealPreview, onClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${slot.dayNamePersian} (${slot.dateJalali}) • ${slot.mealType.titlePersian}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = slot.recommended.displayName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${slot.recommended.diningHall} • ${FoodNormalizationUtil.formatRials(slot.recommended.announcedPriceRials)}" +
                        if (slot.alternativeCount > 0) " • ${slot.alternativeCount} گزینه دیگر" else "",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = "${slot.recommended.score.roundToInt()}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ReasonPill(text: String, highlighted: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            color = if (highlighted) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun SectionTitleRow(icon: ImageVector, title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(imageVector = icon, contentDescription = null, tint = TealPrimary, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Text(text = subtitle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyAdvisoryCard(message: String) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
            lineHeight = 19.sp
        )
    }
}
