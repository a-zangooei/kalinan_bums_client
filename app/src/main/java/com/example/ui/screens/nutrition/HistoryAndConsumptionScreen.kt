package com.example.ui.screens.nutrition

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.HistoryMealEntry
import com.example.data.model.MealType
import com.example.ui.theme.StatusConsumedOrange
import com.example.ui.theme.StatusReservedGreen
import com.example.ui.theme.TealPrimary
import com.example.ui.viewmodel.NutritionHubUiState

private enum class HistoryStatusFilter(val titlePersian: String) {
    ALL("همه"),
    RESERVED_OR_PURCHASED("رزرو / روزفروش"),
    CONSUMED("مصرف‌شده"),
    NOT_CONSUMED("مصرف‌نشده"),
    MANUAL("ثبت دستی")
}

@Composable
fun HistoryAndConsumptionScreen(
    uiState: NutritionHubUiState,
    onMarkConsumed: (HistoryMealEntry, Boolean, Int?, String?) -> Unit,
    onLogManualFood: (foodName: String, dateJalali: String, mealType: MealType, rating: Int?, note: String?) -> Unit,
    onDeleteConsumptionLog: (Long) -> Unit,
    onOpenFoodDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(HistoryStatusFilter.ALL) }
    var showManualDialog by remember { mutableStateOf(false) }
    var entryToEditExperience by remember { mutableStateOf<HistoryMealEntry?>(null) }

    val filteredEntries = remember(uiState.historyEntries, selectedFilter) {
        when (selectedFilter) {
            HistoryStatusFilter.ALL -> uiState.historyEntries
            HistoryStatusFilter.RESERVED_OR_PURCHASED -> uiState.historyEntries.filter { it.transaction != null }
            HistoryStatusFilter.CONSUMED -> uiState.historyEntries.filter {
                it.consumptionLogs.any { log -> log.wasConsumed }
            }
            HistoryStatusFilter.NOT_CONSUMED -> uiState.historyEntries.filter {
                it.consumptionLogs.any { log -> !log.wasConsumed }
            }
            HistoryStatusFilter.MANUAL -> uiState.historyEntries.filter { it.transaction == null }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("nutrition_history_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "history_actions_bar") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { showManualDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TealPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("add_manual_consumption_button")
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("ثبت مصرف بدون رزرو", fontWeight = FontWeight.Bold)
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HistoryStatusFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.titlePersian, fontSize = 11.sp) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        if (filteredEntries.isEmpty()) {
            item(key = "history_empty") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "هنوز سابقه‌ای مطابق این فیلتر ثبت نشده است.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(
                items = filteredEntries,
                key = { entry ->
                    entry.transaction?.transactionId?.let { "tx_$it" }
                        ?: "manual_${entry.consumptionLogs.firstOrNull()?.consumptionId ?: entry.hashCode()}"
                }
            ) { entry ->
                HistoryEntryCard(
                    entry = entry,
                    onFoodClick = { onOpenFoodDetail(entry.canonicalFoodId) },
                    onMarkConsumed = { consumed -> onMarkConsumed(entry, consumed, null, null) },
                    onEditExperience = { entryToEditExperience = entry },
                    onDeleteManual = entry.takeIf { it.transaction == null }
                        ?.consumptionLogs?.firstOrNull()?.consumptionId?.let { logId ->
                            { onDeleteConsumptionLog(logId) }
                        }
                )
            }
        }
    }

    if (showManualDialog) {
        ManualConsumptionDialog(
            defaultDateJalali = uiState.todayDateJalali,
            ratingScaleMax = uiState.recommenderSettings.ratingScaleMax,
            onDismiss = { showManualDialog = false },
            onSave = { name, date, meal, rating, note ->
                showManualDialog = false
                onLogManualFood(name, date, meal, rating, note)
            }
        )
    }

    entryToEditExperience?.let { entry ->
        ExperienceEditDialog(
            entry = entry,
            ratingScaleMax = uiState.recommenderSettings.ratingScaleMax,
            onDismiss = { entryToEditExperience = null },
            onSave = { wasConsumed, rating, note ->
                entryToEditExperience = null
                onMarkConsumed(entry, wasConsumed, rating, note)
            }
        )
    }
}

