package com.example.ui.screens.nutrition

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.components.PersianRtlLayout
import com.example.ui.viewmodel.NutritionAssistantViewModel

object NutritionRoutes {
    const val OVERVIEW = "nutrition/overview"
    const val HISTORY = "nutrition/history"
    const val PERSONAL_LIST = "nutrition/personal_list"
    const val FOOD_DETAIL = "nutrition/food_detail/{foodId}"
    const val HABIT_ANALYTICS = "nutrition/habit_analytics"
    const val EXPENSE_REPORTS = "nutrition/expense_reports"
    const val SETTINGS = "nutrition/settings"

    fun foodDetailRoute(foodId: Long): String = "nutrition/food_detail/$foodId"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NutritionAssistantHub(
    viewModel: NutritionAssistantViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: NutritionRoutes.OVERVIEW
    val canPop = currentRoute != NutritionRoutes.OVERVIEW
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.feedbackMessage) {
        val msg = uiState.feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
            viewModel.clearFeedback()
        }
    }

    BackHandler(enabled = canPop) {
        navController.popBackStack()
    }

    val titleText = when {
        currentRoute == NutritionRoutes.HISTORY -> "تاریخچه و ثبت مصرف"
        currentRoute == NutritionRoutes.PERSONAL_LIST -> "فهرست غذایی شخصی"
        currentRoute.startsWith("nutrition/food_detail") -> "جزئیات و امتیازدهی غذا"
        currentRoute == NutritionRoutes.HABIT_ANALYTICS -> "تحلیل عادت غذایی"
        currentRoute == NutritionRoutes.EXPENSE_REPORTS -> "گزارش هزینه‌های تغذیه"
        currentRoute == NutritionRoutes.SETTINGS -> "تنظیمات و پشتیبان تغذیه"
        else -> "دستیار تغذیه"
    }

    PersianRtlLayout {
        Scaffold(
            modifier = modifier
                .fillMaxSize()
                .testTag("nutrition_assistant_hub"),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = titleText,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        if (canPop) {
                            IconButton(
                                onClick = { navController.popBackStack() },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("nutrition_hub_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "بازگشت"
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                NavHost(
                    navController = navController,
                    startDestination = NutritionRoutes.OVERVIEW
                ) {
                    composable(NutritionRoutes.OVERVIEW) {
                        NutritionOverviewScreen(
                            uiState = uiState,
                            onOpenHistory = { navController.navigate(NutritionRoutes.HISTORY) },
                            onOpenPersonalList = { navController.navigate(NutritionRoutes.PERSONAL_LIST) },
                            onOpenHabitAnalytics = { navController.navigate(NutritionRoutes.HABIT_ANALYTICS) },
                            onOpenExpenseReports = { navController.navigate(NutritionRoutes.EXPENSE_REPORTS) },
                            onOpenSettings = { navController.navigate(NutritionRoutes.SETTINGS) },
                            onOpenFoodDetail = { foodId ->
                                navController.navigate(NutritionRoutes.foodDetailRoute(foodId))
                            }
                        )
                    }
                    composable(NutritionRoutes.HISTORY) {
                        HistoryAndConsumptionScreen(
                            uiState = uiState,
                            onMarkConsumed = { entry, consumed, rating, note ->
                                viewModel.markEntryConsumed(entry, consumed, rating, note)
                            },
                            onLogManualFood = { name, date, meal, rating, note ->
                                viewModel.logManualFoodConsumption(name, date, meal, rating, note)
                            },
                            onDeleteConsumptionLog = { logId ->
                                viewModel.deleteConsumptionLog(logId)
                            },
                            onOpenFoodDetail = { foodId ->
                                navController.navigate(NutritionRoutes.foodDetailRoute(foodId))
                            }
                        )
                    }
                    composable(NutritionRoutes.PERSONAL_LIST) {
                        PersonalFoodListScreen(
                            uiState = uiState,
                            onTogglePersonalList = { foodId, inList ->
                                viewModel.togglePersonalList(foodId, inList)
                            },
                            onOpenFoodDetail = { foodId ->
                                navController.navigate(NutritionRoutes.foodDetailRoute(foodId))
                            }
                        )
                    }
                    composable(
                        route = NutritionRoutes.FOOD_DETAIL,
                        arguments = listOf(navArgument("foodId") { type = NavType.LongType })
                    ) { backStack ->
                        val foodId = backStack.arguments?.getLong("foodId") ?: 0L
                        val profile = remember(uiState.foodProfiles, foodId) {
                            uiState.foodProfiles.firstOrNull { it.food.canonicalFoodId == foodId }
                        }
                        val historyFlow = remember(foodId, viewModel) {
                            viewModel.observeFoodOfferingHistory(foodId)
                        }
                        val offeringHistory by historyFlow.collectAsStateWithLifecycle(initialValue = emptyList())
                        FoodDetailScreen(
                            profile = profile,
                            offeringHistory = offeringHistory,
                            uiState = uiState,
                            onSavePreference = { id, rating, scaleMax, sentiment, inList, priority, category, note, tags ->
                                viewModel.saveFoodPreference(
                                    canonicalFoodId = id,
                                    personalRating = rating,
                                    ratingScaleMax = scaleMax,
                                    sentiment = sentiment,
                                    isInPersonalList = inList,
                                    priorityRank = priority,
                                    customCategory = category,
                                    personalNote = note,
                                    selectedTagNames = tags
                                )
                            }
                        )
                    }
                    composable(NutritionRoutes.HABIT_ANALYTICS) {
                        HabitAnalyticsScreen(
                            uiState = uiState,
                            onSelectPeriod = { viewModel.setPeriod(it) },
                            onOpenFoodDetail = { foodId ->
                                navController.navigate(NutritionRoutes.foodDetailRoute(foodId))
                            }
                        )
                    }
                    composable(NutritionRoutes.EXPENSE_REPORTS) {
                        ExpenseReportsScreen(
                            uiState = uiState,
                            onSelectPeriod = { viewModel.setPeriod(it) }
                        )
                    }
                    composable(NutritionRoutes.SETTINGS) {
                        NutritionSettingsScreen(
                            uiState = uiState,
                            onUpdateSettings = { viewModel.updateRecommenderSettings(it) },
                            onExportBackupJson = { viewModel.exportBackupJson() },
                            onImportBackupJson = { viewModel.importBackupJson(it) },
                            onClearAccountData = { viewModel.clearAccountData(it) },
                            onClearAllDatabase = { viewModel.clearAllNutritionDatabase() }
                        )
                    }
                }
            }
        }
    }
}
