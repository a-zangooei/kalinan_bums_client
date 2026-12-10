package com.example

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.EncryptedSessionStore
import com.example.data.local.UserPreferences
import com.example.data.local.nutrition.CullinanDatabase
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.NutritionSyncCoordinator
import com.example.data.local.nutrition.RoomNutritionRepository
import com.example.data.logger.AppLogger
import com.example.data.logger.EmergencyCrashReport
import com.example.data.logger.EmergencyCrashStore
import com.example.data.model.AppThemeMode
import com.example.data.model.UserSession
import com.example.data.network.CullinanHttpClient
import com.example.data.repository.AuthRepository
import com.example.data.repository.MenuRepository
import com.example.ui.components.AdaptiveMainNavigationScaffold
import com.example.ui.components.EmergencyCrashRecoveryScreen
import com.example.ui.components.MainTabs
import com.example.ui.components.UpdateDialog
import com.example.ui.components.UpdateStatusDialog
import com.example.ui.screens.DailySaleScreen
import com.example.ui.screens.FoodBasketScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.MenuScreen
import com.example.ui.screens.MessagesScreen
import com.example.ui.screens.SessionRestoreScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.login.OfflineViewerStatusBanner
import com.example.ui.screens.menu.SurveyWebViewScreen
import com.example.ui.screens.nutrition.NutritionAssistantHub
import com.example.ui.screens.nutrition.OfflineCachedMenuScreen
import com.example.ui.screens.nutrition.OfflineRequiresOnlineGuardCard
import com.example.ui.screens.profile.ProfileModalSheet
import com.example.ui.theme.CullinanTheme
import com.example.ui.viewmodel.AuthViewModel
import com.example.ui.viewmodel.DailySaleViewModel
import com.example.ui.viewmodel.FoodBasketViewModel
import com.example.ui.viewmodel.MenuViewModel
import com.example.ui.viewmodel.MessagesViewModel
import com.example.ui.viewmodel.NutritionAssistantViewModel
import com.example.ui.viewmodel.OfflineViewerSession
import com.example.ui.viewmodel.ProfileViewModel
import com.example.ui.viewmodel.SessionRestoreState
import com.example.ui.viewmodel.UpcomingMenusFetcher
import com.example.ui.viewmodel.UpdateViewModel
import com.example.widget.TodayMealsWidget
import com.example.widget.WidgetUpdateDispatcher
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private val pendingWidgetTabState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        EmergencyCrashStore.installEarlyCrashHandler(applicationContext, stage = "ActivityPreCreate")
        runCatching { enableEdgeToEdge() }
        super.onCreate(savedInstanceState)

        EmergencyCrashStore.updateStage("ActivityOnCreateInit")
        runCatching { AppLogger.init(applicationContext) }
        runCatching { AppLogger.installCrashHandler(applicationContext) }
        runCatching { com.example.data.captcha.lab.CaptchaLabController.init(applicationContext) }

        val startupPrefs = runCatching {
            CullinanHttpClient.attachSessionPersistence(EncryptedSessionStore.getInstance(applicationContext))
            UserPreferences(applicationContext).also { prefs ->
                CullinanHttpClient.setCompatibilityMode(prefs.shouldEnableInsecureSslOnStartup())
            }
        }.onFailure { t ->
            AppLogger.logError("MainActivity", "Startup store initialization error: ${t.message}", t, operation = "StartupStoreError")
        }.getOrNull()

        pendingWidgetTabState.value = extractWidgetTargetTab(intent)
        AppLogger.logAction("Application Started")

        val initialCrashReport: EmergencyCrashReport? = EmergencyCrashStore.getPendingCrashReport(applicationContext)

        setContent {
            val context = LocalContext.current
            val appCtx = context.applicationContext
            val userPrefs = remember(appCtx) { startupPrefs ?: UserPreferences(appCtx) }
            val coroutineScope = rememberCoroutineScope()
            var currentThemeMode by remember { mutableStateOf(userPrefs.themeMode) }
            var isLocalStudentOnly by remember { mutableStateOf(userPrefs.isLocalStudentOnly) }
            var activePendingCrash by remember { mutableStateOf(initialCrashReport) }
            val pendingWidgetTab by pendingWidgetTabState

            CullinanTheme(themeMode = currentThemeMode) {
                val crashToShow = activePendingCrash
                if (crashToShow != null) {
                    EmergencyCrashStore.updateStage("CrashRecoveryOverlay")
                    EmergencyCrashRecoveryScreen(
                        report = crashToShow,
                        isSslCompatibilityActive = CullinanHttpClient.isCompatibilityModeActive.collectAsStateWithLifecycle().value,
                        onContinue = {
                            EmergencyCrashStore.acknowledgeCrashReport(appCtx)
                            EmergencyCrashStore.updateStage("ComposeKalinanApp")
                            activePendingCrash = null
                        },
                        onSafeResetAndContinue = {
                            runCatching { CullinanHttpClient.clearLocalSession() }
                            runCatching { EncryptedSessionStore.getInstance(appCtx).clearSession() }
                            EmergencyCrashStore.acknowledgeCrashReport(appCtx)
                            Toast.makeText(
                                context,
                                "نشست قبلی به‌صورت امن پاک‌سازی شد.",
                                Toast.LENGTH_SHORT
                            ).show()
                            EmergencyCrashStore.updateStage("ComposeKalinanApp")
                            activePendingCrash = null
                        }
                    )
                } else {
                    EmergencyCrashStore.updateStage("ComposeKalinanApp")
                    KalinanApp(
                        currentThemeMode = currentThemeMode,
                        onThemeChanged = { newTheme ->
                            currentThemeMode = newTheme
                            userPrefs.themeMode = newTheme
                        },
                        isLocalStudentOnly = isLocalStudentOnly,
                        onLocalStudentOnlyChanged = { enabled ->
                            isLocalStudentOnly = enabled
                            userPrefs.isLocalStudentOnly = enabled
                            coroutineScope.launch {
                                WidgetUpdateDispatcher.dispatchUpdate(context.applicationContext)
                            }
                        },
                        pendingWidgetTargetTab = pendingWidgetTab,
                        onConsumeWidgetTargetTab = { pendingWidgetTabState.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractWidgetTargetTab(intent)?.let { target ->
            pendingWidgetTabState.value = target
        }
    }

    private fun extractWidgetTargetTab(intent: Intent?): String? {
        return intent?.getStringExtra(TodayMealsWidget.EXTRA_WIDGET_OPEN_TAB)?.takeIf { it.isNotBlank() }
    }
}

@Composable
fun KalinanApp(
    currentThemeMode: AppThemeMode,
    onThemeChanged: (AppThemeMode) -> Unit,
    isLocalStudentOnly: Boolean = false,
    onLocalStudentOnlyChanged: (Boolean) -> Unit = {},
    pendingWidgetTargetTab: String? = null,
    onConsumeWidgetTargetTab: () -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val userPrefs = remember(appContext) { UserPreferences(appContext) }

    var activeSession by remember { mutableStateOf<UserSession?>(null) }
    var isPreLoginSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var selectedBottomTab by rememberSaveable { mutableIntStateOf(MainTabs.RESERVATION) }
    var hasInitializedSessionTab by rememberSaveable { mutableStateOf(false) }

    val authViewModel: AuthViewModel = viewModel()
    val offlineProfiles by authViewModel.offlineProfiles.collectAsStateWithLifecycle()
    val offlineSession by authViewModel.offlineSession.collectAsStateWithLifecycle()

    val resolvedUsername = FoodNormalizationUtil.normalizeAccountUsername(
        activeSession?.username?.ifBlank { activeSession?.studentNumber }
            ?: offlineSession?.accountUsername
            ?: ""
    )
    val latestUsernameState = rememberUpdatedState(resolvedUsername)

    val nutritionDb = remember(appContext) { CullinanDatabase.getInstance(appContext) }
    val nutritionRepo = remember(nutritionDb) { RoomNutritionRepository(nutritionDb) }
    val syncCoordinator = remember(nutritionDb, appContext, nutritionRepo) {
        NutritionSyncCoordinator(nutritionDb, appContext, nutritionRepo)
    }

    val sharedMenuRepository = remember { MenuRepository() }
    val menuFactory = remember(sharedMenuRepository, syncCoordinator) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MenuViewModel(
                    menuRepository = sharedMenuRepository,
                    nutritionSyncSink = syncCoordinator,
                    accountUsernameProvider = { latestUsernameState.value }
                ) as T
            }
        }
    }
    val dailySaleFactory = remember(syncCoordinator) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DailySaleViewModel(
                    nutritionSyncSink = syncCoordinator,
                    accountUsernameProvider = { latestUsernameState.value }
                ) as T
            }
        }
    }
    val foodBasketFactory = remember(sharedMenuRepository, syncCoordinator) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return FoodBasketViewModel(
                    upcomingMenusFetcher = UpcomingMenusFetcher { includeNextWeek ->
                        sharedMenuRepository.fetchUpcomingMenus(includeNextWeek)
                    },
                    nutritionSyncSink = syncCoordinator,
                    accountUsernameProvider = { latestUsernameState.value }
                ) as T
            }
        }
    }

    val menuViewModel: MenuViewModel = viewModel(factory = menuFactory)
    val dailySaleViewModel: DailySaleViewModel = viewModel(factory = dailySaleFactory)
    val foodBasketViewModel: FoodBasketViewModel = viewModel(factory = foodBasketFactory)
    val messagesViewModel: MessagesViewModel = viewModel()
    val profileViewModel: ProfileViewModel = viewModel()
    val updateViewModel: UpdateViewModel = viewModel()
    val nutritionAssistantViewModel: NutritionAssistantViewModel = viewModel()

    LaunchedEffect(authViewModel, nutritionRepo) {
        authViewModel.attachNutritionRepository(nutritionRepo)
    }

    LaunchedEffect(resolvedUsername, isLocalStudentOnly) {
        nutritionAssistantViewModel.setActiveAccount(resolvedUsername, isLocalStudentOnly)
    }

    val updateInfo by updateViewModel.updateInfo.collectAsStateWithLifecycle()
    val userStatus by updateViewModel.userStatus.collectAsStateWithLifecycle()
    val isCheckingUpdates by updateViewModel.isChecking.collectAsStateWithLifecycle()
    val weeklyMenuState by menuViewModel.weeklyMenu.collectAsStateWithLifecycle()
    val messagesState by messagesViewModel.pageState.collectAsStateWithLifecycle()
    val menuBlockedByUnread by menuViewModel.hasUnreadMessagesBlocked.collectAsStateWithLifecycle()
    val isDailySaleTransactionInProgress by dailySaleViewModel.isTransactionInProgress.collectAsStateWithLifecycle()
    val isBasketTransactionInProgress by foodBasketViewModel.isTransactionInProgress.collectAsStateWithLifecycle()
    val isAnyTransactionInProgress = isDailySaleTransactionInProgress || isBasketTransactionInProgress
    val profileAvatarBytes by profileViewModel.avatarBytes.collectAsStateWithLifecycle()
    val profileState by profileViewModel.profileState.collectAsStateWithLifecycle()
    val isProfileSheetOpen by profileViewModel.isProfileSheetOpen.collectAsStateWithLifecycle()
    val sessionRestoreState by authViewModel.sessionRestoreState.collectAsStateWithLifecycle()
    val isCompatibilityModeActive by authViewModel.isCompatibilityModeActive.collectAsStateWithLifecycle()

    val activateUserSession: (UserSession) -> Unit = remember(messagesViewModel, profileViewModel) {
        { userSession ->
            if (activeSession == null) {
                activeSession = userSession
                if (!hasInitializedSessionTab) {
                    hasInitializedSessionTab = true
                    messagesViewModel.loadMessages()
                    profileViewModel.ensureAvatarLoaded()
                    selectedBottomTab = when {
                        userSession.hasUnreadMessages -> MainTabs.MESSAGES
                        pendingWidgetTargetTab == TodayMealsWidget.TARGET_TAB_NUTRITION -> MainTabs.NUTRITION_ASSISTANT
                        else -> MainTabs.RESERVATION
                    }
                    if (pendingWidgetTargetTab != null && !userSession.hasUnreadMessages) {
                        onConsumeWidgetTargetTab()
                    }
                }
            }
        }
    }

    LaunchedEffect(pendingWidgetTargetTab, activeSession, offlineSession) {
        if (pendingWidgetTargetTab != null && (activeSession != null || offlineSession != null)) {
            selectedBottomTab = when (pendingWidgetTargetTab) {
                TodayMealsWidget.TARGET_TAB_NUTRITION -> MainTabs.NUTRITION_ASSISTANT
                TodayMealsWidget.TARGET_TAB_RESERVATION -> MainTabs.RESERVATION
                else -> MainTabs.RESERVATION
            }
            onConsumeWidgetTargetTab()
        }
    }

    LaunchedEffect(sessionRestoreState) {
        val state = sessionRestoreState
        if (state is SessionRestoreState.Restored && activeSession == null) {
            activateUserSession(state.session)
            AppLogger.logAction(
                "Persisted session activated (hasUnreadMessages: ${state.session.hasUnreadMessages}, hasMandatorySurvey: ${state.session.hasMandatorySurvey}, initialTab=$selectedBottomTab)"
            )
        }
    }

    LaunchedEffect(weeklyMenuState) {
        foodBasketViewModel.syncReservationMenu(weeklyMenuState)
        weeklyMenuState?.let { menu ->
            if (activeSession != null && (menu.studentName.isNotBlank() || menu.studentNumber.isNotBlank())) {
                authViewModel.updatePersistedStudentInfo(menu.studentName, menu.studentNumber)
            }
        }
    }

    LaunchedEffect(activeSession, selectedBottomTab) {
        dailySaleViewModel.onTabVisibilityChanged(activeSession != null && selectedBottomTab == MainTabs.DAILY_SALE)
        if (activeSession != null && selectedBottomTab == MainTabs.FOOD_BASKET) {
            foodBasketViewModel.ensureUpcomingSuggestionsLoaded()
        }
    }

    LaunchedEffect(isLocalStudentOnly) {
        menuViewModel.setLunchOnlyMode(isLocalStudentOnly)
        foodBasketViewModel.setLunchOnlyMode(isLocalStudentOnly)
    }

    val isMandatoryBlocking = (activeSession?.hasUnreadMessages == true || menuBlockedByUnread || messagesState.hasUnreadMessages) &&
        !messagesState.isReservationUnlocked

    val shouldProtectWindow = (activeSession == null && offlineSession == null) ||
        selectedBottomTab == MainTabs.SETTINGS ||
        isProfileSheetOpen
    LaunchedEffect(shouldProtectWindow) {
        val window = (context as? android.app.Activity)?.window
        if (shouldProtectWindow) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    val session = activeSession
    val currentOffline = offlineSession

    if (session == null && currentOffline == null) {
        if (isPreLoginSettingsOpen) {
            val closePreLoginSettings: (String) -> Unit = { source ->
                isPreLoginSettingsOpen = false
                authViewModel.syncCredentialState(initialLoad = false)
                authViewModel.refreshBiometricRestoreState()
                if (CullinanHttpClient.isCompatibilityModeActive.value) {
                    val currentRestore = authViewModel.sessionRestoreState.value
                    if (currentRestore is SessionRestoreState.NetworkError && currentRestore.isSslError) {
                        authViewModel.retrySessionRestore()
                    } else if (authViewModel.isSslError.value) {
                        authViewModel.loadLoginPage()
                    }
                }
                AppLogger.logAction("Pre-login Settings closed via $source")
            }

            BackHandler { closePreLoginSettings("Back") }

            SettingsScreen(
                currentThemeMode = currentThemeMode,
                onThemeChanged = onThemeChanged,
                onNavigateBack = { closePreLoginSettings("Back button") },
                onCheckForUpdates = { updateViewModel.checkForUpdates(isManual = true) },
                isCheckingForUpdates = isCheckingUpdates,
                onSecuritySettingsChanged = {
                    authViewModel.syncCredentialState(initialLoad = false)
                    authViewModel.refreshBiometricRestoreState()
                },
                onLocalStudentOnlyChanged = onLocalStudentOnlyChanged,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            when (val restoreState = sessionRestoreState) {
                is SessionRestoreState.RequiresLogin -> {
                    LoginScreen(
                        viewModel = authViewModel,
                        onLoginSuccess = { userSession ->
                            activateUserSession(userSession)
                            AppLogger.logAction("User logged in (hasUnreadMessages: ${userSession.hasUnreadMessages}, initialTab=$selectedBottomTab)")
                        },
                        onOpenSettings = {
                            isPreLoginSettingsOpen = true
                            AppLogger.logAction("Opened pre-login Settings")
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    SessionRestoreScreen(
                        restoreState = restoreState,
                        isCompatibilityModeActive = isCompatibilityModeActive,
                        onRetryRestore = { authViewModel.retrySessionRestore() },
                        onAbandonAndGoToLogin = { authViewModel.abandonRestoreAndGoToLogin() },
                        onRequestBiometricUnlock = { authenticator ->
                            authViewModel.authenticateSessionRestoreWithBiometrics(authenticator)
                        },
                        onRefreshBiometricCapability = { authViewModel.refreshBiometricRestoreState() },
                        onOpenSettings = {
                            isPreLoginSettingsOpen = true
                            AppLogger.logAction("Opened Settings during session restore error")
                        },
                        offlineProfiles = offlineProfiles,
                        onEnterOfflineMode = { chosenUser ->
                            authViewModel.enterOfflineMode(chosenUser)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    } else if (session == null && currentOffline != null) {
        OfflineModeShell(
            offline = currentOffline,
            selectedBottomTab = selectedBottomTab,
            onSelectTab = { selectedBottomTab = it },
            currentThemeMode = currentThemeMode,
            onThemeChanged = onThemeChanged,
            isLocalStudentOnly = isLocalStudentOnly,
            onLocalStudentOnlyChanged = onLocalStudentOnlyChanged,
            isCheckingUpdates = isCheckingUpdates,
            onCheckForUpdates = { updateViewModel.checkForUpdates(isManual = true) },
            onSecuritySettingsChanged = { authViewModel.syncCredentialState(initialLoad = false) },
            nutritionAssistantViewModel = nutritionAssistantViewModel,
            onGoOnline = { forceLogin ->
                selectedBottomTab = MainTabs.RESERVATION
                authViewModel.exitOfflineMode(forceLoginScreen = forceLogin)
            }
        )
    } else if (session != null) {
        OnlineSessionShell(
            session = session,
            selectedBottomTab = selectedBottomTab,
            onSelectTab = { selectedBottomTab = it },
            isMandatoryBlocking = isMandatoryBlocking,
            isAnyTransactionInProgress = isAnyTransactionInProgress,
            isDailySaleTransactionInProgress = isDailySaleTransactionInProgress,
            isBasketTransactionInProgress = isBasketTransactionInProgress,
            isCheckingUpdates = isCheckingUpdates,
            currentThemeMode = currentThemeMode,
            onThemeChanged = onThemeChanged,
            onLocalStudentOnlyChanged = onLocalStudentOnlyChanged,
            profileAvatarBytes = profileAvatarBytes,
            profileState = profileState,
            isProfileSheetOpen = isProfileSheetOpen,
            unreadMessagesCount = messagesState.unreadCount,
            authViewModel = authViewModel,
            menuViewModel = menuViewModel,
            dailySaleViewModel = dailySaleViewModel,
            foodBasketViewModel = foodBasketViewModel,
            messagesViewModel = messagesViewModel,
            profileViewModel = profileViewModel,
            updateViewModel = updateViewModel,
            nutritionAssistantViewModel = nutritionAssistantViewModel,
            onSessionCleared = { reason ->
                val loggingOutUser = FoodNormalizationUtil.normalizeAccountUsername(
                    activeSession?.username?.ifBlank { activeSession?.studentNumber } ?: resolvedUsername
                )
                val keepNutrition = userPrefs.keepNutritionDataAcrossLogout
                menuViewModel.clearSession()
                dailySaleViewModel.clearSession()
                foodBasketViewModel.clearSession()
                messagesViewModel.clearSession()
                profileViewModel.clearSession()
                activeSession = null
                hasInitializedSessionTab = false
                selectedBottomTab = MainTabs.RESERVATION
                if (!keepNutrition && loggingOutUser.isNotBlank()) {
                    nutritionAssistantViewModel.clearAccountData(loggingOutUser)
                }
                CullinanHttpClient.clearLocalSession()
                runCatching {
                    android.webkit.CookieManager.getInstance().apply {
                        removeAllCookies(null)
                        flush()
                    }
                }
                val expiryNotice = if (reason.contains("expired", ignoreCase = true)) {
                    "نشست شما منقضی شده است؛ لطفاً دوباره وارد شوید."
                } else {
                    null
                }
                authViewModel.onLogout(expiryNotice)
            },
            onSessionUnreadUnlocked = {
                activeSession = activeSession?.copy(hasUnreadMessages = false)
                menuViewModel.clearUnreadBlocked()
                menuViewModel.loadInitialMenu()
            },
            onSurveyCompleted = {
                activeSession = activeSession?.copy(hasMandatorySurvey = false)
                menuViewModel.loadInitialMenu()
                messagesViewModel.loadMessages()
                if (selectedBottomTab == MainTabs.FOOD_BASKET) {
                    foodBasketViewModel.refreshPage()
                } else if (selectedBottomTab == MainTabs.DAILY_SALE) {
                    dailySaleViewModel.refreshPage()
                }
            }
        )
    }

    updateInfo?.let { info ->
        UpdateDialog(
            updateInfo = info,
            onDismiss = { updateViewModel.dismissUpdateDialog() }
        )
    }

    userStatus?.let { status ->
        UpdateStatusDialog(
            status = status,
            onDismiss = { updateViewModel.dismissUserMessage() }
        )
    }
}

@Composable
private fun OfflineModeShell(
    offline: OfflineViewerSession,
    selectedBottomTab: Int,
    onSelectTab: (Int) -> Unit,
    currentThemeMode: AppThemeMode,
    onThemeChanged: (AppThemeMode) -> Unit,
    isLocalStudentOnly: Boolean,
    onLocalStudentOnlyChanged: (Boolean) -> Unit,
    isCheckingUpdates: Boolean,
    onCheckForUpdates: () -> Unit,
    onSecuritySettingsChanged: () -> Unit,
    nutritionAssistantViewModel: NutritionAssistantViewModel,
    onGoOnline: (forceLogin: Boolean) -> Unit
) {
    val offlineMenuState by nutritionAssistantViewModel.offlineMenuState.collectAsStateWithLifecycle()
    val dummyUserSession = remember(offline) {
        UserSession(
            isLoggedIn = false,
            username = offline.accountUsername,
            studentName = offline.studentDisplayName,
            studentNumber = offline.accountUsername,
            creditFormatted = "حالت آفلاین"
        )
    }

    BackHandler {
        if (selectedBottomTab != MainTabs.RESERVATION) {
            onSelectTab(MainTabs.RESERVATION)
        } else {
            onGoOnline(false)
        }
    }

    AdaptiveMainNavigationScaffold(
        selectedTab = selectedBottomTab,
        unreadMessagesCount = 0,
        onSelectTab = onSelectTab,
        topBanner = {
            OfflineViewerStatusBanner(
                studentDisplayName = offline.studentDisplayName,
                accountUsername = offline.accountUsername,
                lastSyncAtMs = offline.lastOnlineSyncAtMs,
                onGoOnlineClick = { onGoOnline(true) }
            )
        }
    ) { paddingValues ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
        when (selectedBottomTab) {
            MainTabs.RESERVATION -> OfflineCachedMenuScreen(
                userSession = dummyUserSession,
                offlineState = offlineMenuState,
                isLocalStudentOnly = isLocalStudentOnly,
                onSelectWeek = { idx ->
                    nutritionAssistantViewModel.loadOfflineMenus(offline.accountUsername, idx)
                },
                onSelectDay = { dayIdx -> nutritionAssistantViewModel.selectOfflineDay(dayIdx) },
                onSelectMealFilter = { filter -> nutritionAssistantViewModel.selectOfflineMealFilter(filter) },
                onGoOnline = { onGoOnline(true) },
                modifier = contentModifier
            )
            MainTabs.DAILY_SALE -> OfflineRequiresOnlineGuardCard(
                featureTitle = "خرید روزفروش",
                onGoOnline = { onGoOnline(true) },
                modifier = contentModifier
            )
            MainTabs.FOOD_BASKET -> OfflineRequiresOnlineGuardCard(
                featureTitle = "سبد غذایی",
                onGoOnline = { onGoOnline(true) },
                modifier = contentModifier
            )
            MainTabs.NUTRITION_ASSISTANT -> NutritionAssistantHub(
                viewModel = nutritionAssistantViewModel,
                modifier = contentModifier
            )
            MainTabs.MESSAGES -> OfflineRequiresOnlineGuardCard(
                featureTitle = "پیام‌های سامانه",
                onGoOnline = { onGoOnline(true) },
                modifier = contentModifier
            )
            MainTabs.SETTINGS -> SettingsScreen(
                currentThemeMode = currentThemeMode,
                onThemeChanged = onThemeChanged,
                onNavigateBack = { onSelectTab(MainTabs.RESERVATION) },
                onCheckForUpdates = onCheckForUpdates,
                isCheckingForUpdates = isCheckingUpdates,
                onSecuritySettingsChanged = onSecuritySettingsChanged,
                onLocalStudentOnlyChanged = onLocalStudentOnlyChanged,
                modifier = contentModifier
            )
        }
    }
}

@Composable
private fun OnlineSessionShell(
    session: UserSession,
    selectedBottomTab: Int,
    onSelectTab: (Int) -> Unit,
    isMandatoryBlocking: Boolean,
    isAnyTransactionInProgress: Boolean,
    isDailySaleTransactionInProgress: Boolean,
    isBasketTransactionInProgress: Boolean,
    isCheckingUpdates: Boolean,
    currentThemeMode: AppThemeMode,
    onThemeChanged: (AppThemeMode) -> Unit,
    onLocalStudentOnlyChanged: (Boolean) -> Unit,
    profileAvatarBytes: ByteArray?,
    profileState: com.example.data.model.ProfileUiState,
    isProfileSheetOpen: Boolean,
    unreadMessagesCount: Int,
    authViewModel: AuthViewModel,
    menuViewModel: MenuViewModel,
    dailySaleViewModel: DailySaleViewModel,
    foodBasketViewModel: FoodBasketViewModel,
    messagesViewModel: MessagesViewModel,
    profileViewModel: ProfileViewModel,
    updateViewModel: UpdateViewModel,
    nutritionAssistantViewModel: NutritionAssistantViewModel,
    onSessionCleared: (String) -> Unit,
    onSessionUnreadUnlocked: () -> Unit,
    onSurveyCompleted: () -> Unit
) {
    var isLoggingOut by remember { mutableStateOf(false) }
    var activeSurveyUrl by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val authRepo = remember { AuthRepository() }

    LaunchedEffect(session) {
        profileViewModel.ensureAvatarLoaded()
    }

    val handleLogout: () -> Unit = remember(authViewModel, menuViewModel, dailySaleViewModel, foodBasketViewModel, messagesViewModel, profileViewModel, authRepo, context) {
        {
            if (foodBasketViewModel.isTransactionInProgress.value || dailySaleViewModel.isTransactionInProgress.value) {
                Toast.makeText(context, "لطفاً تا پایان تراکنش مالی منتظر بمانید.", Toast.LENGTH_SHORT).show()
            } else if (!isLoggingOut) {
                isLoggingOut = true
                val currentMenu = menuViewModel.weeklyMenu.value
                menuViewModel.cancelPendingRequests()
                dailySaleViewModel.cancelNonTransactionalRequests()
                foodBasketViewModel.cancelNonTransactionalRequests()
                messagesViewModel.cancelPendingRequests()
                profileViewModel.cancelPendingRequests()
                coroutineScope.launch {
                    try {
                        val outcome = authRepo.logoutDetailed(currentMenu)
                        val msg = if (outcome.serverConfirmed) {
                            "خروج از حساب کاربری با موفقیت انجام شد."
                        } else {
                            "خروج در سمت سرور تأیید نشد؛ نشست محلی پاک‌سازی گردید."
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        AppLogger.logError("Logout", "Logout request failed", e, operation = "HandleLogoutException", errorCategory = "LOGOUT_UNHANDLED_EXCEPTION")
                        Toast.makeText(context, "خروج در سمت سرور با خطا مواجه شد؛ نشست محلی پاک‌سازی گردید.", Toast.LENGTH_SHORT).show()
                    } finally {
                        onSessionCleared("user_logout")
                        isLoggingOut = false
                    }
                }
            }
        }
    }

    BackHandler {
        if (isMandatoryBlocking) {
            handleLogout()
        } else if (selectedBottomTab != MainTabs.RESERVATION) {
            onSelectTab(MainTabs.RESERVATION)
        } else {
            handleLogout()
        }
    }

    AdaptiveMainNavigationScaffold(
        selectedTab = selectedBottomTab,
        unreadMessagesCount = unreadMessagesCount,
        onSelectTab = { tab ->
            onSelectTab(tab)
            if (tab == MainTabs.MESSAGES) {
                messagesViewModel.loadMessages()
            }
        }
    ) { paddingValues ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
        when (selectedBottomTab) {
            MainTabs.RESERVATION -> if (isMandatoryBlocking) {
                MessagesScreen(
                    viewModel = messagesViewModel,
                    isBlockingMode = true,
                    onNavigateBack = null,
                    onUnlockedSuccess = {
                        onSessionUnreadUnlocked()
                        onSelectTab(MainTabs.RESERVATION)
                    },
                    avatarBytes = profileAvatarBytes,
                    onOpenProfile = { profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value) },
                    onLogout = handleLogout,
                    isLoggingOut = isLoggingOut || isAnyTransactionInProgress,
                    modifier = contentModifier
                )
            } else {
                MenuScreen(
                    userSession = session,
                    viewModel = menuViewModel,
                    onLogout = handleLogout,
                    isLoggingOut = isLoggingOut || isAnyTransactionInProgress,
                    profileAvatarBytes = profileAvatarBytes,
                    onOpenProfile = { profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value) },
                    onOpenSurveyWebView = { activeSurveyUrl = it },
                    modifier = contentModifier
                )
            }
            MainTabs.DAILY_SALE -> if (isMandatoryBlocking) {
                MessagesScreen(
                    viewModel = messagesViewModel,
                    isBlockingMode = true,
                    onNavigateBack = null,
                    onUnlockedSuccess = {
                        onSessionUnreadUnlocked()
                        dailySaleViewModel.refreshPage()
                        onSelectTab(MainTabs.DAILY_SALE)
                    },
                    avatarBytes = profileAvatarBytes,
                    onOpenProfile = { profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value) },
                    onLogout = handleLogout,
                    isLoggingOut = isLoggingOut || isAnyTransactionInProgress,
                    modifier = contentModifier
                )
            } else {
                DailySaleScreen(
                    viewModel = dailySaleViewModel,
                    onLogout = handleLogout,
                    isLoggingOut = isLoggingOut || isBasketTransactionInProgress,
                    profileAvatarBytes = profileAvatarBytes,
                    onOpenProfile = { profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value) },
                    onOpenMessagesTab = {
                        onSelectTab(MainTabs.MESSAGES)
                        messagesViewModel.loadMessages()
                    },
                    onOpenSurveyWebView = { activeSurveyUrl = it },
                    onReloginRequired = { onSessionCleared("daily_sale_session_expired") },
                    modifier = contentModifier
                )
            }
            MainTabs.FOOD_BASKET -> if (isMandatoryBlocking) {
                MessagesScreen(
                    viewModel = messagesViewModel,
                    isBlockingMode = true,
                    onNavigateBack = null,
                    onUnlockedSuccess = {
                        onSessionUnreadUnlocked()
                        foodBasketViewModel.refreshPage()
                        onSelectTab(MainTabs.FOOD_BASKET)
                    },
                    avatarBytes = profileAvatarBytes,
                    onOpenProfile = { profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value) },
                    onLogout = handleLogout,
                    isLoggingOut = isLoggingOut || isAnyTransactionInProgress,
                    modifier = contentModifier
                )
            } else {
                FoodBasketScreen(
                    viewModel = foodBasketViewModel,
                    onLogout = handleLogout,
                    isLoggingOut = isLoggingOut || isDailySaleTransactionInProgress,
                    profileAvatarBytes = profileAvatarBytes,
                    onOpenProfile = { profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value) },
                    onOpenMessagesTab = {
                        onSelectTab(MainTabs.MESSAGES)
                        messagesViewModel.loadMessages()
                    },
                    onOpenSurveyWebView = { activeSurveyUrl = it },
                    onReloginRequired = { onSessionCleared("food_basket_session_expired") },
                    modifier = contentModifier
                )
            }
            MainTabs.NUTRITION_ASSISTANT -> NutritionAssistantHub(
                viewModel = nutritionAssistantViewModel,
                modifier = contentModifier
            )
            MainTabs.MESSAGES -> MessagesScreen(
                viewModel = messagesViewModel,
                isBlockingMode = isMandatoryBlocking,
                onNavigateBack = if (!isMandatoryBlocking) { { onSelectTab(MainTabs.RESERVATION) } } else null,
                onUnlockedSuccess = {
                    onSessionUnreadUnlocked()
                    onSelectTab(MainTabs.RESERVATION)
                },
                avatarBytes = profileAvatarBytes,
                onOpenProfile = { profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value) },
                modifier = contentModifier
            )
            MainTabs.SETTINGS -> SettingsScreen(
                currentThemeMode = currentThemeMode,
                onThemeChanged = onThemeChanged,
                onNavigateBack = { onSelectTab(MainTabs.RESERVATION) },
                onCheckForUpdates = { updateViewModel.checkForUpdates(isManual = true) },
                isCheckingForUpdates = isCheckingUpdates,
                onSecuritySettingsChanged = { authViewModel.syncCredentialState(initialLoad = false) },
                onLocalStudentOnlyChanged = onLocalStudentOnlyChanged,
                modifier = contentModifier
            )
        }
    }

    if (isProfileSheetOpen) {
        ProfileModalSheet(
            profileState = profileState,
            avatarBytes = profileAvatarBytes,
            onDismiss = { profileViewModel.closeProfile() },
            onRefresh = { profileViewModel.refreshProfile(session, menuViewModel.weeklyMenu.value) },
            onRelogin = { onSessionCleared("profile_session_expired_relogin") },
            onOpenUnreadMessages = {
                profileViewModel.closeProfile()
                onSelectTab(MainTabs.MESSAGES)
                messagesViewModel.loadMessages()
            }
        )
    }

    val currentSurveyUrl = activeSurveyUrl
    if (currentSurveyUrl != null) {
        SurveyWebViewScreen(
            surveyUrl = currentSurveyUrl,
            onCloseAndRefresh = {
                activeSurveyUrl = null
                onSurveyCompleted()
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