@Composable
private fun HistoryEntryCard(
    entry: HistoryMealEntry,
    onFoodClick: () -> Unit,
    onMarkConsumed: (Boolean) -> Unit,
    onEditExperience: () -> Unit,
    onDeleteManual: (() -> Unit)?
) {
    val latestLog = entry.consumptionLogs.maxByOrNull { it.loggedAtMs }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_entry_card_${entry.canonicalFoodId}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.foodDisplayName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable(onClick = onFoodClick)
                    )
                    Text(
                        text = "${FoodNormalizationUtil.mealTypeTitlePersian(entry.mealType)} • ${entry.dateJalali} • ${entry.diningHall}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onDeleteManual != null) {
                    IconButton(
                        onClick = onDeleteManual,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "حذف رکورد مصرف",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "رزرو: ${entry.reservationStatusLabel}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = when (latestLog?.wasConsumed) {
                        true -> StatusReservedGreen.copy(alpha = 0.14f)
                        false -> StatusConsumedOrange.copy(alpha = 0.14f)
                        null -> MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = "مصرف: ${entry.consumptionStatusLabel}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = when (latestLog?.wasConsumed) {
                            true -> StatusReservedGreen
                            false -> StatusConsumedOrange
                            null -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            entry.transaction?.let { tx ->
                val priceLabel = if (tx.actualPaidRials != null) {
                    "پرداختی قطعی: ${FoodNormalizationUtil.formatRials(tx.actualPaidRials)}"
                } else {
                    "قیمت مصوب: ${FoodNormalizationUtil.formatRials(tx.announcedPriceRials)} (پرداختی ثبت‌نشده)"
                }
                Text(
                    text = priceLabel,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            latestLog?.let { log ->
                val expText = buildString {
                    log.experienceRating?.let { append("امتیاز تجربه: $it") }
                    log.note?.takeIf { it.isNotBlank() }?.let {
                        if (isNotEmpty()) append(" • ")
                        append("یادداشت: $it")
                    }
                }
                if (expText.isNotBlank()) {
                    Text(text = expText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onMarkConsumed(true) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("mark_consumed_button_${entry.canonicalFoodId}"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("مصرف شد", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = { onMarkConsumed(false) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("mark_not_consumed_button_${entry.canonicalFoodId}"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(imageVector = Icons.Default.RemoveCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("مصرف نشد", fontSize = 11.sp)
                }
                IconButton(
                    onClick = onEditExperience,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(imageVector = Icons.Default.Edit, contentDescription = "ثبت تجربه و یادداشت")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualConsumptionDialog(
    defaultDateJalali: String,
    ratingScaleMax: Int,
    onDismiss: () -> Unit,
    onSave: (foodName: String, dateJalali: String, mealType: MealType, rating: Int?, note: String?) -> Unit
) {
    var foodName by remember { mutableStateOf("") }
    var dateJalali by remember { mutableStateOf(defaultDateJalali) }
    var mealType by remember { mutableStateOf(MealType.LUNCH) }
    var selectedRating by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ثبت مصرف بدون رزرو", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = foodName,
                    onValueChange = { foodName = it },
                    label = { Text("نام غذا") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_food_name_input")
                )
                OutlinedTextField(
                    value = dateJalali,
                    onValueChange = { dateJalali = it },
                    label = { Text("تاریخ جلالی (مثال: 1405/08/16)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_food_date_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealType.entries.forEach { meal ->
                        FilterChip(
                            selected = mealType == meal,
                            onClick = { mealType = meal },
                            label = { Text(meal.titlePersian, fontSize = 11.sp) }
                        )
                    }
                }
                Text("امتیاز تجربه (اختیاری)", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..ratingScaleMax).forEach { score ->
                        FilterChip(
                            selected = selectedRating == score,
                            onClick = {
                                selectedRating = if (selectedRating == score) null else score
                            },
                            label = { Text("$score", fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("یادداشت کوتاه (اختیاری)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(foodName, dateJalali, mealType, selectedRating, note.takeIf { it.isNotBlank() }) },
                enabled = foodName.isNotBlank() && dateJalali.isNotBlank(),
                modifier = Modifier.testTag("manual_consumption_save_button")
            ) {
                Text("ذخیره")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExperienceEditDialog(
    entry: HistoryMealEntry,
    ratingScaleMax: Int,
    onDismiss: () -> Unit,
    onSave: (wasConsumed: Boolean, rating: Int?, note: String?) -> Unit
) {
    val latest = entry.consumptionLogs.maxByOrNull { it.loggedAtMs }
    var wasConsumed by remember { mutableStateOf(latest?.wasConsumed ?: true) }
    var rating by remember { mutableStateOf(latest?.experienceRating) }
    var note by remember { mutableStateOf(latest?.note.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ثبت تجربه برای ${entry.foodDisplayName}", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = wasConsumed,
                        onClick = { wasConsumed = true },
                        label = { Text("مصرف شد") }
                    )
                    FilterChip(
                        selected = !wasConsumed,
                        onClick = { wasConsumed = false },
                        label = { Text("مصرف نشد") }
                    )
                }
                Text("امتیاز این وعده (۱ تا $ratingScaleMax)", fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..ratingScaleMax).forEach { value ->
                        FilterChip(
                            selected = rating == value,
                            onClick = { rating = if (rating == value) null else value },
                            label = { Text("$value", fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("یادداشت") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(wasConsumed, rating, note.takeIf { it.isNotBlank() }) }) {
                Text("ثبت")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
