package com.example.ui.screens.dailysale

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ShoppingCartCheckout
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DailySaleFoodOption
import com.example.data.model.DailySaleMeal
import com.example.data.model.DailySaleRow
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.FoodBasketDateUtils
import com.example.data.parser.ReservationHtmlParser
import com.example.ui.components.PersianRtlLayout
import com.example.ui.theme.AmberSecondary
import com.example.ui.theme.AmberSecondaryContainer
import com.example.ui.theme.StatusLockedGrey
import com.example.ui.theme.StatusLockedGreyBg
import com.example.ui.theme.StatusReservedGreen
import com.example.ui.theme.StatusReservedGreenBg
import com.example.ui.theme.TealPrimary
import com.example.ui.theme.TealPrimaryContainer
import com.example.ui.theme.TealPrimaryDark
import com.example.ui.viewmodel.PendingDailySalePurchase
import java.util.Locale

@Composable
internal fun DailySaleMealCard(
    row: DailySaleRow,
    isBusy: Boolean,
    isExecutingPurchase: Boolean,
    onSelectSelf: (String) -> Unit,
    onSelectFood: (String) -> Unit,
    onSelectCount: (String) -> Unit,
    onRequestPurchase: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mealTag = row.meal.name.lowercase()
    val borderColor = when (row.status) {
        DailySaleRowStatus.OPEN -> TealPrimary
        DailySaleRowStatus.PURCHASED -> StatusReservedGreen
        DailySaleRowStatus.LOCKED -> MaterialTheme.colorScheme.outlineVariant
    }
    val containerColor = when (row.status) {
        DailySaleRowStatus.LOCKED -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surface
    }
    val badgeBg = when (row.status) {
        DailySaleRowStatus.OPEN -> TealPrimaryContainer
        DailySaleRowStatus.PURCHASED -> StatusReservedGreenBg
        DailySaleRowStatus.LOCKED -> StatusLockedGreyBg
    }
    val badgeFg = when (row.status) {
        DailySaleRowStatus.OPEN -> TealPrimaryDark
        DailySaleRowStatus.PURCHASED -> StatusReservedGreen
        DailySaleRowStatus.LOCKED -> StatusLockedGrey
    }
    val badgeLabel = when (row.status) {
        DailySaleRowStatus.OPEN -> "باز و آماده خرید"
        DailySaleRowStatus.PURCHASED -> row.statusTitle ?: "خریده‌شده (تحویل‌نشده)"
        DailySaleRowStatus.LOCKED -> row.statusTitle ?: "غیرفعال / خارج از بازه"
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(if (row.status == DailySaleRowStatus.OPEN) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("daily_meal_card_$mealTag")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = row.meal.titlePersian,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg,
                    modifier = Modifier.testTag("daily_status_badge_$mealTag")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = when (row.status) {
                                DailySaleRowStatus.PURCHASED -> Icons.Default.CheckCircle
                                DailySaleRowStatus.LOCKED -> Icons.Default.Lock
                                DailySaleRowStatus.OPEN -> Icons.Default.ShoppingCartCheckout
                            },
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg
                        )
                    }
                }
            }

            when (row.status) {
                DailySaleRowStatus.LOCKED -> {
                    val offeredFoods = row.foodOptions.filter { it.isValidFood }
                    if (offeredFoods.isEmpty()) {
                        Text(
                            text = "غذایی برای این وعده عرضه نشده یا در حال حاضر خارج از بازه زمانی مجاز است.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "سلف: ${row.selectedSelfName} • ${offeredFoods.size} غذا عرضه شده (در انتظار باز شدن بازه)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                DailySaleRowStatus.PURCHASED -> {
                    val selectedFood = row.selectedFoodOption
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StatusReservedGreenBg.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = selectedFood?.name ?: "-",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (selectedFood?.isHalfPortion == true) {
                                    HalfPortionBadge()
                                }
                            }
                            Text(
                                text = "سلف: ${row.selectedSelfName} • تعداد: ${row.selectedQuantityInt}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "مبلغ خرید: ${ReservationHtmlParser.formatRials(row.buyAmountRials)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = StatusReservedGreen,
                                modifier = Modifier.testTag("daily_purchased_amount_$mealTag")
                            )
                        }
                    }
                }

                DailySaleRowStatus.OPEN -> {
                    val validSelfs = row.selfOptions.filter { it.isValidSelf }
                    val validFoods = row.foodOptions.filter { it.isValidFood }
                    val selectedFood = row.selectedFoodOption

                    if (validSelfs.isNotEmpty()) {
                        SelfDropdownSelector(
                            selectedSelfName = row.selectedSelfName,
                            selfOptions = validSelfs,
                            enabled = !isBusy,
                            testTag = "daily_self_selector_$mealTag",
                            onSelect = onSelectSelf
                        )
                    }

                    if (validFoods.isNotEmpty()) {
                        FoodDropdownSelector(
                            selectedFood = selectedFood,
                            foodOptions = validFoods,
                            enabled = !isBusy,
                            testTag = "daily_food_selector_$mealTag",
                            onSelect = onSelectFood
                        )
                    } else {
                        Text(
                            text = "غذای قابل خریدی در فهرست این وعده یافت نشد.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CountDropdownOrChip(
                            selectedCount = row.selectedCount,
                            countOptions = row.countOptions,
                            enabled = !isBusy,
                            testTag = "daily_count_selector_$mealTag",
                            onSelect = onSelectCount
                        )

                        if (selectedFood != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (selectedFood.priceRials <= 0L) {
                                    FreeFoodBadge()
                                }
                                Text(
                                    text = "جمع: ${ReservationHtmlParser.formatRials(row.estimatedTotalRials)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TealPrimary
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onRequestPurchase,
                        enabled = !isBusy && selectedFood != null && selectedFood.isValidFood,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TealPrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("daily_buy_button_$mealTag")
                    ) {
                        if (isExecutingPurchase) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("در حال ثبت خرید...")
                        } else {
                            Icon(
                                imageVector = Icons.Default.ShoppingCartCheckout,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "خرید وعده (${ReservationHtmlParser.formatRials(row.estimatedTotalRials)})",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HalfPortionBadge() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.errorContainer
    ) {
        Text(
            text = "نیم‌پرس",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun FreeFoodBadge() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = TealPrimaryContainer
    ) {
        Text(
            text = "رایگان",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = TealPrimaryDark,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun SelfDropdownSelector(
    selectedSelfName: String,
    selfOptions: List<com.example.data.model.DailySaleSelfOption>,
    enabled: Boolean,
    testTag: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedCard(
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = enabled && selfOptions.size > 1) { expanded = true }
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "سلف",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = selectedSelfName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (selfOptions.size > 1) {
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "انتخاب سلف",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            selfOptions.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt.name) },
                    onClick = {
                        expanded = false
                        onSelect(opt.id)
                    }
                )
            }
        }
    }
}

@Composable
private fun FoodDropdownSelector(
    selectedFood: DailySaleFoodOption?,
    foodOptions: List<DailySaleFoodOption>,
    enabled: Boolean,
    testTag: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedCard(
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, TealPrimary.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = enabled) { expanded = true }
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "غذا (${foodOptions.size} گزینه)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = selectedFood?.name ?: "-",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (selectedFood?.isHalfPortion == true) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (selectedFood?.isHalfPortion == true) {
                            HalfPortionBadge()
                        }
                    }
                }
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = "انتخاب غذا",
                    tint = TealPrimary
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            foodOptions.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = option.name,
                                color = if (option.isHalfPortion) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                fontWeight = FontWeight.Medium
                            )
                            if (option.isHalfPortion) {
                                HalfPortionBadge()
                            }
                            Text(
                                text = ReservationHtmlParser.formatRials(option.priceRials),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = TealPrimary
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(option.id)
                    }
                )
            }
        }
    }
}

