package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.FoodBasketDateUtils
import com.example.ui.components.PersianRtlLayout
import com.example.ui.screens.dailysale.DailySaleCreditAndWindowsCard
import com.example.ui.screens.dailysale.DailySaleDateAndPollingCard
import com.example.ui.screens.dailysale.DailySaleDismissibleFeedbackCard
import com.example.ui.screens.dailysale.DailySaleGateBanner
import com.example.ui.screens.dailysale.DailySaleJalaliDatePickerDialog
import com.example.ui.screens.dailysale.DailySaleMealCard
import com.example.ui.screens.dailysale.DailySalePurchaseConfirmDialog
import com.example.ui.screens.dailysale.DailySaleTopBar
import com.example.ui.theme.AmberSecondary
import com.example.ui.theme.AmberSecondaryContainer
import com.example.ui.theme.StatusReservedGreen
import com.example.ui.theme.StatusReservedGreenBg
import com.example.ui.theme.TealPrimary
import com.example.ui.viewmodel.DailySaleViewModel

@Composable
fun DailySaleScreen(
    viewModel: DailySaleViewModel,
    onLogout: () -> Unit,
    isLoggingOut: Boolean,
    profileAvatarBytes: ByteArray? = null,
    onOpenProfile: () -> Unit,
    onOpenMessagesTab: () -> Unit,
    onOpenSurveyWebView: (String) -> Unit,
    onReloginRequired: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var isCalendarDialogOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.ensurePageLoaded()
    }

    PersianRtlLayout {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            DailySaleTopBar(
                todayLabel = uiState.pageState?.todayLabel.orEmpty(),
                avatarBytes = profileAvatarBytes,
                onOpenProfile = onOpenProfile,
                onRefreshPage = { viewModel.refreshPage() },
                onLogout = onLogout,
                isRefreshing = uiState.isInitializingPage,
                isLoggingOut = isLoggingOut,
                isTransactionLocked = uiState.isExecutingPurchase || uiState.isRecoveringFromTimeout
            )

            if (uiState.isInitializingPage || uiState.isRecoveringFromTimeout) {
                LinearProgressIndicator(
                    color = TealPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                val page = uiState.pageState
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp)
                        .testTag("daily_sale_lazy_column")
                ) {
                    uiState.sessionExpiredMessage?.let { expiredMsg ->
                        item(key = "session_expired") {
                            DailySaleGateBanner(
                                title = "انقضای نشست کاربری",
                                message = expiredMsg,
                                actionText = "ورود مجدد",
                                onAction = onReloginRequired,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                tagName = "daily_session_expired_banner"
                            )
                        }
                    }

                    if (uiState.hasUnreadMessagesBlocked) {
                        item(key = "unread_messages_gate") {
                            DailySaleGateBanner(
                                title = "دسترسی مسدود به دلیل پیام خوانده‌نشده",
                                message = "برای خرید روزفروش ابتدا باید پیام‌های خوانده‌نشده سامانه را مطالعه کنید.",
                                actionText = "مشاهده پیام‌ها",
                                onAction = onOpenMessagesTab,
                                containerColor = AmberSecondaryContainer,
                                contentColor = AmberSecondary,
                                tagName = "daily_unread_gate_banner"
                            )
                        }
                    }

                    uiState.surveyBlockInfo?.let { survey ->
                        item(key = "survey_gate") {
                            DailySaleGateBanner(
                                title = "نظرسنجی اجباری سامانه",
                                message = survey.message,
                                actionText = "ورود به نظرسنجی",
                                onAction = { onOpenSurveyWebView(survey.surveyUrl) },
                                containerColor = AmberSecondaryContainer,
                                contentColor = AmberSecondary,
                                tagName = "daily_survey_gate_banner"
                            )
                        }
                    }

                    uiState.feedbackBanner?.let { feedback ->
                        item(key = "feedback_banner") {
                            val container = when {
                                feedback.isSuccess -> StatusReservedGreenBg
                                feedback.isWarning -> AmberSecondaryContainer
                                else -> MaterialTheme.colorScheme.errorContainer
                            }
                            val foreground = when {
                                feedback.isSuccess -> StatusReservedGreen
                                feedback.isWarning -> AmberSecondary
                                else -> MaterialTheme.colorScheme.onErrorContainer
                            }
                            val icon = when {
                                feedback.isSuccess -> Icons.Default.CheckCircle
                                feedback.isWarning -> Icons.Default.WarningAmber
                                else -> Icons.Default.ErrorOutline
                            }
                            DailySaleDismissibleFeedbackCard(
                                message = feedback.message,
                                icon = icon,
                                containerColor = container,
                                contentColor = foreground,
                                onDismiss = { viewModel.clearFeedback() },
                                testTag = "daily_feedback_banner",
                                modifier = Modifier.animateItem()
                            )
                        }
                    }

                    page?.alertMessage?.takeIf { it.isNotBlank() }?.let { serverAlert ->
                        item(key = "server_alert") {
                            DailySaleDismissibleFeedbackCard(
                                message = serverAlert,
                                icon = Icons.Default.WarningAmber,
                                containerColor = AmberSecondaryContainer,
                                contentColor = AmberSecondary,
                                onDismiss = null,
                                testTag = "daily_server_alert_banner"
                            )
                        }
                    }

                    uiState.errorMessage?.let { err ->
                        item(key = "error_banner") {
                            DailySaleDismissibleFeedbackCard(
                                message = err,
                                icon = Icons.Default.ErrorOutline,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                onDismiss = { viewModel.clearFeedback() },
                                testTag = "daily_error_banner"
                            )
                        }
                    }

                    if (page == null && uiState.isInitializingPage) {
                        item(key = "loading_initial") {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = TealPrimary,
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "در حال دریافت وضعیت خرید روزفروش...",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    } else if (page != null) {
                        item(key = "credit_and_windows") {
                            DailySaleCreditAndWindowsCard(
                                creditRialsSigned = page.creditRialsSigned,
                                windows = page.windows
                            )
                        }

                        item(key = "date_and_polling") {
                            DailySaleDateAndPollingCard(
                                jalaliDateInput = uiState.jalaliDateInput.ifBlank { page.dateJalali },
                                defaultTodayJalali = page.defaultTodayJalali,
                                hasAnyOpenRow = page.rows.any { it.status == DailySaleRowStatus.OPEN },
                                isRefreshingDate = uiState.isRefreshingDate,
                                isPollingActive = uiState.isPollingActive,
                                pollAttemptCount = uiState.pollAttemptCount,
                                maxPollAttempts = uiState.maxPollAttempts,
                                isBusy = uiState.isBusy,
                                onDateChanged = { viewModel.onDateChanged(it) },
                                onOpenCalendarPicker = { isCalendarDialogOpen = true },
                                onFillToday = { viewModel.fillTodayAndRefresh() },
                                onRefreshDateStatus = { viewModel.refreshDateStatus() },
                                onStartPolling = { viewModel.startPolling() },
                                onStopPolling = { viewModel.stopPolling() }
                            )
                        }

                        items(
                            items = page.rows,
                            key = { row -> row.meal.controlPrefix }
                        ) { row ->
                            DailySaleMealCard(
                                row = row,
                                isBusy = uiState.isBusy || uiState.isPollingActive,
                                isExecutingPurchase = uiState.isExecutingPurchase,
                                onSelectSelf = { selfId -> viewModel.selectSelf(row.meal, selfId) },
                                onSelectFood = { foodId -> viewModel.selectFood(row.meal, foodId) },
                                onSelectCount = { count -> viewModel.selectCount(row.meal, count) },
                                onRequestPurchase = { viewModel.requestPurchaseConfirmation(row.meal) }
                            )
                        }
                    }
                }
            }
        }
    }

    uiState.pendingPurchase?.let { pending ->
        DailySalePurchaseConfirmDialog(
            pending = pending,
            dateJalali = uiState.pageState?.dateJalali ?: uiState.jalaliDateInput,
            onConfirm = { viewModel.confirmAndPurchase() },
            onDismiss = { viewModel.dismissPurchaseConfirmation() }
        )
    }

    if (isCalendarDialogOpen) {
        val todayFallback = uiState.pageState?.defaultTodayJalali?.takeIf { it.isNotBlank() }
            ?: FoodBasketDateUtils.currentTehranJalaliDate()
        DailySaleJalaliDatePickerDialog(
            initialDateJalali = uiState.jalaliDateInput.ifBlank { todayFallback },
            todayJalali = todayFallback,
            onDateSelected = { selected ->
                isCalendarDialogOpen = false
                viewModel.selectDateAndRefresh(selected)
            },
            onDismiss = { isCalendarDialogOpen = false }
        )
    }
}
