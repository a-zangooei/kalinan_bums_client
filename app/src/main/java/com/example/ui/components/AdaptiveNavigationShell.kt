package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBasket
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.TealPrimary

object MainTabs {
    const val RESERVATION = 0
    const val DAILY_SALE = 1
    const val FOOD_BASKET = 2
    const val NUTRITION_ASSISTANT = 3
    const val MESSAGES = 4
    const val SETTINGS = 5
}

private data class MainTabSpec(
    val index: Int,
    val title: String,
    val icon: ImageVector,
    val testTag: String
)

private val AllMainTabs = listOf(
    MainTabSpec(MainTabs.RESERVATION, "رزرو غذا", Icons.Default.RestaurantMenu, "nav_tab_reservation"),
    MainTabSpec(MainTabs.DAILY_SALE, "روزفروش", Icons.Default.Storefront, "nav_tab_daily_sale"),
    MainTabSpec(MainTabs.FOOD_BASKET, "سبد غذایی", Icons.Default.ShoppingBasket, "nav_tab_food_basket"),
    MainTabSpec(MainTabs.NUTRITION_ASSISTANT, "دستیار تغذیه", Icons.Default.Analytics, "nav_tab_nutrition_assistant"),
    MainTabSpec(MainTabs.MESSAGES, "پیام‌ها", Icons.Default.Mail, "nav_tab_messages"),
    MainTabSpec(MainTabs.SETTINGS, "تنظیمات", Icons.Default.Settings, "nav_tab_settings")
)

@Composable
fun AdaptiveMainNavigationScaffold(
    selectedTab: Int,
    unreadMessagesCount: Int,
    onSelectTab: (Int) -> Unit,
    topBanner: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit
) {
    PersianRtlLayout {
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp
            if (useRail) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        AllMainTabs.forEach { tab ->
                            val selected = selectedTab == tab.index
                            NavigationRailItem(
                                selected = selected,
                                onClick = { onSelectTab(tab.index) },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        unreadMessagesCount = unreadMessagesCount
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.title,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = TealPrimary,
                                    selectedTextColor = TealPrimary,
                                    indicatorColor = TealPrimary.copy(alpha = 0.12f)
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (topBanner != null) {
                            Box(modifier = Modifier.statusBarsPadding()) {
                                topBanner()
                            }
                        }
                        Scaffold(modifier = Modifier.weight(1f)) { paddingValues ->
                            content(paddingValues)
                        }
                    }
                }
            } else {
                Scaffold(
                    topBar = {
                        if (topBanner != null) {
                            Box(modifier = Modifier.statusBarsPadding()) {
                                topBanner()
                            }
                        }
                    },
                    bottomBar = {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ) {
                            AllMainTabs.forEach { tab ->
                                val selected = selectedTab == tab.index
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { onSelectTab(tab.index) },
                                    icon = {
                                        TabIconWithBadge(
                                            tab = tab,
                                            unreadMessagesCount = unreadMessagesCount
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.title,
                                            fontSize = 9.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = TealPrimary,
                                        selectedTextColor = TealPrimary,
                                        indicatorColor = TealPrimary.copy(alpha = 0.12f)
                                    ),
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                ) { paddingValues ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        content(paddingValues)
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIconWithBadge(
    tab: MainTabSpec,
    unreadMessagesCount: Int
) {
    if (tab.index == MainTabs.MESSAGES && unreadMessagesCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = Color.White
                ) {
                    Text(unreadMessagesCount.toString())
                }
            }
        ) {
            Icon(imageVector = tab.icon, contentDescription = tab.title)
        }
    } else {
        Icon(imageVector = tab.icon, contentDescription = tab.title)
    }
}
