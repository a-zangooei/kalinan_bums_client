package com.example.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.PersianRtlLayout
import com.example.ui.theme.CullinanTheme
import com.example.ui.theme.TealPrimary

private val InsecureAmberBg = Color(0xFFFFF3E0)
private val InsecureAmberFg = Color(0xFFE65100)
private val SecureGreenBg = Color(0xFFE8F5E9)
private val SecureGreenFg = Color(0xFF2E7D32)

@Composable
internal fun NetworkStatusSection(
    baseUrl: String,
    isCompatibilityModeActive: Boolean,
    onToggleCompatibilityMode: (Boolean) -> Unit,
    isInsecureSslPersisted: Boolean = false,
    onTogglePersistInsecureSsl: (Boolean) -> Unit = {}
) {
    var showInsecureSslConfirmDialog by remember { mutableStateOf(false) }
    var showPersistSslConfirmDialog by remember { mutableStateOf(false) }

    SettingsSectionTitle(
        title = "وضعیت سامانه و اتصال شبکه",
        icon = Icons.Default.CloudQueue
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = if (isCompatibilityModeActive) InsecureAmberFg else TealPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "سامانه تغذیه دانشگاه (کالینان)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = baseUrl,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isCompatibilityModeActive) InsecureAmberBg else SecureGreenBg,
                    modifier = Modifier.testTag("settings_ssl_status_badge")
                ) {
                    Text(
                        text = if (isCompatibilityModeActive) "اتصال غیرامن فعال" else "اتصال امن استاندارد",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isCompatibilityModeActive) InsecureAmberFg else SecureGreenFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .toggleable(
                        value = isCompatibilityModeActive,
                        role = Role.Switch,
                        onValueChange = { targetEnabled ->
                            if (targetEnabled) {
                                showInsecureSslConfirmDialog = true
                            } else {
                                onToggleCompatibilityMode(false)
                            }
                        }
                    )
                    .padding(vertical = 4.dp)
                    .testTag("settings_insecure_ssl_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "حالت سازگاری غیرامن گواهی SSL",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "در حالت عادی تنها گواهی‌های سیستمی پذیرفته می‌شوند و گواهی‌های دستی یا کاربر مسدودند. حالت سازگاری فقط با تایید دستی و محدود به دامنه و زیردامنه‌های دانشگاه فعال می‌شود.",
                        fontSize = 10.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = isCompatibilityModeActive,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("settings_insecure_ssl_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = InsecureAmberFg,
                        checkedTrackColor = InsecureAmberBg
                    )
                )
            }

            AnimatedVisibility(visible = isCompatibilityModeActive) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .testTag("settings_insecure_ssl_warning_banner"),
                    shape = RoundedCornerShape(12.dp),
                    color = InsecureAmberBg,
                    border = BorderStroke(1.dp, InsecureAmberFg.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "هشدار امنیتی اتصال غیرامن",
                            tint = InsecureAmberFg,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isInsecureSslPersisted) {
                                "هشدار امنیتی: بررسی گواهی SSL اکنون غیرفعال است و به‌دلیل روشن بودن «نگهداری دائمی»، در اجراهای بعدی نیز فعال می‌ماند. در شبکه‌های عمومی یا ناامن توصیه می‌شود آن را خاموش کنید."
                            } else {
                                "هشدار امنیتی: بررسی گواهی SSL برای نشست فعلی به‌صورت موقت غیرفعال است و پس از بستن کامل برنامه دوباره به حالت امن بازمی‌گردد."
                            },
                            fontSize = 10.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = InsecureAmberFg
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .toggleable(
                        value = isInsecureSslPersisted,
                        role = Role.Switch,
                        onValueChange = { targetPersist ->
                            if (targetPersist) {
                                showPersistSslConfirmDialog = true
                            } else {
                                onTogglePersistInsecureSsl(false)
                            }
                        }
                    )
                    .padding(vertical = 4.dp)
                    .testTag("settings_persist_insecure_ssl_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "نگهداری دائمی پس از بستن برنامه",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "پیش‌فرض خاموش (موقت): با بستن برنامه، اتصال غیرامن دوباره خاموش می‌شود. فقط در صورت نیاز مکرر روشن کنید.",
                        fontSize = 10.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = isInsecureSslPersisted,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("settings_persist_insecure_ssl_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = InsecureAmberFg,
                        checkedTrackColor = InsecureAmberBg
                    )
                )
            }
        }
    }

    if (showInsecureSslConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showInsecureSslConfirmDialog = false },
            modifier = Modifier.testTag("insecure_ssl_confirm_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "هشدار امنیتی",
                    tint = InsecureAmberFg
                )
            },
            title = {
                Text(
                    text = "هشدار امنیتی اتصال غیرامن",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                val persistenceNote = if (isInsecureSslPersisted) {
                    "توجه: چون گزینه «نگهداری دائمی» روشن است، این وضعیت پس از بستن برنامه هم فعال باقی می‌ماند تا زمانی که دستی خاموش کنید."
                } else {
                    "این حالت به‌صورت موقت فقط برای نشست فعلی فعال می‌شود و پس از بستن برنامه به‌طور خودکار خاموش خواهد شد."
                }
                Text(
                    text = "با فعال کردن این گزینه، بررسی اعتبار گواهی امنیتی (SSL) در ارتباط با سرور دانشگاه نادیده گرفته می‌شود.\n\n" +
                        "در شبکه‌های عمومی یا وای‌فای ناامن، امکان شنود یا تغییر اطلاعات وجود دارد؛ بنابراین فقط در صورت اطمینان از شبکه و بروز خطای گواهی از آن استفاده کنید.\n\n$persistenceNote",
                    fontSize = 12.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showInsecureSslConfirmDialog = false
                        onToggleCompatibilityMode(true)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("insecure_ssl_confirm_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = InsecureAmberFg)
                ) {
                    Text(
                        text = "متوجه شدم، فعال شود",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showInsecureSslConfirmDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("insecure_ssl_cancel_button")
                ) {
                    Text(
                        text = "انصراف",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }

    if (showPersistSslConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showPersistSslConfirmDialog = false },
            modifier = Modifier.testTag("persist_insecure_ssl_confirm_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "هشدار امنیتی",
                    tint = InsecureAmberFg
                )
            },
            title = {
                Text(
                    text = "ذخیره دائمی اتصال غیرامن",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "با روشن کردن این گزینه، اگر حالت اتصال غیرامن SSL را فعال کنید، پس از بستن و باز کردن مجدد برنامه نیز همچنان روشن باقی می‌ماند تا زمانی که خودتان آن را خاموش کنید.\n\nتوصیه امنیتی: در حالت عادی این گزینه را خاموش بگذارید تا اتصال غیرامن فقط موقت بماند.",
                    fontSize = 12.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPersistSslConfirmDialog = false
                        onTogglePersistInsecureSsl(true)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("persist_insecure_ssl_confirm_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = InsecureAmberFg)
                ) {
                    Text(
                        text = "بله، دائمی بماند",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPersistSslConfirmDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("persist_insecure_ssl_cancel_button")
                ) {
                    Text(
                        text = "انصراف",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }
}

@Preview(showBackground = true, name = "SettingsNetwork - Light RTL")
@Composable
private fun SettingsNetworkLightPreview() {
    CullinanTheme(darkTheme = false) {
        PersianRtlLayout {
            Column(modifier = Modifier.padding(16.dp)) {
                NetworkStatusSection(
                    baseUrl = "https://jeton.bums.ac.ir",
                    isCompatibilityModeActive = false,
                    onToggleCompatibilityMode = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "SettingsNetwork - Dark RTL")
@Composable
private fun SettingsNetworkDarkPreview() {
    CullinanTheme(darkTheme = true) {
        PersianRtlLayout {
            Column(modifier = Modifier.padding(16.dp)) {
                NetworkStatusSection(
                    baseUrl = "https://jeton.bums.ac.ir",
                    isCompatibilityModeActive = true,
                    onToggleCompatibilityMode = {},
                    isInsecureSslPersisted = false,
                    onTogglePersistInsecureSsl = {}
                )
            }
        }
    }
}
