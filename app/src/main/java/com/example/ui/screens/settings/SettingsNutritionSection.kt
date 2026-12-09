package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.TealPrimary

@Composable
internal fun NutritionDataRetentionSection(
    keepNutritionDataAcrossLogout: Boolean,
    onToggleKeepNutritionData: (Boolean) -> Unit
) {
    SettingsSectionTitle(
        title = "پایگاه داده تغذیه و تاریخچه",
        icon = Icons.Default.Storage
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(16.dp))
                .toggleable(
                    value = keepNutritionDataAcrossLogout,
                    role = Role.Switch,
                    onValueChange = onToggleKeepNutritionData
                )
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("settings_keep_nutrition_data_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "نگهداری تاریخچه و فهرست تغذیه پس از خروج (به تفکیک حساب)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (keepNutritionDataAcrossLogout) TealPrimary else MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "با فعال بودن این گزینه، منوها، امتیازها، هزینه‌ها و سوابق هر نام کاربری پس از خروج روی دستگاه حفظ می‌شوند و امکان ورود به حالت آفلاین فراهم است.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp
                )
            }
            Switch(
                checked = keepNutritionDataAcrossLogout,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(checkedThumbColor = TealPrimary),
                modifier = Modifier.testTag("keep_nutrition_data_switch")
            )
        }
    }
}