@Composable
private fun CountDropdownOrChip(
    selectedCount: String,
    countOptions: List<String>,
    enabled: Boolean,
    testTag: String,
    onSelect: (String) -> Unit
) {
    val validCounts = countOptions.filter { (it.toIntOrNull() ?: 0) > 0 }.ifEmpty { listOf(selectedCount) }
    var expanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier
                .heightIn(min = 40.dp)
                .clickable(enabled = enabled && validCounts.size > 1) { expanded = true }
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "تعداد: $selectedCount",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                if (validCounts.size > 1) {
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "تغییر تعداد",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            validCounts.forEach { countVal ->
                DropdownMenuItem(
                    text = { Text(countVal) },
                    onClick = {
                        expanded = false
                        onSelect(countVal)
                    }
                )
            }
        }
    }
}

@Composable
internal fun DailySalePurchaseConfirmDialog(
    pending: PendingDailySalePurchase,
    dateJalali: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val isProjectedNegative = pending.projectedCreditRials < 0L
    val isCurrentNegative = pending.currentCreditRials < 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.ShoppingCartCheckout,
                contentDescription = null,
                tint = TealPrimary
            )
        },
        title = {
            PersianRtlLayout {
                Text(
                    text = "تأیید خرید روزفروش (${pending.row.meal.titlePersian})",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            }
        },
        text = {
            PersianRtlLayout {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DialogDetailRow("تاریخ و وعده:", "$dateJalali • ${pending.row.meal.titlePersian}")
                            DialogDetailRow("سلف:", pending.selfName)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "غذا:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (pending.selectedFood.isHalfPortion) {
                                        HalfPortionBadge()
                                    }
                                    Text(
                                        text = pending.selectedFood.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            DialogDetailRow("تعداد:", "${pending.quantity}")
                            DialogDetailRow(
                                label = "مبلغ کل:",
                                value = ReservationHtmlParser.formatRials(pending.totalPriceRials),
                                valueColor = TealPrimary,
                                boldValue = true
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            DialogDetailRow(
                                label = "اعتبار فعلی:",
                                value = ReservationHtmlParser.formatCredit(pending.currentCreditRials),
                                valueColor = if (isCurrentNegative) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            )
                            DialogDetailRow(
                                label = "مانده پس از خرید:",
                                value = ReservationHtmlParser.formatCredit(pending.projectedCreditRials),
                                valueColor = if (isProjectedNegative) MaterialTheme.colorScheme.error else StatusReservedGreen,
                                boldValue = true
                            )
                        }
                    }

                    if (isProjectedNegative) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = AmberSecondaryContainer,
                            border = BorderStroke(1.dp, AmberSecondary.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("daily_dialog_debt_warning")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = AmberSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "پس از این خرید مانده اعتبار شما بدهکار خواهد شد. ثبت نهایی منوط به مجاز بودن سقف بدهی در سرور است.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmberSecondary
                                )
                            }
                        }
                    }

                    Text(
                        text = "خرید روزفروش فوری است و پس از ثبت از همین صفحه قابل لغو نیست.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TealPrimary,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("daily_dialog_confirm")
            ) {
                Text("تأیید و خرید نهایی", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("daily_dialog_cancel")
            ) {
                Text("انصراف")
            }
        }
    )
}

