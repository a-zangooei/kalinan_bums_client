package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.nutrition.AccountProfileEntity
import com.example.data.security.BiometricHelper
import com.example.ui.components.PersianRtlLayout
import com.example.ui.screens.login.InsecureSslActiveWarningBanner
import com.example.ui.screens.login.LoginBrandingHeader
import com.example.ui.screens.login.OfflineAccountPickerDialog
import com.example.ui.screens.login.OfflineModeEntryButton
import com.example.ui.screens.login.ServerConnectionBadge
import com.example.ui.theme.TealPrimary
import com.example.ui.viewmodel.SessionRestoreState

@Composable
fun SessionRestoreScreen(
    restoreState: SessionRestoreState,
    isCompatibilityModeActive: Boolean,
    onRetryRestore: () -> Unit,
    onAbandonAndGoToLogin: () -> Unit,
    onRequestBiometricUnlock: (com.example.data.security.BiometricAuthenticator?) -> Unit,
    onRefreshBiometricCapability: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    offlineProfiles: List<AccountProfileEntity> = emptyList(),
    onEnterOfflineMode: (String?) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    if (restoreState is SessionRestoreState.BiometricRequired) {
        var autoPromptTriggered by remember(restoreState.session) { mutableStateOf(false) }

        LaunchedEffect(restoreState.session, restoreState.isDeviceSecurityUnavailable) {
            if (!restoreState.isDeviceSecurityUnavailable && !autoPromptTriggered) {
                autoPromptTriggered = true
                val authenticator = context.findFragmentActivity()?.let { BiometricHelper.forActivity(it) }
                onRequestBiometricUnlock(authenticator)
            }
        }

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    onRefreshBiometricCapability()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
    }

    SessionRestoreScreenContent(
        restoreState = restoreState,
        isCompatibilityModeActive = isCompatibilityModeActive,
        onRetryRestore = onRetryRestore,
        onAbandonAndGoToLogin = onAbandonAndGoToLogin,
        onTriggerBiometricClick = {
            val authenticator = context.findFragmentActivity()?.let { BiometricHelper.forActivity(it) }
            onRequestBiometricUnlock(authenticator)
        },
        onOpenDeviceSecuritySettings = {
            openDeviceSecuritySettings(context)
        },
        onOpenSettings = onOpenSettings,
        modifier = modifier,
        offlineProfiles = offlineProfiles,
        onEnterOfflineMode = onEnterOfflineMode
    )
}

