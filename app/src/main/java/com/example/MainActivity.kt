package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.EncryptedSessionStore
import com.example.data.local.UserPreferences
import com.example.data.logger.AppLogger
import com.example.data.model.UserSession
import com.example.data.network.CullinanHttpClient
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.PersianRtlLayout
import com.example.ui.components.UpdateDialog
import com.example.ui.components.UpdateStatusDialog
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.MenuScreen
import com.example.ui.screens.SessionRestoreScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CullinanTheme
import com.example.ui.theme.TealPrimary
import android.widget.Toast
import androidx.compose.runtime.rememberCoroutineScope
import com.example.data.repository.AuthRepository
import com.example.data.repository.MenuRepository
import com.example.ui.viewmodel.AuthViewModel
import com.example.ui.viewmodel.MenuViewModel
import com.example.ui.viewmodel.SessionRestoreState
import com.example.ui.viewmodel.UpcomingMenusFetcher
import com.example.ui.viewmodel.UpdateViewModel
import kotlinx.coroutines.launch

import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.ShoppingBasket
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.ui.screens.DailySaleScreen
import com.example.ui.screens.FoodBasketScreen
import com.example.ui.screens.MessagesScreen
import com.example.ui.screens.menu.SurveyWebViewScreen
import com.example.ui.screens.profile.ProfileModalSheet
import com.example.ui.viewmodel.DailySaleViewModel
import com.example.ui.viewmodel.FoodBasketViewModel
import com.example.ui.viewmodel.MessagesViewModel
import com.example.ui.viewmodel.ProfileViewModel

private const val TAB_RESERVATION = 0
private const val TAB_DAILY_SALE = 1
private const val TAB_FOOD_BASKET = 2
private const val TAB_MESSAGES = 3
private const val TAB_SETTINGS = 4

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLogger.init(applicationContext)
        AppLogger.installCrashHandler(applicationContext)
        com.example.data.captcha.lab.CaptchaLabController.init(applicationContext)
        CullinanHttpClient.attachSessionPersistence(EncryptedSessionStore.getInstance(applicationContext))
        val startupPrefs = UserPreferences(applicationContext)
        CullinanHttpClient.setCompatibilityMode(startupPrefs.shouldEnableInsecureSslOnStartup())
        AppLogger.logAction("Application Started")

        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val userPrefs = remember { UserPreferences(context) }
            var currentThemeMode by remember { mutableStateOf(userPrefs.themeMode) }
            var isLocalStudentOnly by remember { mutableStateOf(userPrefs.isLocalStudentOnly) }

            CullinanTheme(themeMode = currentThemeMode) {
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
                    }
                )
            }
        }
    }
}