@Composable
private fun DialogDetailRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    boldValue: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (boldValue) FontWeight.Bold else FontWeight.Medium,
            color = valueColor
        )
    }
}

private val PERSIAN_MONTH_NAMES = listOf(
    "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
    "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
)
private val PERSIAN_WEEK_HEADERS = listOf("ش", "ی", "د", "س", "چ", "پ", "ج")

@Composable
internal fun DailySaleJalaliDatePickerDialog(
    initialDateJalali: String,
    todayJalali: String,
    onDateSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val seedParts = FoodBasketDateUtils.parseJalaliParts(initialDateJalali)
        ?: FoodBasketDateUtils.parseJalaliParts(todayJalali)
        ?: Triple(1405, 9, 15)

    var displayYear by remember { mutableIntStateOf(seedParts.first) }
    var displayMonth by remember { mutableIntStateOf(seedParts.second) }

    val monthLength = FoodBasketDateUtils.jalaliMonthLength(displayYear, displayMonth)
    val firstDayStr = String.format(Locale.US, "%04d/%02d/01", displayYear, displayMonth)
    val firstDayOffset = FoodBasketDateUtils.jalaliToDayOfWeekIndex(firstDayStr) ?: 0
    val selectedNormalized = FoodBasketDateUtils.normalizeJalaliDate(initialDateJalali)
    val todayNormalized = FoodBasketDateUtils.normalizeJalaliDate(todayJalali)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            PersianRtlLayout {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (displayMonth == 1) {
                                displayYear -= 1
                                displayMonth = 12
                            } else {
                                displayMonth -= 1
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("daily_calendar_prev_month")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "ماه قبل"
                        )
                    }
                    Text(
                        text = "${PERSIAN_MONTH_NAMES[displayMonth - 1]} $displayYear",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = {
                            if (displayMonth == 12) {
                                displayYear += 1
                                displayMonth = 1
                            } else {
                                displayMonth += 1
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("daily_calendar_next_month")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronLeft,
                            contentDescription = "ماه بعد"
                        )
                    }
                }
            }
        },
        text = {
            PersianRtlLayout {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        PERSIAN_WEEK_HEADERS.forEach { header ->
                            Text(
                                text = header,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    val totalCells = firstDayOffset + monthLength
                    val rowCount = (totalCells + 6) / 7
                    for (r in 0 until rowCount) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            for (c in 0 until 7) {
                                val cellIndex = r * 7 + c
                                val dayNum = cellIndex - firstDayOffset + 1
                                if (dayNum in 1..monthLength) {
                                    val candidate = String.format(
                                        Locale.US,
                                        "%04d/%02d/%02d",
                                        displayYear,
                                        displayMonth,
                                        dayNum
                                    )
                                    val isSelected = candidate == selectedNormalized
                                    val isToday = candidate == todayNormalized
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    isSelected -> TealPrimary
                                                    isToday -> TealPrimaryContainer
                                                    else -> Color.Transparent
                                                }
                                            )
                                            .clickable { onDateSelected(candidate) }
                                            .testTag("daily_calendar_day_$dayNum")
                                    ) {
                                        Text(
                                            text = dayNum.toString(),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                            color = when {
                                                isSelected -> Color.White
                                                isToday -> TealPrimaryDark
                                                else -> MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (todayNormalized.isNotBlank()) {
                TextButton(
                    onClick = { onDateSelected(todayNormalized) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("برو به امروز", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("بستن")
            }
        }
    )
}
