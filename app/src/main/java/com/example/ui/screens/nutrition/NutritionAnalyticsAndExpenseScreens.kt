package com.example.ui.screens.nutrition

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.nutrition.AnalyticsPeriod
import com.example.data.local.nutrition.DailySpendPoint
import com.example.data.local.nutrition.FoodFrequencyStat
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.model.MealType
import com.example.ui.theme.AmberSecondary
import com.example.ui.theme.StatusConsumedOrange
import com.example.ui.theme.TealPrimary
import com.example.ui.viewmodel.NutritionHubUiState

@Composable
fun HabitAnalyticsScreen(
    uiState: NutritionHubUiState,
    onSelectPeriod: (AnalyticsPeriod) -> Unit,
    onOpenFoodDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val summary = uiState.habitSummary

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("habit_analytics_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "habit_period_bar") {
            PeriodSelectorRow(selected = uiState.selectedPeriod, onSelect = onSelectPeriod)
        }

        if (summary == null) {
            item(key = "habit_empty") {
                AnalyticsEmptyCard("هنوز داده‌ای برای تحلیل عادت غذایی ثبت نشده است.")
            }
            return@LazyColumn
        }

        item(key = "habit_kpis") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricBox(
                        title = "کل وعده‌های مصرف‌شده",
                        value = "${summary.totalConsumedMeals}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        title = "تحقق رزروها",
                        value = summary.reservationFulfillmentPercent?.let { "$it%" } ?: "نامشخص",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricBox(
                        title = "شاخص تنوع غذایی",
                        value = "${summary.diversityIndexPercent}% (${summary.uniqueFoodsConsumedCount} غذا)",
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        title = "رزرو ولی مصرف‌نشده",
                        value = "${summary.reservedButNotConsumedCount}",
                        highlightColor = if (summary.reservedButNotConsumedCount > 0) StatusConsumedOrange else TealPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (summary.loggedWithoutReservationCount > 0) {
                    MetricBox(
                        title = "مصرف ثبت‌شده بدون رزرو قبلی",
                        value = "${summary.loggedWithoutReservationCount} وعده",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item(key = "meal_distribution_chart") {
            val entries = MealType.entries.map { it.titlePersian to (summary.mealDistribution[it] ?: 0) }
            val maxVal = entries.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("توزیع مصرف بر اساس وعده", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    val primaryBar = TealPrimary
                    val trackColor = MaterialTheme.colorScheme.surfaceVariant
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                    ) {
                        val barCount = entries.size.coerceAtLeast(1)
                        val slotWidth = size.width / barCount
                        val barWidth = (slotWidth * 0.45f).coerceAtMost(56.dp.toPx())
                        entries.forEachIndexed { idx, (_, count) ->
                            val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset(x, 0f),
                                size = Size(barWidth, size.height),
                                cornerRadius = CornerRadius(12f, 12f)
                            )
                            val ratio = count.toFloat() / maxVal.toFloat()
                            val barH = size.height * ratio
                            if (barH > 0f) {
                                drawRoundRect(
                                    color = primaryBar,
                                    topLeft = Offset(x, size.height - barH),
                                    size = Size(barWidth, barH),
                                    cornerRadius = CornerRadius(12f, 12f)
                                )
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        entries.forEach { (label, count) ->
                            Text("$label: $count", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }

        if (summary.mostConsumedFoods.isNotEmpty()) {
            item(key = "most_consumed_header") { SectionSmallTitle("پرمصرف‌ترین غذاها") }
            items(summary.mostConsumedFoods, key = { "most_${it.canonicalFoodId}" }) { stat ->
                FrequencyStatRow(stat = stat, onClick = { onOpenFoodDetail(stat.canonicalFoodId) })
            }
        }

        if (summary.highestRatedFoods.isNotEmpty()) {
            item(key = "highest_rated_header") { SectionSmallTitle("محبوب‌ترین بر اساس امتیاز شما") }
            items(summary.highestRatedFoods, key = { "high_${it.canonicalFoodId}" }) { stat ->
                FrequencyStatRow(stat = stat, onClick = { onOpenFoodDetail(stat.canonicalFoodId) })
            }
        }

        if (summary.untriedCatalogFoods.isNotEmpty()) {
            item(key = "untried_header") { SectionSmallTitle("غذاهای امتحان نشده در کاتالوگ") }
            items(summary.untriedCatalogFoods, key = { "untried_${it.canonicalFoodId}" }) { food ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenFoodDetail(food.canonicalFoodId) }
                ) {
                    Text(
                        text = food.displayName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ExpenseReportsScreen(
    uiState: NutritionHubUiState,
    onSelectPeriod: (AnalyticsPeriod) -> Unit,
    modifier: Modifier = Modifier
) {
    val summary = uiState.expenseSummary

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("expense_reports_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "expense_period_bar") {
            PeriodSelectorRow(selected = uiState.selectedPeriod, onSelect = onSelectPeriod)
        }

        if (summary == null) {
            item(key = "expense_empty") {
                AnalyticsEmptyCard("هنوز تراکنش مالی برای گزارش هزینه‌ها ثبت نشده است.")
            }
            return@LazyColumn
        }

        item(key = "expense_primary_kpis") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricBox(
                    title = "هزینه قطعی پرداخت‌شده (${summary.fromDateJalali} تا ${summary.toDateJalali})",
                    value = "${FoodNormalizationUtil.formatRials(summary.confirmedActualSpendRials)} (${FoodNormalizationUtil.formatTomanApprox(summary.confirmedActualSpendRials)})",
                    highlightColor = TealPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricBox(
                        title = "ارزش مصوب منوها",
                        value = FoodNormalizationUtil.formatRials(summary.announcedValueRials),
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        title = "میانگین هر وعده قیمت‌دار",
                        value = summary.averagePerPricedMealRials?.let { FoodNormalizationUtil.formatRials(it) } ?: "نامشخص",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (summary.unpricedTransactionsCount > 0) {
            item(key = "unpriced_warning") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("expense_unpriced_warning_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = AmberSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${summary.unpricedTransactionsCount} تراکنش بدون مبلغ کسر واقعی (مثال: از اسنپ‌شات قبلی) در هزینه قطعی لحاظ نشده است تا آمار مالی تحریف نشود.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }

        summary.weeklyBudgetRials?.let { budget ->
            if (budget > 0L) {
                item(key = "budget_progress") {
                    val progress = (summary.confirmedActualSpendRials.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("پیشرفت نسبت به بودجه هفتگی", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "${FoodNormalizationUtil.formatRials(summary.confirmedActualSpendRials)} / ${FoodNormalizationUtil.formatRials(budget)}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = if (summary.confirmedActualSpendRials > budget) StatusConsumedOrange else TealPrimary
                            )
                        }
                    }
                }
            }
        }

        if (summary.dailyPoints.isNotEmpty()) {
            item(key = "daily_spend_chart") {
                DailySpendBarChartCard(points = summary.dailyPoints)
            }
        }

        if (summary.breakdownByMeal.isNotEmpty()) {
            item(key = "breakdown_meal_header") { SectionSmallTitle("تفکیک بر اساس وعده") }
            items(summary.breakdownByMeal, key = { "meal_${it.mealType.name}" }) { item ->
                BreakdownRowCard(
                    title = "${item.mealType.titlePersian} (${item.itemCount} مورد)",
                    confirmedRials = item.confirmedSpendRials,
                    announcedRials = item.announcedValueRials,
                    unpricedCount = item.unpricedCount
                )
            }
        }

        if (summary.breakdownByHall.isNotEmpty()) {
            item(key = "breakdown_hall_header") { SectionSmallTitle("تفکیک بر اساس سلف") }
            items(summary.breakdownByHall, key = { "hall_${it.diningHall}" }) { item ->
                BreakdownRowCard(
                    title = "${item.diningHall} (${item.itemCount} مورد)",
                    confirmedRials = item.confirmedSpendRials,
                    announcedRials = item.announcedValueRials,
                    unpricedCount = item.unpricedCount
                )
            }
        }
    }
}

@Composable
private fun DailySpendBarChartCard(points: List<DailySpendPoint>) {
    val maxVal = points.maxOfOrNull { maxOf(it.confirmedSpendRials, it.announcedValueRials) }?.coerceAtLeast(1L) ?: 1L
    val shown = points.takeLast(7)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("نمودار روزانه هزینه (۷ روز آخر بازه)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            val confirmedColor = TealPrimary
            val announcedColor = AmberSecondary.copy(alpha = 0.45f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
            ) {
                val count = shown.size.coerceAtLeast(1)
                val slotWidth = size.width / count
                val barW = (slotWidth * 0.42f).coerceAtMost(36.dp.toPx())
                shown.forEachIndexed { idx, pt ->
                    val x = idx * slotWidth + (slotWidth - barW) / 2f
                    val annH = size.height * (pt.announcedValueRials.toFloat() / maxVal.toFloat())
                    if (annH > 0f) {
                        drawRoundRect(
                            color = announcedColor,
                            topLeft = Offset(x, size.height - annH),
                            size = Size(barW, annH),
                            cornerRadius = CornerRadius(10f, 10f)
                        )
                    }
                    val confH = size.height * (pt.confirmedSpendRials.toFloat() / maxVal.toFloat())
                    if (confH > 0f) {
                        drawRoundRect(
                            color = confirmedColor,
                            topLeft = Offset(x, size.height - confH),
                            size = Size(barW, confH),
                            cornerRadius = CornerRadius(10f, 10f)
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                shown.forEach { pt ->
                    Text(
                        text = pt.dateJalali.takeLast(5),
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodSelectorRow(selected: AnalyticsPeriod, onSelect: (AnalyticsPeriod) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AnalyticsPeriod.entries.forEach { period ->
            FilterChip(
                selected = selected == period,
                onClick = { onSelect(period) },
                label = { Text(period.titlePersian, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("period_chip_${period.name}")
            )
        }
    }
}

@Composable
private fun MetricBox(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    highlightColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = highlightColor)
        }
    }
}

@Composable
private fun FrequencyStatRow(stat: FoodFrequencyStat, onClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stat.displayName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                text = buildString {
                    append("${stat.count} بار")
                    stat.personalRating?.let { append(" • امتیاز $it") }
                },
                fontSize = 11.sp,
                color = TealPrimary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun BreakdownRowCard(
    title: String,
    confirmedRials: Long,
    announcedRials: Long,
    unpricedCount: Int
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (unpricedCount > 0) {
                    Text("$unpricedCount مورد بدون پرداختی قطعی", fontSize = 10.sp, color = AmberSecondary)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(FoodNormalizationUtil.formatRials(confirmedRials), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TealPrimary)
                Text("مصوب: ${FoodNormalizationUtil.formatRials(announcedRials)}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SectionSmallTitle(title: String) {
    Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun AnalyticsEmptyCard(message: String) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp)
        )
    }
}
