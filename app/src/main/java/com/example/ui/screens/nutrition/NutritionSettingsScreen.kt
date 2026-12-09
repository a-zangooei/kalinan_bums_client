package com.example.ui.screens.nutrition

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.RecommenderSettings
import com.example.ui.screens.login.formatSyncTimestampShort
import com.example.ui.theme.TealPrimary
import com.example.ui.viewmodel.NutritionHubUiState
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun NutritionSettingsScreen(
    uiState: NutritionHubUiState,
    onUpdateSettings: ((RecommenderSettings) -> RecommenderSettings) -> Unit,
    onExportBackupJson: suspend () -> Result<String>,
    onImportBackupJson: (String) -> Unit,
    onClearAccountData: (String) -> Unit,
    onClearAllDatabase: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val settings = uiState.recommenderSettings

    var budgetInput by remember(settings.weeklyBudgetRials) {
        mutableStateOf(settings.weeklyBudgetRials?.toString().orEmpty())
    }
    var accountPendingWipe by remember { mutableStateOf<String?>(null) }
    var confirmFullWipe by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val result = onExportBackupJson()
            result.onSuccess { json ->
                val writeOutcome = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                            writer.write(json)
                        } ?: error("دسترسی نوشتن فایل در دسترس نیست")
                    }
                }
                writeOutcome.onSuccess {
                    Toast.makeText(context, "فایل پشتیبان تغذیه با موفقیت ذخیره شد.", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, "خطا در ذخیره فایل: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "خطا در تولید خروجی پشتیبان", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val readOutcome = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                        reader.readText()
                    } ?: error("فایل انتخاب‌شده قابل خواندن نیست")
                }
            }
            readOutcome.onSuccess { json ->
                onImportBackupJson(json)
            }.onFailure { err ->
                Toast.makeText(context, "خطا در خواندن فایل: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("nutrition_settings_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "recommender_preferences_card") {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("تنظیمات موتور پیشنهاد غذا", fontSize = 15.sp, fontWeight = FontWeight.Bold)

                    Text("مقیاس امتیازدهی شخصی", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5 to "۱ تا ۵", 10 to "۱ تا ۱۰").forEach { (scale, label) ->
                            FilterChip(
                                selected = settings.ratingScaleMax == scale,
                                onClick = { onUpdateSettings { it.copy(ratingScaleMax = scale) } },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("حذف غذاهای نامطلوب از پیشنهادها", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("غذاهای علامت‌گذاری‌شده به‌عنوان «نامطلوب» پیشنهاد نشوند.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = settings.excludeDislikedInRecommendations,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(excludeDislikedInRecommendations = enabled) }
                            }
                        )
                    }

                    WeightSliderRow(
                        label = "وزن امتیاز شخصی",
                        value = settings.ratingWeight,
                        onValueChange = { w -> onUpdateSettings { it.copy(ratingWeight = w) } }
                    )
                    WeightSliderRow(
                        label = "وزن اولویت و فهرست شخصی",
                        value = settings.priorityWeight,
                        onValueChange = { w -> onUpdateSettings { it.copy(priorityWeight = w) } }
                    )
                    WeightSliderRow(
                        label = "وزن تناسب قیمت و بودجه",
                        value = settings.costWeight,
                        onValueChange = { w -> onUpdateSettings { it.copy(costWeight = w) } }
                    )
                    WeightSliderRow(
                        label = "وزن تنوع و غذای تازه",
                        value = settings.noveltyWeight,
                        onValueChange = { w -> onUpdateSettings { it.copy(noveltyWeight = w) } }
                    )
                    WeightSliderRow(
                        label = "جریمه تکرار غذا در بازه کوتاه",
                        value = settings.repeatPenaltyWeight,
                        onValueChange = { w -> onUpdateSettings { it.copy(repeatPenaltyWeight = w) } }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("حداقل فاصله تکرار دلخواه (روز)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onUpdateSettings { it.copy(minRepeatIntervalDays = (it.minRepeatIntervalDays - 1).coerceAtLeast(1)) }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("-") }
                            Text("${settings.minRepeatIntervalDays} روز", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = {
                                    onUpdateSettings { it.copy(minRepeatIntervalDays = (it.minRepeatIntervalDays + 1).coerceAtMost(30)) }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("+") }
                        }
                    }

                    OutlinedTextField(
                        value = budgetInput,
                        onValueChange = { raw -> budgetInput = raw.filter { it.isDigit() } },
                        label = { Text("بودجه هفتگی (ریال) • اختیاری") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val parsed = budgetInput.toLongOrNull()?.takeIf { it > 0L }
                                onUpdateSettings { it.copy(weeklyBudgetRials = parsed) }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TealPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) { Text("ذخیره بودجه") }
                        OutlinedButton(
                            onClick = {
                                budgetInput = ""
                                onUpdateSettings { it.copy(weeklyBudgetRials = null) }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("حذف بودجه") }
                    }
                }
            }
        }

        item(key = "backup_export_import_card") {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("پشتیبان‌گیری و انتقال داده (JSON)", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "خروجی JSON شامل امتیازها، فهرست شخصی، تگ‌ها، یادداشت‌ها و تاریخچه مصرف بدون هیچ‌گونه رمز عبور یا کوکی است.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                    Button(
                        onClick = {
                            val name = "cullinan_nutrition_${uiState.accountUsername.ifBlank { "account" }}.json"
                            exportLauncher.launch(name)
                        },
                        enabled = uiState.accountUsername.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = TealPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("export_backup_json_button")
                    ) {
                        Icon(imageVector = Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("خروجی گرفتن از داده‌های تغذیه (Export)", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        enabled = uiState.accountUsername.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("import_backup_json_button")
                    ) {
                        Icon(imageVector = Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("بازیابی از فایل JSON (Import)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item(key = "local_profiles_header") {
            Text("حساب‌های ذخیره‌شده روی دستگاه (${uiState.allLocalProfiles.size})", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }

        items(uiState.allLocalProfiles, key = { it.accountUsername }) { profile ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(profile.studentDisplayName.ifBlank { profile.accountUsername }, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "شناسه: ${profile.accountUsername} • آخرین همگام‌سازی: ${formatSyncTimestampShort(profile.lastOnlineSyncAtMs)}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        profile.lastCreditRials?.let { credit ->
                            Text("اعتبار ثبت‌شده: ${FoodNormalizationUtil.formatSignedRials(credit)}", fontSize = 11.sp, color = TealPrimary)
                        }
                    }
                    TextButton(
                        onClick = { accountPendingWipe = profile.accountUsername },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clear_account_data_button_${profile.accountUsername}")
                    ) {
                        Text("حذف داده", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        item(key = "wipe_all_db_card") {
            OutlinedButton(
                onClick = { confirmFullWipe = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("clear_all_nutrition_db_button"),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("پاک‌سازی کامل پایگاه داده تغذیه", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            }
        }
    }

    accountPendingWipe?.let { username ->
        AlertDialog(
            onDismissRequest = { accountPendingWipe = null },
            title = { Text("حذف داده‌های حساب $username") },
            text = { Text("تمام سوابق تغذیه، منوهای ذخیره‌شده، تراکنش‌ها و امتیازهای حساب $username از این دستگاه پاک خواهند شد.") },
            confirmButton = {
                Button(
                    onClick = {
                        accountPendingWipe = null
                        onClearAccountData(username)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("حذف قطعی") }
            },
            dismissButton = {
                TextButton(onClick = { accountPendingWipe = null }) { Text("انصراف") }
            }
        )
    }

    if (confirmFullWipe) {
        AlertDialog(
            onDismissRequest = { confirmFullWipe = false },
            title = { Text("پاک‌سازی کامل پایگاه داده تغذیه") },
            text = { Text("آیا مطمئن هستید؟ تمام اطلاعات تغذیه، منوها و تاریخچه همه حساب‌ها از روی دستگاه حذف می‌شوند.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmFullWipe = false
                        onClearAllDatabase()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("بله، پاک‌سازی کامل") }
            },
            dismissButton = {
                TextButton(onClick = { confirmFullWipe = false }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun WeightSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 12.sp)
            Text("${(value * 100).roundToInt()}%", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TealPrimary)
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            valueRange = 0f..1f
        )
    }
}
