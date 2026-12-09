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
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.nutrition.CanonicalFoodProfile
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.MenuOfferingWithFood
import com.example.data.local.nutrition.NutritionSchemaConstants
import com.example.ui.theme.TealPrimary
import com.example.ui.viewmodel.NutritionHubUiState
import java.util.Locale

private enum class FoodListSortOption(val titlePersian: String) {
    PRIORITY("اولویت شخصی"),
    RATING("بالاترین امتیاز"),
    CONSUMED_COUNT("پرمصرف‌ترین"),
    PRICE_LOW("ارزان‌ترین")
}

@Composable
fun PersonalFoodListScreen(
    uiState: NutritionHubUiState,
    onTogglePersonalList: (Long, Boolean) -> Unit,
    onOpenFoodDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var onlyPersonalList by remember { mutableStateOf(false) }
    var selectedTagName by remember { mutableStateOf<String?>(null) }
    var sortOption by remember { mutableStateOf(FoodListSortOption.PRIORITY) }

    val filteredFoods = remember(uiState.foodProfiles, searchQuery, onlyPersonalList, selectedTagName, sortOption) {
        val normQuery = FoodNormalizationUtil.normalizeFoodText(searchQuery)
        uiState.foodProfiles
            .filter { profile ->
                (!onlyPersonalList || profile.preference?.isInPersonalList == true) &&
                    (selectedTagName == null || profile.tags.any { it.name == selectedTagName }) &&
                    (normQuery.isBlank() || FoodNormalizationUtil.normalizeFoodText(profile.food.displayName).contains(normQuery, ignoreCase = true))
            }
            .sortedWith(
                when (sortOption) {
                    FoodListSortOption.PRIORITY -> compareByDescending<CanonicalFoodProfile> {
                        it.preference?.isInPersonalList == true
                    }.thenByDescending { it.preference?.priorityRank ?: 0 }
                        .thenByDescending { it.preference?.personalRating ?: 0 }
                    FoodListSortOption.RATING -> compareByDescending<CanonicalFoodProfile> {
                        it.preference?.personalRating ?: -1
                    }.thenByDescending { it.totalConsumedCount }
                    FoodListSortOption.CONSUMED_COUNT -> compareByDescending { it.totalConsumedCount }
                    FoodListSortOption.PRICE_LOW -> compareBy { it.latestAnnouncedPriceRials ?: Long.MAX_VALUE }
                }
            )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("personal_food_list_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "search_and_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    label = { Text("جستجو در غذاهای شناخته‌شده") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("personal_list_search_input")
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = onlyPersonalList,
                            onClick = { onlyPersonalList = !onlyPersonalList },
                            label = { Text("فقط فهرست شخصی", fontSize = 11.sp) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("personal_list_only_chip")
                        )
                    }
                    items(FoodListSortOption.entries) { option ->
                        FilterChip(
                            selected = sortOption == option,
                            onClick = { sortOption = option },
                            label = { Text(option.titlePersian, fontSize = 11.sp) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                if (uiState.tags.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(uiState.tags, key = { it.tagId }) { tag ->
                            val selected = selectedTagName == tag.name
                            FilterChip(
                                selected = selected,
                                onClick = { selectedTagName = if (selected) null else tag.name },
                                label = { Text(tag.name, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }

        if (filteredFoods.isEmpty()) {
            item(key = "personal_list_empty") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "غذایی مطابق جستجو یا فیلتر فعلی یافت نشد.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(filteredFoods, key = { it.food.canonicalFoodId }) { profile ->
                FoodProfileCard(
                    profile = profile,
                    ratingScaleMax = uiState.recommenderSettings.ratingScaleMax,
                    onTogglePersonalList = { nextState ->
                        onTogglePersonalList(profile.food.canonicalFoodId, nextState)
                    },
                    onClick = { onOpenFoodDetail(profile.food.canonicalFoodId) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodProfileCard(
    profile: CanonicalFoodProfile,
    ratingScaleMax: Int,
    onTogglePersonalList: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    val inList = profile.preference?.isInPersonalList == true
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("food_profile_card_${profile.food.canonicalFoodId}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = profile.food.displayName, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    val meta = buildString {
                        append("مصرف: ${profile.totalConsumedCount}")
                        profile.latestAnnouncedPriceRials?.let {
                            append(" • آخرین قیمت: ${FoodNormalizationUtil.formatRials(it)}")
                        }
                    }
                    Text(text = meta, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(
                    onClick = { onTogglePersonalList(!inList) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_personal_list_${profile.food.canonicalFoodId}")
                ) {
                    Icon(
                        imageVector = if (inList) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = if (inList) "حذف از فهرست شخصی" else "افزودن به فهرست شخصی",
                        tint = if (inList) TealPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val rating = profile.preference?.personalRating
                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        text = if (rating != null) "امتیاز: $rating/${profile.preference.ratingScaleMax}" else "بدون امتیاز",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                val sentimentTitle = when (profile.preference?.sentiment) {
                    NutritionSchemaConstants.SENTIMENT_FAVORITE -> "محبوب"
                    NutritionSchemaConstants.SENTIMENT_DISLIKED -> "نامطلوب"
                    else -> "معمولی"
                }
                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        text = "$sentimentTitle • اولویت ${profile.preference?.priorityRank ?: 3}",
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                profile.tags.forEach { tag ->
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(
                            text = tag.name,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoodDetailScreen(
    profile: CanonicalFoodProfile?,
    offeringHistory: List<MenuOfferingWithFood>,
    uiState: NutritionHubUiState,
    onSavePreference: (
        canonicalFoodId: Long,
        personalRating: Int?,
        ratingScaleMax: Int,
        sentiment: String,
        isInPersonalList: Boolean,
        priorityRank: Int,
        customCategory: String?,
        personalNote: String?,
        selectedTagNames: List<String>
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    if (profile == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("اطلاعات این غذا یافت نشد.", fontSize = 14.sp)
        }
        return
    }

    val scaleMax = uiState.recommenderSettings.ratingScaleMax
    var selectedRating by remember(profile.food.canonicalFoodId, scaleMax) {
        mutableStateOf(profile.preference?.personalRating?.coerceIn(1, scaleMax))
    }
    var sentiment by remember(profile.food.canonicalFoodId) {
        mutableStateOf(profile.preference?.sentiment ?: NutritionSchemaConstants.SENTIMENT_NEUTRAL)
    }
    var inPersonalList by remember(profile.food.canonicalFoodId) {
        mutableStateOf(profile.preference?.isInPersonalList ?: false)
    }
    var priorityRank by remember(profile.food.canonicalFoodId) {
        mutableIntStateOf(profile.preference?.priorityRank ?: 3)
    }
    var customCategory by remember(profile.food.canonicalFoodId) {
        mutableStateOf(profile.preference?.customCategory.orEmpty())
    }
    var personalNote by remember(profile.food.canonicalFoodId) {
        mutableStateOf(profile.preference?.personalNote.orEmpty())
    }
    var selectedTags by remember(profile.food.canonicalFoodId) {
        mutableStateOf(profile.tags.map { it.name })
    }
    var newTagInput by remember { mutableStateOf("") }

    val availableTagNames = remember(uiState.tags, selectedTags) {
        (uiState.tags.map { it.name } + selectedTags).distinct()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("food_detail_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "detail_stats") {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = profile.food.displayName, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "تعداد مصرف واقعی: ${profile.totalConsumedCount} • رزرو/خرید ثبت‌شده: ${profile.totalReservedOrPurchasedCount}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val repeatText = profile.averageRepeatIntervalDays?.let {
                        String.format(Locale.US, "%.1f روز", it)
                    } ?: "داده کافی نیست"
                    Text(
                        text = "میانگین فاصله تکرار: $repeatText • روند رضایت: ${profile.tasteDrift.titlePersian}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (profile.knownDiningHalls.isNotEmpty()) {
                        Text(
                            text = "سلف‌های ارائه‌دهنده: ${profile.knownDiningHalls.joinToString("، ")}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item(key = "preference_editor") {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("امتیاز شخصی (۱ تا $scaleMax)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        if (selectedRating != null) {
                            TextButton(onClick = { selectedRating = null }) { Text("حذف امتیاز") }
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..scaleMax).forEach { value ->
                            FilterChip(
                                selected = selectedRating == value,
                                onClick = { selectedRating = value },
                                label = { Text("$value") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Text("احساس نسبت به غذا", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            NutritionSchemaConstants.SENTIMENT_FAVORITE to "محبوب",
                            NutritionSchemaConstants.SENTIMENT_NEUTRAL to "معمولی",
                            NutritionSchemaConstants.SENTIMENT_DISLIKED to "نامطلوب"
                        ).forEach { (code, label) ->
                            FilterChip(
                                selected = sentiment == code,
                                onClick = { sentiment = code },
                                label = { Text(label, fontSize = 12.sp) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("نگهداری در فهرست غذایی شخصی", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Switch(checked = inPersonalList, onCheckedChange = { inPersonalList = it })
                    }

                    Text("اولویت پیشنهادی (۱ کم تا ۵ زیاد)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..5).forEach { rank ->
                            FilterChip(
                                selected = priorityRank == rank,
                                onClick = { priorityRank = rank },
                                label = { Text("$rank") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Text("برچسب‌ها (تگ‌ها)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableTagNames.forEach { tagName ->
                            val isSelected = tagName in selectedTags
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedTags = if (isSelected) selectedTags - tagName else selectedTags + tagName
                                },
                                label = { Text(tagName, fontSize = 11.sp) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newTagInput,
                            onValueChange = { newTagInput = it },
                            label = { Text("تگ جدید") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val cleaned = newTagInput.trim()
                                if (cleaned.isNotBlank() && cleaned !in selectedTags) {
                                    selectedTags = selectedTags + cleaned
                                }
                                newTagInput = ""
                            },
                            enabled = newTagInput.isNotBlank(),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("افزودن")
                        }
                    }

                    OutlinedTextField(
                        value = customCategory,
                        onValueChange = { customCategory = it },
                        label = { Text("دسته‌بندی دلخواه (اختیاری)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = personalNote,
                        onValueChange = { personalNote = it },
                        label = { Text("یادداشت شخصی درباره این غذا") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            onSavePreference(
                                profile.food.canonicalFoodId,
                                selectedRating,
                                scaleMax,
                                sentiment,
                                inPersonalList,
                                priorityRank,
                                customCategory,
                                personalNote,
                                selectedTags
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TealPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("save_food_preference_button")
                    ) {
                        Text("ذخیره ترجیحات غذا", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item(key = "offerings_history_header") {
            Text(
                text = "سوابق ارائه در برنامه و روزفروش (${offeringHistory.size})",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }

        items(offeringHistory, key = { it.offering.offeringId }) { item ->
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "${item.offering.dateJalali} • ${FoodNormalizationUtil.mealTypeTitlePersian(item.offering.mealType)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${item.offering.diningHallName} (${item.offering.sourceType})",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = FoodNormalizationUtil.formatRials(item.offering.announcedPriceRials),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TealPrimary
                    )
                }
            }
        }
    }
}
