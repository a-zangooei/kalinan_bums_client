package com.example.ui.screens.nutrition

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MealType
import com.example.data.model.UserSession
import com.example.data.model.WeekNavigationDirection
import com.example.ui.components.PersianRtlLayout
import com.example.ui.screens.MenuScreenContent
import com.example.ui.screens.buildFlattenedMenuList
import com.example.ui.theme.TealPrimary
import com.example.ui.viewmodel.OfflineMenuUiState
import kotlinx.coroutines.launch

private const val OFFLINE_READONLY_MESSAGE = "در حالت آفلاین امکان ثبت یا تغییر رزرو وجود ندارد"

@Composable
fun OfflineCachedMenuScreen(
    userSession: UserSession,
    offlineState: OfflineMenuUiState,
    isLocalStudentOnly: Boolean,
    onSelectWeek: (Int) -> Unit,
    onSelectDay: (Int) -> Unit,
    onSelectMealFilter: (MealType?) -> Unit,
    onGoOnline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val flattenedMenu = remember(offlineState.menu, offlineState.selectedMealFilter, isLocalStudentOnly) {
        buildFlattenedMenuList(
            weeklyMenu = offlineState.menu,
            selectedMealFilter = offlineState.selectedMealFilter,
            headerItemCount = 3,
            isLunchOnlyMode = isLocalStudentOnly
        )
    }

    val showReadOnlyNotice: () -> Unit = remember(snackbarHostState, coroutineScope) {
        {
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = OFFLINE_READONLY_MESSAGE,
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    PersianRtlLayout {
        Column(modifier = modifier.fillMaxSize()) {
            if (offlineState.availableWeeks.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("offline_week_selector_row")
                    ) {
                        itemsIndexed(offlineState.availableWeeks) { index, week ->
                            val selected = index == offlineState.selectedWeekIndex
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectWeek(index) },
                                label = {
                                    Text(
                                        text = week.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("offline_week_chip_$index")
                            )
                        }
                    }
                }
            }

            if (offlineState.menu == null && !offlineState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                            .testTag("offline_empty_menu_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.RestaurantMenu,
                                contentDescription = "منوی ذخیره‌شده موجود نیست",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "هنوز منویی برای مشاهده آفلاین ذخیره نشده است",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "پس از یک‌بار ورود آنلاین و بارگذاری برنامه هفتگی، تمام وعده‌های ذخیره‌شده در این بخش قابل مشاهده خواهند بود.",
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 19.sp
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = onGoOnline,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TealPrimary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("offline_empty_go_online_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Login,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("ورود آنلاین", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                MenuScreenContent(
                    userSession = userSession,
                    weeklyMenu = offlineState.menu,
                    flattenedMenu = flattenedMenu,
                    selectedDayIndex = offlineState.selectedDayIndex,
                    selectedMealFilter = offlineState.selectedMealFilter,
                    isLoading = offlineState.isLoading,
                    isMutating = false,
                    processingDayIndex = null,
                    weekOffset = offlineState.selectedWeekIndex,
                    isLoggingOut = false,
                    snackbarHostState = snackbarHostState,
                    listState = listState,
                    onOpenProfile = showReadOnlyNotice,
                    onLogout = onGoOnline,
                    onRefresh = showReadOnlyNotice,
                    onNavigateWeek = { direction ->
                        val nextIdx = when (direction) {
                            WeekNavigationDirection.PREVIOUS -> offlineState.selectedWeekIndex + 1
                            WeekNavigationDirection.NEXT -> offlineState.selectedWeekIndex - 1
                            WeekNavigationDirection.CURRENT -> 0
                        }
                        if (nextIdx in offlineState.availableWeeks.indices) {
                            onSelectWeek(nextIdx)
                        }
                    },
                    onDaySelected = { pill ->
                        onSelectDay(pill.dayIndex)
                        val targetIndex = flattenedMenu.dayScrollIndices[pill.dayIndex] ?: 3
                        coroutineScope.launch {
                            listState.animateScrollToItem(targetIndex)
                        }
                    },
                    onMealFilterSelected = onSelectMealFilter,
                    onReserveClick = { showReadOnlyNotice() },
                    onCancelClick = { showReadOnlyNotice() },
                    onSwipeGesture = { direction ->
                        val nextIdx = when (direction) {
                            WeekNavigationDirection.PREVIOUS -> offlineState.selectedWeekIndex + 1
                            WeekNavigationDirection.NEXT -> offlineState.selectedWeekIndex - 1
                            WeekNavigationDirection.CURRENT -> 0
                        }
                        if (nextIdx in offlineState.availableWeeks.indices) {
                            onSelectWeek(nextIdx)
                        }
                    },
                    hasMenuForSwipe = { offlineState.menu != null },
                    swipeKey = offlineState.selectedWeekIndex,
                    isLunchOnlyMode = isLocalStudentOnly,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("offline_cached_menu_screen")
                )
            }
        }
    }
}

@Composable
fun OfflineRequiresOnlineGuardCard(
    featureTitle: String,
    onGoOnline: () -> Unit,
    modifier: Modifier = Modifier
) {
    PersianRtlLayout {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .testTag("offline_online_required_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = "نیازمند اتصال آنلاین",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "بخش «$featureTitle» نیازمند ورود آنلاین است",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "در حالت آفلاین می‌توانید برنامه هفتگی ذخیره‌شده، دستیار تغذیه، تاریخچه، فهرست شخصی و گزارش هزینه‌ها را بدون نیاز به اینترنت مشاهده کنید.",
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onGoOnline,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TealPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("offline_guard_login_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Login,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "ورود آنلاین",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