@Composable
fun KalinanApp(
    currentThemeMode: com.example.data.model.AppThemeMode,
    onThemeChanged: (com.example.data.model.AppThemeMode) -> Unit,
    isLocalStudentOnly: Boolean = false,
    onLocalStudentOnlyChanged: (Boolean) -> Unit = {}
) {
    var activeSession by remember { mutableStateOf<UserSession?>(null) }
    var isPreLoginSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var selectedBottomTab by rememberSaveable { mutableIntStateOf(TAB_RESERVATION) }
    var hasInitializedSessionTab by rememberSaveable { mutableStateOf(false) }

    val sharedMenuRepository = remember { MenuRepository() }
    val menuFactory = remember(sharedMenuRepository) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MenuViewModel(sharedMenuRepository) as T
            }
        }
    }
    val foodBasketFactory = remember(sharedMenuRepository) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return FoodBasketViewModel(
                    upcomingMenusFetcher = UpcomingMenusFetcher { includeNextWeek ->
                        sharedMenuRepository.fetchUpcomingMenus(includeNextWeek)
                    }
                ) as T
            }
        }
    }

    val authViewModel: AuthViewModel = viewModel()
    val menuViewModel: MenuViewModel = viewModel(factory = menuFactory)
    val dailySaleViewModel: DailySaleViewModel = viewModel()
    val foodBasketViewModel: FoodBasketViewModel = viewModel(factory = foodBasketFactory)
    val messagesViewModel: MessagesViewModel = viewModel()
    val profileViewModel: ProfileViewModel = viewModel()
    val updateViewModel: UpdateViewModel = viewModel()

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
                    selectedBottomTab = if (userSession.hasUnreadMessages) {
                        TAB_MESSAGES
                    } else {
                        TAB_RESERVATION
                    }
                }
            }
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
        dailySaleViewModel.onTabVisibilityChanged(activeSession != null && selectedBottomTab == TAB_DAILY_SALE)
        if (activeSession != null && selectedBottomTab == TAB_FOOD_BASKET) {
            foodBasketViewModel.ensureUpcomingSuggestionsLoaded()
        }
    }

    LaunchedEffect(isLocalStudentOnly) {
        menuViewModel.setLunchOnlyMode(isLocalStudentOnly)
        foodBasketViewModel.setLunchOnlyMode(isLocalStudentOnly)
    }

    val isMandatoryBlocking = (activeSession?.hasUnreadMessages == true || menuBlockedByUnread || messagesState.hasUnreadMessages) && !messagesState.isReservationUnlocked

    val context = LocalContext.current
    val shouldProtectWindow = activeSession == null || selectedBottomTab == TAB_SETTINGS || isProfileSheetOpen
    LaunchedEffect(shouldProtectWindow) {
        val window = (context as? android.app.Activity)?.window
        if (shouldProtectWindow) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    val session = activeSession
    if (session == null) {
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

            BackHandler {
                closePreLoginSettings("Back")
            }

            SettingsScreen(
                currentThemeMode = currentThemeMode,
                onThemeChanged = onThemeChanged,
                onNavigateBack = {
                    closePreLoginSettings("Back button")
                },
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
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    } else {
        var isLoggingOut by remember { mutableStateOf(false) }
        var activeSurveyUrl by remember { mutableStateOf<String?>(null) }
        val coroutineScope = rememberCoroutineScope()
        val context = LocalContext.current
        val authRepo = remember { AuthRepository() }

        LaunchedEffect(session) {
            profileViewModel.ensureAvatarLoaded()
        }

        val purgeAllLocalSessionState: (String) -> Unit = remember(
            authViewModel,
            menuViewModel,
            dailySaleViewModel,
            foodBasketViewModel,
            messagesViewModel,
            profileViewModel
        ) {
            { reason ->
                menuViewModel.clearSession()
                dailySaleViewModel.clearSession()
                foodBasketViewModel.clearSession()
                messagesViewModel.clearSession()
                profileViewModel.clearSession()
                activeSession = null
                activeSurveyUrl = null
                hasInitializedSessionTab = false
                selectedBottomTab = TAB_RESERVATION
                CullinanHttpClient.clearLocalSession()
                val webViewCookiesCleared = runCatching {
                    android.webkit.CookieManager.getInstance().apply {
                        removeAllCookies(null)
                        flush()
                    }
                    true
                }.getOrDefault(false)
                val expiryNotice = if (reason.contains("expired", ignoreCase = true)) {
                    "نشست شما منقضی شده است؛ لطفاً دوباره وارد شوید."
                } else {
                    null
                }
                authViewModel.onLogout(expiryNotice)
                AppLogger.logInfo(
                    component = "Logout",
                    operation = "LogoutLocalCleanupComplete",
                    message = "Completed unconditional local session purge (reason=$reason, webViewCookiesCleared=$webViewCookiesCleared)"
                )
            }
        }

        val handleLogout: () -> Unit = remember(
            authViewModel,
            menuViewModel,
            dailySaleViewModel,
            foodBasketViewModel,
            messagesViewModel,
            profileViewModel,
            authRepo,
            purgeAllLocalSessionState,
            context
        ) {
            {
                if (foodBasketViewModel.isTransactionInProgress.value ||
                    dailySaleViewModel.isTransactionInProgress.value
                ) {
                    Toast.makeText(
                        context,
                        "لطفاً تا پایان تراکنش مالی منتظر بمانید.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else if (!isLoggingOut) {
                    isLoggingOut = true
                    AppLogger.logAction(
                        action = "User initiated real server logout",
                        details = "tab=$selectedBottomTab, blocking=$isMandatoryBlocking"
                    )
                    val currentMenu = menuViewModel.weeklyMenu.value
                    menuViewModel.cancelPendingRequests()
                    dailySaleViewModel.cancelNonTransactionalRequests()
                    foodBasketViewModel.cancelNonTransactionalRequests()
                    messagesViewModel.cancelPendingRequests()
                    profileViewModel.cancelPendingRequests()

                    coroutineScope.launch {
                        try {
                            val outcome = authRepo.logoutDetailed(currentMenu)
                            if (outcome.serverConfirmed) {
                                Toast.makeText(context, "خروج از حساب کاربری با موفقیت انجام شد.", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "خروج در سمت سرور تأیید نشد؛ نشست محلی به‌طور کامل پاک‌سازی گردید.", Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Exception) {
                            AppLogger.logError("Logout", "Logout request failed", e, operation = "HandleLogoutException", errorCategory = "LOGOUT_UNHANDLED_EXCEPTION")
                            Toast.makeText(context, "خروج در سمت سرور با خطا مواجه شد؛ نشست محلی به‌طور کامل پاک‌سازی گردید.", Toast.LENGTH_LONG).show()
                        } finally {
                            purgeAllLocalSessionState("user_logout")
                            isLoggingOut = false
                        }
                    }
                }
            }
        }
        val onReservationTabClick = remember {
            {
                selectedBottomTab = TAB_RESERVATION
                AppLogger.logAction("Switched to Reservation tab")
            }
        }
        val onDailySaleTabClick = remember {
            {
                selectedBottomTab = TAB_DAILY_SALE
                AppLogger.logAction("Switched to Daily Sale tab")
            }
        }
        val onFoodBasketTabClick = remember {
            {
                selectedBottomTab = TAB_FOOD_BASKET
                AppLogger.logAction("Switched to Food Basket tab")
            }
        }
        val onMessagesTabClick = remember(messagesViewModel) {
            {
                selectedBottomTab = TAB_MESSAGES
                messagesViewModel.loadMessages()
                AppLogger.logAction("Switched to Messages tab")
            }
        }
        val onSettingsTabClick = remember {
            {
                selectedBottomTab = TAB_SETTINGS
                AppLogger.logAction("Switched to Settings tab")
            }
        }

        BackHandler {
            AppLogger.logAction("System Back pressed (tab=$selectedBottomTab, blocking=$isMandatoryBlocking)")
            if (isMandatoryBlocking) {
                handleLogout()
            } else if (selectedBottomTab != TAB_RESERVATION) {
                selectedBottomTab = TAB_RESERVATION
            } else {
                handleLogout()
            }
        }

        PersianRtlLayout {
            Scaffold(
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ) {
                        NavigationBarItem(
                            selected = selectedBottomTab == TAB_RESERVATION,
                            onClick = onReservationTabClick,
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.RestaurantMenu,
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    text = "رزرو غذا",
                                    fontSize = 10.sp,
                                    fontWeight = if (selectedBottomTab == TAB_RESERVATION) FontWeight.Bold else FontWeight.Normal,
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
                            modifier = Modifier.testTag("nav_tab_reservation")
                        )

                        NavigationBarItem(
                            selected = selectedBottomTab == TAB_DAILY_SALE,
                            onClick = onDailySaleTabClick,
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.Storefront,
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    text = "روزفروش",
                                    fontSize = 10.sp,
                                    fontWeight = if (selectedBottomTab == TAB_DAILY_SALE) FontWeight.Bold else FontWeight.Normal,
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
                            modifier = Modifier.testTag("nav_tab_daily_sale")
                        )

                        NavigationBarItem(
                            selected = selectedBottomTab == TAB_FOOD_BASKET,
                            onClick = onFoodBasketTabClick,
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.ShoppingBasket,
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    text = "سبد غذایی",
                                    fontSize = 10.sp,
                                    fontWeight = if (selectedBottomTab == TAB_FOOD_BASKET) FontWeight.Bold else FontWeight.Normal,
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
                            modifier = Modifier.testTag("nav_tab_food_basket")
                        )

                        NavigationBarItem(
                            selected = selectedBottomTab == TAB_MESSAGES,
                            onClick = onMessagesTabClick,
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (messagesState.unreadCount > 0) {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.error,
                                                contentColor = Color.White
                                            ) {
                                                Text(messagesState.unreadCount.toString())
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Mail,
                                        contentDescription = null
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = "پیام‌ها",
                                    fontSize = 10.sp,
                                    fontWeight = if (selectedBottomTab == TAB_MESSAGES) FontWeight.Bold else FontWeight.Normal,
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
                            modifier = Modifier.testTag("nav_tab_messages")
                        )

                        NavigationBarItem(
                            selected = selectedBottomTab == TAB_SETTINGS,
                            onClick = onSettingsTabClick,
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    text = "تنظیمات",
                                    fontSize = 10.sp,
                                    fontWeight = if (selectedBottomTab == TAB_SETTINGS) FontWeight.Bold else FontWeight.Normal,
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
                            modifier = Modifier.testTag("nav_tab_settings")
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            ) { paddingValues ->
                when (selectedBottomTab) {
                    TAB_RESERVATION -> {
                        if (isMandatoryBlocking) {
                            MessagesScreen(
                                viewModel = messagesViewModel,
                                isBlockingMode = true,
                                onNavigateBack = null,
                                onUnlockedSuccess = {
                                    AppLogger.logInfo("Navigation", "MessagesUnlocked", "Reservation unlocked from blocking MessagesScreen")
                                    activeSession = activeSession?.copy(hasUnreadMessages = false)
                                    menuViewModel.clearUnreadBlocked()
                                    menuViewModel.loadInitialMenu()
                                    selectedBottomTab = TAB_RESERVATION
                                },
                                avatarBytes = profileAvatarBytes,
                                onOpenProfile = {
                                    profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value)
                                },
                                onLogout = handleLogout,
                                isLoggingOut = isLoggingOut || isAnyTransactionInProgress,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues)
                            )
                        } else {
                            MenuScreen(
                                userSession = session,
                                viewModel = menuViewModel,
                                onLogout = handleLogout,
                                isLoggingOut = isLoggingOut || isAnyTransactionInProgress,
                                profileAvatarBytes = profileAvatarBytes,
                                onOpenProfile = {
                                    profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value)
                                },
                                onOpenSurveyWebView = { url ->
                                    AppLogger.logAction("Opening in-app Survey WebView")
                                    activeSurveyUrl = url
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues)
                            )
                        }
                    }
                    TAB_DAILY_SALE -> {
                        if (isMandatoryBlocking) {
                            MessagesScreen(
                                viewModel = messagesViewModel,
                                isBlockingMode = true,
                                onNavigateBack = null,
                                onUnlockedSuccess = {
                                    AppLogger.logInfo("Navigation", "MessagesUnlocked", "DailySale unlocked from blocking MessagesScreen")
                                    activeSession = activeSession?.copy(hasUnreadMessages = false)
                                    menuViewModel.clearUnreadBlocked()
                                    menuViewModel.loadInitialMenu()
                                    dailySaleViewModel.refreshPage()
                                    selectedBottomTab = TAB_DAILY_SALE
                                },
                                avatarBytes = profileAvatarBytes,
                                onOpenProfile = {
                                    profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value)
                                },
                                onLogout = handleLogout,
                                isLoggingOut = isLoggingOut || isAnyTransactionInProgress,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues)
                            )
                        } else {
                            DailySaleScreen(
                                viewModel = dailySaleViewModel,
                                onLogout = handleLogout,
                                isLoggingOut = isLoggingOut || isBasketTransactionInProgress,
                                profileAvatarBytes = profileAvatarBytes,
                                onOpenProfile = {
                                    profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value)
                                },
                                onOpenMessagesTab = {
                                    selectedBottomTab = TAB_MESSAGES
                                    messagesViewModel.loadMessages()
                                },
                                onOpenSurveyWebView = { url ->
                                    AppLogger.logAction("Opening in-app Survey WebView from DailySale")
                                    activeSurveyUrl = url
                                },
                                onReloginRequired = {
                                    purgeAllLocalSessionState("daily_sale_session_expired")
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues)
                            )
                        }
                    }
                    TAB_FOOD_BASKET -> {
                        if (isMandatoryBlocking) {
                            MessagesScreen(
                                viewModel = messagesViewModel,
                                isBlockingMode = true,
                                onNavigateBack = null,
                                onUnlockedSuccess = {
                                    AppLogger.logInfo("Navigation", "MessagesUnlocked", "FoodBasket unlocked from blocking MessagesScreen")
                                    activeSession = activeSession?.copy(hasUnreadMessages = false)
                                    menuViewModel.clearUnreadBlocked()
                                    menuViewModel.loadInitialMenu()
                                    foodBasketViewModel.refreshPage()
                                    selectedBottomTab = TAB_FOOD_BASKET
                                },
                                avatarBytes = profileAvatarBytes,
                                onOpenProfile = {
                                    profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value)
                                },
                                onLogout = handleLogout,
                                isLoggingOut = isLoggingOut || isAnyTransactionInProgress,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues)
                            )
                        } else {
                            FoodBasketScreen(
                                viewModel = foodBasketViewModel,
                                onLogout = handleLogout,
                                isLoggingOut = isLoggingOut || isDailySaleTransactionInProgress,
                                profileAvatarBytes = profileAvatarBytes,
                                onOpenProfile = {
                                    profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value)
                                },
                                onOpenMessagesTab = {
                                    selectedBottomTab = TAB_MESSAGES
                                    messagesViewModel.loadMessages()
                                },
                                onOpenSurveyWebView = { url ->
                                    AppLogger.logAction("Opening in-app Survey WebView from FoodBasket")
                                    activeSurveyUrl = url
                                },
                                onReloginRequired = {
                                    purgeAllLocalSessionState("food_basket_session_expired")
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(paddingValues)
                            )
                        }
                    }
                    TAB_MESSAGES -> MessagesScreen(
                        viewModel = messagesViewModel,
                        isBlockingMode = isMandatoryBlocking,
                        onNavigateBack = if (!isMandatoryBlocking) { { selectedBottomTab = TAB_RESERVATION } } else null,
                        onUnlockedSuccess = {
                            AppLogger.logInfo("Navigation", "MessagesUnlocked", "Reservation unlocked from Messages tab")
                            activeSession = activeSession?.copy(hasUnreadMessages = false)
                            menuViewModel.clearUnreadBlocked()
                            menuViewModel.loadInitialMenu()
                            selectedBottomTab = TAB_RESERVATION
                        },
                        avatarBytes = profileAvatarBytes,
                        onOpenProfile = {
                            profileViewModel.openProfile(session, menuViewModel.weeklyMenu.value)
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues)
                    )
                    TAB_SETTINGS -> SettingsScreen(
                        currentThemeMode = currentThemeMode,
                        onThemeChanged = onThemeChanged,
                        onNavigateBack = { selectedBottomTab = TAB_RESERVATION },
                        onCheckForUpdates = { updateViewModel.checkForUpdates(isManual = true) },
                        isCheckingForUpdates = isCheckingUpdates,
                        onSecuritySettingsChanged = {
                            authViewModel.syncCredentialState(initialLoad = false)
                        },
                        onLocalStudentOnlyChanged = onLocalStudentOnlyChanged,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues)
                    )
                }
            }
        }

        if (isProfileSheetOpen) {
            ProfileModalSheet(
                profileState = profileState,
                avatarBytes = profileAvatarBytes,
                onDismiss = { profileViewModel.closeProfile() },
                onRefresh = {
                    profileViewModel.refreshProfile(session, menuViewModel.weeklyMenu.value)
                },
                onRelogin = {
                    purgeAllLocalSessionState("profile_session_expired_relogin")
                },
                onOpenUnreadMessages = {
                    profileViewModel.closeProfile()
                    selectedBottomTab = TAB_MESSAGES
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
                    activeSession = activeSession?.copy(hasMandatorySurvey = false)
                    menuViewModel.loadInitialMenu()
                    messagesViewModel.loadMessages()
                    if (selectedBottomTab == TAB_FOOD_BASKET) {
                        foodBasketViewModel.refreshPage()
                    } else if (selectedBottomTab == TAB_DAILY_SALE) {
                        dailySaleViewModel.refreshPage()
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    // Render In-App Update Dialog when a newer release is detected
    updateInfo?.let { info ->
        UpdateDialog(
            updateInfo = info,
            onDismiss = { updateViewModel.dismissUpdateDialog() }
        )
    }

    // Render User Notification for Manual Check (e.g. app is up to date)
    userStatus?.let { status ->
        UpdateStatusDialog(
            status = status,
            onDismiss = { updateViewModel.dismissUserMessage() }
        )
    }
}