@Composable
internal fun SessionRestoreScreenContent(
    restoreState: SessionRestoreState,
    isCompatibilityModeActive: Boolean,
    onRetryRestore: () -> Unit,
    onAbandonAndGoToLogin: () -> Unit,
    onTriggerBiometricClick: () -> Unit,
    onOpenDeviceSecuritySettings: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    offlineProfiles: List<AccountProfileEntity> = emptyList(),
    onEnterOfflineMode: (String?) -> Unit = {}
) {
    val colorScheme = MaterialTheme.colorScheme
    val backgroundColor = colorScheme.background
    val topGlowColor = colorScheme.primaryContainer.copy(alpha = 0.55f)
    val accentGlowColor = colorScheme.primary.copy(alpha = 0.08f)
    var showOfflineAccountPicker by remember { mutableStateOf(false) }

    PersianRtlLayout {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = backgroundColor
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(topGlowColor, backgroundColor),
                                startY = 0f,
                                endY = size.height * 0.45f
                            )
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(accentGlowColor, backgroundColor.copy(alpha = 0f)),
                                center = Offset(size.width * 0.5f, size.height * 0.16f),
                                radius = size.width * 0.65f
                            ),
                            radius = size.width * 0.65f,
                            center = Offset(size.width * 0.5f, size.height * 0.16f)
                        )
                    }
                    .safeDrawingPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LoginBrandingHeader(
                            onOpenSettings = if (restoreState is SessionRestoreState.NetworkError) {
                                onOpenSettings
                            } else {
                                null
                            }
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        ServerConnectionBadge(isCompatibilityModeActive = isCompatibilityModeActive)

                        Spacer(modifier = Modifier.height(12.dp))

                        InsecureSslActiveWarningBanner(
                            visible = isCompatibilityModeActive,
                            onOpenSettings = onOpenSettings
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        when (restoreState) {
                            is SessionRestoreState.Checking,
                            is SessionRestoreState.Restored,
                            is SessionRestoreState.RequiresLogin -> {
                                SessionCheckingCard()
                            }
                            is SessionRestoreState.BiometricRequired -> {
                                BiometricSessionGateCard(
                                    state = restoreState,
                                    onTriggerBiometricClick = onTriggerBiometricClick,
                                    onOpenDeviceSecuritySettings = onOpenDeviceSecuritySettings,
                                    onAbandonAndGoToLogin = onAbandonAndGoToLogin
                                )
                            }
                            is SessionRestoreState.NetworkError -> {
                                SessionNetworkErrorCard(
                                    message = restoreState.message,
                                    isSslError = restoreState.isSslError,
                                    onRetryRestore = onRetryRestore,
                                    onOpenSettings = onOpenSettings,
                                    onAbandonAndGoToLogin = onAbandonAndGoToLogin,
                                    offlineProfileCount = offlineProfiles.size,
                                    onOfflineModeClick = {
                                        if (offlineProfiles.size == 1) {
                                            onEnterOfflineMode(offlineProfiles.first().accountUsername)
                                        } else {
                                            showOfflineAccountPicker = true
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (showOfflineAccountPicker && offlineProfiles.isNotEmpty()) {
                    OfflineAccountPickerDialog(
                        profiles = offlineProfiles,
                        onAccountSelected = { chosen ->
                            showOfflineAccountPicker = false
                            onEnterOfflineMode(chosen)
                        },
                        onDismiss = { showOfflineAccountPicker = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionCheckingCard() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("session_restore_loading"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(
                color = TealPrimary,
                strokeWidth = 3.dp,
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "در حال بررسی اعتبار نشست...",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "لطفاً چند لحظه صبر کنید تا ارتباط ایمن با سامانه دانشگاه برقرار شود.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp
            )
        }
    }
}

@Composable
private fun BiometricSessionGateCard(
    state: SessionRestoreState.BiometricRequired,
    onTriggerBiometricClick: () -> Unit,
    onOpenDeviceSecuritySettings: () -> Unit,
    onAbandonAndGoToLogin: () -> Unit
) {
    val displayIdentity = state.session.studentName.ifBlank { state.session.studentNumber }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("session_restore_biometric_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                modifier = Modifier.size(56.dp),
                shape = CircleShape,
                color = if (state.isDeviceSecurityUnavailable) {
                    Color(0xFFFFF3E0)
                } else {
                    TealPrimary.copy(alpha = 0.12f)
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isDeviceSecurityUnavailable) {
                            Icons.Default.Lock
                        } else {
                            Icons.Default.Fingerprint
                        },
                        contentDescription = "احراز هویت امنیتی",
                        tint = if (state.isDeviceSecurityUnavailable) {
                            Color(0xFFE65100)
                        } else {
                            TealPrimary
                        },
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "نشست فعال آماده ورود است",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            if (displayIdentity.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = displayIdentity,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (state.isDeviceSecurityUnavailable) {
                    "قفل بیومتریک برای حساب شما فعال است، اما اثر انگشت یا قفل صفحه در این دستگاه تنظیم نشده است. برای ورود، قفل دستگاه را فعال کنید یا با حساب دیگر وارد شوید."
                } else {
                    "به دلیل فعال بودن قفل بیومتریک در تنظیمات، پیش از ورود به برنامه هویت خود را با اثر انگشت یا رمز دستگاه تأیید نمایید."
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp
            )

            if (!state.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFFFEBEE),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.errorMessage,
                        color = Color(0xFFC62828),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            if (state.isDeviceSecurityUnavailable) {
                OutlinedButton(
                    onClick = onOpenDeviceSecuritySettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("restore_open_security_settings_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE65100))
                ) {
                    Text(
                        text = "تنظیمات امنیتی دستگاه",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Button(
                    onClick = onTriggerBiometricClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("restore_biometric_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TealPrimary)
                ) {
                    Icon(
                        imageVector = Icons.Default.Fingerprint,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "تأیید اثر انگشت و ورود",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            TextButton(
                onClick = onAbandonAndGoToLogin,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("restore_abandon_session_button")
            ) {
                Text(
                    text = "ورود با حساب دیگر",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SessionNetworkErrorCard(
    message: String,
    isSslError: Boolean = false,
    onRetryRestore: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    onAbandonAndGoToLogin: () -> Unit,
    offlineProfileCount: Int = 0,
    onOfflineModeClick: () -> Unit = {}
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("session_restore_error_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(1.dp, Color(0xFFFFCDD2))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                modifier = Modifier.size(52.dp),
                shape = CircleShape,
                color = if (isSslError) Color(0xFFFFF3E0) else Color(0xFFFFEBEE)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isSslError) Icons.Default.Warning else Icons.Default.CloudOff,
                        contentDescription = if (isSslError) "خطای گواهی امنیتی" else "خطای اتصال",
                        tint = if (isSslError) Color(0xFFE65100) else Color(0xFFC62828),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = if (isSslError) "خطای گواهی امنیتی (SSL)" else "خطا در بررسی اعتبار نشست",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = message,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp
            )

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isSslError) {
                        "اطلاعات نشست شما روی دستگاه حفظ شده است. می‌توانید وضعیت اتصال را از تنظیمات بررسی کرده یا با اینترنت مطمئن‌تر دوباره تلاش کنید."
                    } else {
                        "اطلاعات نشست شما روی دستگاه حفظ شده است. پس از برقراری اینترنت می‌توانید دوباره تلاش کنید."
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            if (isSslError && onOpenSettings != null) {
                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("restore_ssl_settings_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFFE65100).copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE65100))
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "رفتن به تنظیمات اتصال",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Button(
                onClick = onRetryRestore,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("restore_retry_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TealPrimary)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "تلاش مجدد",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = onAbandonAndGoToLogin,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("restore_abandon_session_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "رفتن به صفحه ورود",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (offlineProfileCount > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                OfflineModeEntryButton(
                    profileCount = offlineProfileCount,
                    onClick = onOfflineModeClick
                )
            }
        }
    }
}

private fun openDeviceSecuritySettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "تنظیمات امنیتی دستگاه از این صفحه قابل بازگشایی نیست.", Toast.LENGTH_SHORT).show()
    }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
