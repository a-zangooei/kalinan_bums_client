package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.Immutable
import com.example.data.captcha.solver.CaptchaResult
import com.example.data.captcha.solver.CaptchaSolver
import com.example.data.captcha.solver.MlKitCaptchaSolver
import com.example.data.captcha.solver.OcrDiagnosticReport
import com.example.data.captcha.solver.OcrModuleController
import com.example.data.local.EncryptedSessionStore
import com.example.data.local.PersistedSessionMeta
import com.example.data.local.SessionPersistence
import com.example.data.local.UserPreferences
import com.example.data.local.nutrition.AccountProfileEntity
import com.example.data.local.nutrition.FoodNormalizationUtil
import com.example.data.local.nutrition.RoomNutritionRepository
import com.example.data.logger.AppLogger
import com.example.data.logger.LogEntry
import com.example.data.logger.LogLevel
import com.example.data.model.LoginPageState
import com.example.data.model.UserSession
import com.example.data.network.CullinanHttpClient
import com.example.data.repository.AuthRepository
import com.example.data.repository.SessionValidationOutcome
import com.example.data.security.BiometricAuthenticator
import com.example.data.security.BiometricCapabilityChecker
import com.example.data.security.BiometricHelper
import com.example.widget.WidgetUpdateDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Immutable
data class OfflineViewerSession(
    val accountUsername: String,
    val studentDisplayName: String,
    val lastOnlineSyncAtMs: Long
)

sealed interface SessionRestoreState {
    data object Checking : SessionRestoreState
    data class BiometricRequired(
        val session: UserSession,
        val isDeviceSecurityUnavailable: Boolean = false,
        val errorMessage: String? = null
    ) : SessionRestoreState
    data class Restored(val session: UserSession) : SessionRestoreState
    data class NetworkError(val message: String, val isSslError: Boolean = false) : SessionRestoreState
    data class RequiresLogin(val noticeMessage: String? = null) : SessionRestoreState
}

class AuthViewModel(
    application: Application,
    private val authRepository: AuthRepository,
    private val userPrefs: UserPreferences,
    private val biometricCapabilityChecker: BiometricCapabilityChecker,
    private val captchaSolverFactory: () -> CaptchaSolver = { MlKitCaptchaSolver(appContext = application) },
    private val ocrModuleAvailabilityChecker: suspend () -> Boolean = {
        OcrModuleController.isModuleReadyForSolve(application)
    },
    private val sessionStore: SessionPersistence = EncryptedSessionStore.getInstance(application),
    nutritionRepository: RoomNutritionRepository? = null
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application,
        AuthRepository(),
        UserPreferences(application),
        BiometricCapabilityChecker { BiometricHelper.canAuthenticate(it) }
    )

    constructor(application: Application, authRepository: AuthRepository) : this(
        application,
        authRepository,
        UserPreferences(application),
        BiometricCapabilityChecker { BiometricHelper.canAuthenticate(it) }
    )

    constructor(
        application: Application,
        authRepository: AuthRepository,
        userPrefs: UserPreferences
    ) : this(
        application,
        authRepository,
        userPrefs,
        BiometricCapabilityChecker { BiometricHelper.canAuthenticate(it) }
    )

    private var attachedNutritionRepository: RoomNutritionRepository? = nutritionRepository
    private var profilesCollectJob: Job? = null

    private val _offlineProfiles = MutableStateFlow<List<AccountProfileEntity>>(emptyList())
    val offlineProfiles: StateFlow<List<AccountProfileEntity>> = _offlineProfiles.asStateFlow()

    private val _offlineSession = MutableStateFlow<OfflineViewerSession?>(null)
    val offlineSession: StateFlow<OfflineViewerSession?> = _offlineSession.asStateFlow()

    private val _isEncryptionAvailable = MutableStateFlow(userPrefs.isEncryptionAvailable)
    val isEncryptionAvailable: StateFlow<Boolean> = _isEncryptionAvailable.asStateFlow()

    private val _rememberMe = MutableStateFlow(userPrefs.isEncryptionAvailable && userPrefs.rememberMe)
    val rememberMe: StateFlow<Boolean> = _rememberMe.asStateFlow()

    private val _requiresBiometricUnlock = MutableStateFlow(false)
    val requiresBiometricUnlock: StateFlow<Boolean> = _requiresBiometricUnlock.asStateFlow()

    private val _biometricUnavailableWhileLocked = MutableStateFlow(false)
    val biometricUnavailableWhileLocked: StateFlow<Boolean> = _biometricUnavailableWhileLocked.asStateFlow()

    private val _canQuickFillSavedCredentials = MutableStateFlow(false)
    val canQuickFillSavedCredentials: StateFlow<Boolean> = _canQuickFillSavedCredentials.asStateFlow()

    private val _username = MutableStateFlow("")
    val username: StateFlow<String> = _username.asStateFlow()

    private val _password = MutableStateFlow("")
    val password: StateFlow<String> = _password.asStateFlow()

    private val _isPasswordVisible = MutableStateFlow(false)
    val isPasswordVisible: StateFlow<Boolean> = _isPasswordVisible.asStateFlow()

    private val _captchaInput = MutableStateFlow("")
    val captchaInput: StateFlow<String> = _captchaInput.asStateFlow()

    private val _pageState = MutableStateFlow(LoginPageState())
    val pageState: StateFlow<LoginPageState> = _pageState.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isCaptchaRefreshing = MutableStateFlow(false)
    val isCaptchaRefreshing: StateFlow<Boolean> = _isCaptchaRefreshing.asStateFlow()

    private val _isAutoCaptchaEnabled = MutableStateFlow(userPrefs.isAutoCaptchaEnabled)
    val isAutoCaptchaEnabled: StateFlow<Boolean> = _isAutoCaptchaEnabled.asStateFlow()

    private val _isSolvingCaptcha = MutableStateFlow(false)
    val isSolvingCaptcha: StateFlow<Boolean> = _isSolvingCaptcha.asStateFlow()

    private val _isCaptchaAutoFilled = MutableStateFlow(false)
    val isCaptchaAutoFilled: StateFlow<Boolean> = _isCaptchaAutoFilled.asStateFlow()

    private val _captchaSoftMessage = MutableStateFlow<String?>(null)
    val captchaSoftMessage: StateFlow<String?> = _captchaSoftMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _sessionNoticeMessage = MutableStateFlow<String?>(null)
    val sessionNoticeMessage: StateFlow<String?> = _sessionNoticeMessage.asStateFlow()

    private val _isSslError = MutableStateFlow(false)
    val isSslError: StateFlow<Boolean> = _isSslError.asStateFlow()

    val isCompatibilityModeActive: StateFlow<Boolean> = CullinanHttpClient.isCompatibilityModeActive

    private val _sessionRestoreState = MutableStateFlow<SessionRestoreState>(
        if (sessionStore.hasRestorableSession()) {
            SessionRestoreState.Checking
        } else {
            SessionRestoreState.RequiresLogin(noticeMessage = null)
        }
    )
    val sessionRestoreState: StateFlow<SessionRestoreState> = _sessionRestoreState.asStateFlow()

    private var restoreSessionJob: Job? = null
    private var loadPageJob: Job? = null
    private var refreshCaptchaJob: Job? = null
    private var captchaSolveJob: Job? = null
    private var captchaImageVersion: Long = 0L
    private var processedCaptchaVersion: Long = -1L
    private var cachedCaptchaSolver: CaptchaSolver? = null
    private var isBiometricUnlockedForCurrentForm: Boolean = false
    private var suppressAutoFillAfterLogout: Boolean = false

    init {
        CullinanHttpClient.attachSessionPersistence(sessionStore)
        syncCredentialState(initialLoad = true)
        attachedNutritionRepository?.let { attachNutritionRepository(it) }
        val hasRestorable = sessionStore.hasRestorableSession()
        AppLogger.logDebug(
            "AuthViewModel",
            "Init",
            "AuthViewModel initialized (hasRestorableSession=$hasRestorable, rememberMe=${_rememberMe.value}, encryptionAvailable=${_isEncryptionAvailable.value}, biometricRequired=${_requiresBiometricUnlock.value}, failClosedUnavailable=${_biometricUnavailableWhileLocked.value}, autoCaptchaEnabled=${_isAutoCaptchaEnabled.value})"
        )
        if (hasRestorable) {
            attemptSessionRestore()
        } else {
            loadLoginPage()
        }
    }

    fun attachNutritionRepository(repository: RoomNutritionRepository) {
        if (attachedNutritionRepository === repository && profilesCollectJob?.isActive == true) {
            return
        }
        attachedNutritionRepository = repository
        profilesCollectJob?.cancel()
        profilesCollectJob = viewModelScope.launch {
            repository.observeAllProfiles().collect { profiles ->
                _offlineProfiles.value = profiles
            }
        }
    }

    fun enterOfflineMode(accountUsername: String? = null): Boolean {
        val currentRestore = _sessionRestoreState.value
        if (currentRestore is SessionRestoreState.BiometricRequired) {
            return false
        }
        val profiles = _offlineProfiles.value
        if (profiles.isEmpty()) return false

        val normalizedRequested = accountUsername?.let { FoodNormalizationUtil.normalizeAccountUsername(it) }
            ?.takeIf { it.isNotBlank() }
        val preferredStored = FoodNormalizationUtil.normalizeAccountUsername(userPrefs.lastActiveNutritionUsername)
            .takeIf { it.isNotBlank() }

        val targetProfile = profiles.firstOrNull { it.accountUsername == normalizedRequested }
            ?: profiles.firstOrNull { it.accountUsername == preferredStored }
            ?: profiles.first()

        loadPageJob?.cancel()
        refreshCaptchaJob?.cancel()
        restoreSessionJob?.cancel()
        cancelCaptchaSolveAndClearStatus(clearSoftMessage = true)
        _isLoading.value = false

        userPrefs.lastActiveNutritionUsername = targetProfile.accountUsername
        _offlineSession.value = OfflineViewerSession(
            accountUsername = targetProfile.accountUsername,
            studentDisplayName = targetProfile.studentDisplayName,
            lastOnlineSyncAtMs = targetProfile.lastOnlineSyncAtMs
        )
        WidgetUpdateDispatcher.dispatchUpdate(getApplication())
        AppLogger.logInfo("AuthViewModel", "OfflineModeEntered", "Entered offline nutrition viewer mode")
        return true
    }

    fun exitOfflineMode(forceLoginScreen: Boolean = false) {
        if (_offlineSession.value == null) return
        _offlineSession.value = null
        AppLogger.logInfo("AuthViewModel", "OfflineModeExited", "Exited offline viewer mode")
        if (forceLoginScreen || !sessionStore.hasRestorableSession()) {
            loadLoginPage()
        } else {
            attemptSessionRestore()
        }
    }

    fun toggleCompatibilityMode() {
        val current = CullinanHttpClient.isCompatibilityModeActive.value
        val next = !current
        userPrefs.updateCompatibilityModeFromUser(next)
        AppLogger.logAction("Login SSL Compatibility toggled", "enabled=$next")
        when (_sessionRestoreState.value) {
            is SessionRestoreState.RequiresLogin -> loadLoginPage()
            is SessionRestoreState.NetworkError -> retrySessionRestore()
            else -> Unit
        }
    }

    fun attemptSessionRestore() {
        if (_sessionRestoreState.value is SessionRestoreState.Restored) return
        if (restoreSessionJob?.isActive == true) return
        if (!sessionStore.hasRestorableSession()) {
            sessionStore.clearSession()
            _sessionRestoreState.value = SessionRestoreState.RequiresLogin(noticeMessage = null)
            loadLoginPage()
            return
        }

        // Never invoke fetchLoginPage() while checking a persisted session (would clear cookies/MasterPageTracker)
        loadPageJob?.cancel()
        refreshCaptchaJob?.cancel()
        cancelCaptchaSolveAndClearStatus(clearSoftMessage = true)
        _sessionRestoreState.value = SessionRestoreState.Checking

        restoreSessionJob = viewModelScope.launch {
            val savedMeta = sessionStore.loadSessionMeta()
            when (val outcome = authRepository.validatePersistedSession(savedMeta)) {
                is SessionValidationOutcome.NoSession -> {
                    sessionStore.clearSession()
                    _sessionRestoreState.value = SessionRestoreState.RequiresLogin(noticeMessage = null)
                    loadLoginPage()
                }
                is SessionValidationOutcome.Valid -> {
                    val session = outcome.session
                    val resolvedUser = FoodNormalizationUtil.normalizeAccountUsername(
                        savedMeta?.username?.ifBlank { session.studentNumber } ?: session.studentNumber
                    )
                    if (resolvedUser.isNotBlank()) {
                        userPrefs.lastActiveNutritionUsername = resolvedUser
                        WidgetUpdateDispatcher.dispatchUpdate(getApplication())
                        viewModelScope.launch {
                            runCatching { attachedNutritionRepository?.ensureDefaultTagsSeeded(resolvedUser) }
                        }
                    }
                    sessionStore.updateStudentMetadata(session.studentName, session.studentNumber)
                    if (userPrefs.isBiometricLockEnabled) {
                        val canAuth = biometricCapabilityChecker.canAuthenticate(getApplication())
                        _sessionRestoreState.value = SessionRestoreState.BiometricRequired(
                            session = session,
                            isDeviceSecurityUnavailable = !canAuth
                        )
                        AppLogger.logInfo(
                            "AuthViewModel",
                            "SessionRestoreBiometricGate",
                            "Validated session requires biometric unlock (canAuth=$canAuth)"
                        )
                    } else {
                        _offlineSession.value = null
                        _sessionRestoreState.value = SessionRestoreState.Restored(session)
                        AppLogger.logInfo(
                            "AuthViewModel",
                            "SessionRestoreCompleted",
                            "Persisted session restored directly (unread=${session.hasUnreadMessages}, survey=${session.hasMandatorySurvey})"
                        )
                    }
                }
                is SessionValidationOutcome.Expired -> {
                    CullinanHttpClient.clearLocalSession()
                    sessionStore.clearSession()
                    val reason = outcome.reason.ifBlank { "نشست قبلی شما منقضی شده است؛ لطفاً دوباره وارد شوید." }
                    _sessionRestoreState.value = SessionRestoreState.RequiresLogin(noticeMessage = reason)
                    _sessionNoticeMessage.value = reason
                    AppLogger.logInfo(
                        "AuthViewModel",
                        "SessionRestoreExpired",
                        "Persisted session rejected by server; cleared and returning to login"
                    )
                    loadLoginPage()
                }
                is SessionValidationOutcome.NetworkOrServerError -> {
                    // Keep persisted cookies intact for Retry
                    _sessionRestoreState.value = SessionRestoreState.NetworkError(
                        message = outcome.message,
                        isSslError = outcome.isSslError
                    )
                    AppLogger.logWarn(
                        component = "AuthViewModel",
                        operation = "SessionRestoreNetworkError",
                        message = "Temporary network/server failure during session validation (isSsl=${outcome.isSslError}); offering retry"
                    )
                }
            }
        }
    }

    fun retrySessionRestore() {
        val current = _sessionRestoreState.value
        if (current is SessionRestoreState.NetworkError || current is SessionRestoreState.Checking) {
            attemptSessionRestore()
        }
    }

    fun authenticateSessionRestoreWithBiometrics(authenticator: BiometricAuthenticator?) {
        val current = _sessionRestoreState.value as? SessionRestoreState.BiometricRequired ?: return
        if (!userPrefs.isBiometricLockEnabled) {
            _sessionRestoreState.value = SessionRestoreState.Restored(current.session)
            return
        }
        if (!biometricCapabilityChecker.canAuthenticate(getApplication())) {
            _sessionRestoreState.value = current.copy(
                isDeviceSecurityUnavailable = true,
                errorMessage = "قفل بیومتریک فعال است اما اثر انگشت یا قفل صفحه روی دستگاه در دسترس نیست."
            )
            return
        }
        if (authenticator == null) {
            _sessionRestoreState.value = current.copy(
                errorMessage = "امکان نمایش پنجره احراز هویت بیومتریک در این صفحه وجود ندارد."
            )
            return
        }
        authenticator.authenticate(
            title = "تأیید هویت برای ورود",
            subtitle = "نشست شما معتبر است. برای ورود به حساب کاربری، اثر انگشت یا قفل دستگاه را تأیید کنید.",
            onSuccess = {
                val latest = _sessionRestoreState.value
                if (latest is SessionRestoreState.BiometricRequired) {
                    if (userPrefs.isBiometricLockEnabled && !biometricCapabilityChecker.canAuthenticate(getApplication())) {
                        _sessionRestoreState.value = latest.copy(
                            isDeviceSecurityUnavailable = true,
                            errorMessage = "قفل بیومتریک در دسترس نیست؛ بازیابی نشست مسدود شد."
                        )
                    } else {
                        _sessionRestoreState.value = SessionRestoreState.Restored(latest.session)
                        AppLogger.logInfo("AuthViewModel", "SessionRestoreBiometricUnlocked", "Biometric unlock succeeded; entering active session")
                    }
                }
            },
            onError = { errMsg ->
                val latest = _sessionRestoreState.value
                if (latest is SessionRestoreState.BiometricRequired) {
                    _sessionRestoreState.value = latest.copy(errorMessage = errMsg)
                }
            },
            onCancelled = {
                val latest = _sessionRestoreState.value
                if (latest is SessionRestoreState.BiometricRequired) {
                    _sessionRestoreState.value = latest.copy(errorMessage = null)
                }
            }
        )
    }

    fun refreshBiometricRestoreState() {
        val current = _sessionRestoreState.value as? SessionRestoreState.BiometricRequired ?: return
        if (!userPrefs.isBiometricLockEnabled) {
            _sessionRestoreState.value = SessionRestoreState.Restored(current.session)
            return
        }
        val canAuth = biometricCapabilityChecker.canAuthenticate(getApplication())
        if (current.isDeviceSecurityUnavailable == canAuth) {
            _sessionRestoreState.value = current.copy(
                isDeviceSecurityUnavailable = !canAuth,
                errorMessage = if (canAuth) null else current.errorMessage
            )
        }
    }

    fun abandonRestoreAndGoToLogin() {
        restoreSessionJob?.cancel()
        restoreSessionJob = null
        CullinanHttpClient.clearLocalSession()
        sessionStore.clearSession()
        _sessionRestoreState.value = SessionRestoreState.RequiresLogin(noticeMessage = null)
        AppLogger.logInfo("AuthViewModel", "SessionRestoreAbandoned", "User chose to clear persisted session and open login screen")
        loadLoginPage()
    }

    fun updatePersistedStudentInfo(studentName: String, studentNumber: String) {
        sessionStore.updateStudentMetadata(studentName, studentNumber)
    }

    fun syncCredentialState(initialLoad: Boolean = false) {
        syncAutoCaptchaPreferenceState()
        val encryptionOk = userPrefs.isEncryptionAvailable
        _isEncryptionAvailable.value = encryptionOk
        if (!encryptionOk) {
            _rememberMe.value = false
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            _canQuickFillSavedCredentials.value = false
            isBiometricUnlockedForCurrentForm = false
            suppressAutoFillAfterLogout = false
            if (initialLoad) {
                _username.value = ""
                _password.value = ""
                _isPasswordVisible.value = false
            }
            return
        }

        val rem = userPrefs.rememberMe
        _rememberMe.value = rem

        if (!rem || !userPrefs.hasSavedCredentials()) {
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            _canQuickFillSavedCredentials.value = false
            isBiometricUnlockedForCurrentForm = false
            suppressAutoFillAfterLogout = false
            if (initialLoad) {
                _username.value = ""
                _password.value = ""
                _isPasswordVisible.value = false
            }
            return
        }

        val lockEnabled = userPrefs.isBiometricLockEnabled
        val canAuth = biometricCapabilityChecker.canAuthenticate(getApplication())

        if (lockEnabled) {
            _canQuickFillSavedCredentials.value = false
            if (!canAuth) {
                // Fail-closed: lock is ON, device auth unavailable -> NEVER auto-fill credentials
                _username.value = ""
                _password.value = ""
                _isPasswordVisible.value = false
                isBiometricUnlockedForCurrentForm = false
                _requiresBiometricUnlock.value = false
                _biometricUnavailableWhileLocked.value = true
            } else {
                _biometricUnavailableWhileLocked.value = false
                if (initialLoad || !isBiometricUnlockedForCurrentForm || _password.value.isEmpty()) {
                    _username.value = ""
                    _password.value = ""
                    _isPasswordVisible.value = false
                    isBiometricUnlockedForCurrentForm = false
                    _requiresBiometricUnlock.value = true
                }
            }
        } else {
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            if (suppressAutoFillAfterLogout) {
                _canQuickFillSavedCredentials.value = _password.value.isEmpty()
            } else {
                _canQuickFillSavedCredentials.value = false
                if (initialLoad || (_username.value.isBlank() && _password.value.isBlank())) {
                    _username.value = userPrefs.savedUsername
                    _password.value = userPrefs.savedPassword
                    _isPasswordVisible.value = false
                }
            }
        }
    }

    fun unlockWithBiometrics(authenticator: BiometricAuthenticator?) {
        if (!userPrefs.isEncryptionAvailable || !userPrefs.rememberMe || !userPrefs.hasSavedCredentials()) {
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            _isPasswordVisible.value = false
            isBiometricUnlockedForCurrentForm = false
            return
        }

        if (userPrefs.isBiometricLockEnabled && !biometricCapabilityChecker.canAuthenticate(getApplication())) {
            _username.value = ""
            _password.value = ""
            _isPasswordVisible.value = false
            isBiometricUnlockedForCurrentForm = false
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = true
            _errorMessage.value = "احراز هویت دستگاه در دسترس نیست؛ بازیابی رمز ذخیره‌شده مسدود شد."
            return
        }

        if (authenticator == null) {
            onBiometricAuthError("امکان نمایش پنجره احراز هویت بیومتریک در این صفحه وجود ندارد.")
            return
        }

        authenticator.authenticate(
            title = "تأیید هویت امنیتی",
            subtitle = "برای استفاده از اطلاعات ورود ذخیره‌شده، هویت خود را با اثر انگشت یا رمز دستگاه تأیید کنید.",
            onSuccess = { unlockSavedCredentialsAfterBiometric() },
            onError = { errMsg -> onBiometricAuthError(errMsg) },
            onCancelled = { onBiometricAuthCancelled() }
        )
    }

    fun unlockSavedCredentialsAfterBiometric() {
        if (!userPrefs.isEncryptionAvailable || !userPrefs.rememberMe || !userPrefs.hasSavedCredentials()) {
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            _isPasswordVisible.value = false
            isBiometricUnlockedForCurrentForm = false
            return
        }
        if (userPrefs.isBiometricLockEnabled && !biometricCapabilityChecker.canAuthenticate(getApplication())) {
            _username.value = ""
            _password.value = ""
            _isPasswordVisible.value = false
            isBiometricUnlockedForCurrentForm = false
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = true
            _errorMessage.value = "احراز هویت دستگاه در دسترس نیست؛ بازیابی رمز ذخیره‌شده مسدود شد."
            return
        }
        _username.value = userPrefs.savedUsername
        _password.value = userPrefs.savedPassword
        // Password remains masked after unlock until user explicitly toggles visibility
        _isPasswordVisible.value = false
        isBiometricUnlockedForCurrentForm = true
        suppressAutoFillAfterLogout = false
        _requiresBiometricUnlock.value = false
        _biometricUnavailableWhileLocked.value = false
        _canQuickFillSavedCredentials.value = false
        _errorMessage.value = null
        AppLogger.logInfo("AuthViewModel", "BiometricUnlockSuccess", "Populated saved credentials after biometric verification")
    }

    fun onBiometricAuthCancelled() {
        _isPasswordVisible.value = false
        if (userPrefs.isBiometricLockEnabled && !isBiometricUnlockedForCurrentForm) {
            _username.value = ""
            _password.value = ""
            val canAuth = biometricCapabilityChecker.canAuthenticate(getApplication())
            val hasSaved = userPrefs.isEncryptionAvailable && userPrefs.rememberMe && userPrefs.hasSavedCredentials()
            _requiresBiometricUnlock.value = hasSaved && canAuth
            _biometricUnavailableWhileLocked.value = hasSaved && !canAuth
        }
        AppLogger.logInfo("AuthViewModel", "BiometricUnlockCancelled", "Biometric unlock cancelled by user; credentials remain locked")
    }

    fun onBiometricAuthError(message: String) {
        _isPasswordVisible.value = false
        if (userPrefs.isBiometricLockEnabled && !isBiometricUnlockedForCurrentForm) {
            _username.value = ""
            _password.value = ""
        }
        _errorMessage.value = message
    }

    fun clearSavedCredentialsForRecovery() {
        userPrefs.clearCredentials()
        userPrefs.isBiometricLockEnabled = false
        _rememberMe.value = false
        _username.value = ""
        _password.value = ""
        _isPasswordVisible.value = false
        isBiometricUnlockedForCurrentForm = false
        suppressAutoFillAfterLogout = false
        _requiresBiometricUnlock.value = false
        _biometricUnavailableWhileLocked.value = false
        _canQuickFillSavedCredentials.value = false
        _errorMessage.value = null
        AppLogger.logInfo("AuthViewModel", "BiometricRecoveryWipe", "Cleared saved credentials and reset biometric lock for recovery")
    }

    fun refillSavedCredentialsAfterLogout() {
        if (!userPrefs.isEncryptionAvailable || !userPrefs.rememberMe || !userPrefs.hasSavedCredentials()) {
            _canQuickFillSavedCredentials.value = false
            return
        }
        if (userPrefs.isBiometricLockEnabled) {
            // Never bypass biometric lock
            syncCredentialState(initialLoad = false)
            return
        }
        _username.value = userPrefs.savedUsername
        _password.value = userPrefs.savedPassword
        _isPasswordVisible.value = false
        suppressAutoFillAfterLogout = false
        _canQuickFillSavedCredentials.value = false
        _errorMessage.value = null
        _isSslError.value = false
    }

    fun togglePasswordVisibility() {
        _isPasswordVisible.value = !_isPasswordVisible.value
    }

    fun setPasswordVisible(visible: Boolean) {
        _isPasswordVisible.value = visible
    }

    fun onUsernameChange(newVal: String) {
        _username.value = newVal
        suppressAutoFillAfterLogout = false
        _canQuickFillSavedCredentials.value = false
        _errorMessage.value = null
        _isSslError.value = false
    }

    fun onPasswordChange(newVal: String) {
        _password.value = newVal
        suppressAutoFillAfterLogout = false
        _canQuickFillSavedCredentials.value = false
        _errorMessage.value = null
        _isSslError.value = false
    }

    fun onCaptchaChange(newVal: String) {
        // Enforce max 4 digits and treat manual edits as user intent
        val digitsOnly = newVal.filter { it.isDigit() }.take(4)
        if (digitsOnly.isNotEmpty()) {
            captchaSolveJob?.cancel()
            captchaSolveJob = null
            _isSolvingCaptcha.value = false
        }
        _captchaInput.value = digitsOnly
        _isCaptchaAutoFilled.value = false
        _captchaSoftMessage.value = null
        _errorMessage.value = null
        _isSslError.value = false
    }

    fun toggleRememberMe() {
        if (!userPrefs.isEncryptionAvailable) {
            _rememberMe.value = false
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            _canQuickFillSavedCredentials.value = false
            _isPasswordVisible.value = false
            _errorMessage.value = "رمزنگاری امن سخت‌افزاری روی این دستگاه در دسترس نیست؛ گزینه «مرا به خاطر بسپار» غیرفعال است."
            return
        }
        val next = !_rememberMe.value
        _rememberMe.value = next
        userPrefs.rememberMe = next
        AppLogger.logInfo("AuthViewModel", "RememberMeToggled", "rememberMe=$next")
        if (!next) {
            userPrefs.clearCredentials()
            isBiometricUnlockedForCurrentForm = false
            suppressAutoFillAfterLogout = false
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            _canQuickFillSavedCredentials.value = false
            _isPasswordVisible.value = false
        }
    }

    fun loadLoginPage(preserveNoticeMessage: String? = null) {
        loadPageJob?.cancel()
        refreshCaptchaJob?.cancel()
        cancelCaptchaSolveAndClearStatus(clearSoftMessage = true)
        captchaImageVersion++
        AppLogger.logInfo("AuthViewModel", "LoadLoginPage", "Loading initial Login.aspx state and captcha")
        loadPageJob = viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = preserveNoticeMessage
            _isSslError.value = false
            val result = authRepository.fetchLoginPage()
            result.onSuccess { state ->
                _pageState.value = state
                _captchaInput.value = ""
                _isCaptchaAutoFilled.value = false
                _captchaSoftMessage.value = null
                _isSslError.value = false
                val imageBytes = state.captchaBytes
                if (imageBytes != null && imageBytes.isNotEmpty()) {
                    captchaImageVersion++
                    maybeSolveCaptcha(imageBytes, captchaImageVersion)
                }
                AppLogger.logInfo(
                    "AuthViewModel",
                    "LoadLoginPageSuccess",
                    "Login page ready (hasCaptcha=${state.captchaBytes != null}, pemLen=${state.publicKeyPem.length})"
                )
            }.onFailure { error ->
                val isSsl = com.example.data.network.NetworkErrorMapper.isSslHandshakeFailure(error)
                val msg = com.example.data.network.NetworkErrorMapper.toUserFriendlyMessage(
                    error,
                    "خطا در برقراری ارتباط با سرور سامانه تغذیه"
                )
                _isSslError.value = isSsl
                _errorMessage.value = msg
                AppLogger.logError("AuthViewModel", "LoadLoginPage failed: $msg", error, operation = "LoadLoginPageFailure", errorCategory = if (isSsl) "LOGIN_PAGE_SSL_ERROR" else "LOGIN_PAGE_FETCH_ERROR")
            }
            _isLoading.value = false
        }
    }

    fun refreshCaptcha() {
        refreshCaptchaJob?.cancel()
        cancelCaptchaSolveAndClearStatus(clearSoftMessage = true)
        captchaImageVersion++
        AppLogger.logInfo("AuthViewModel", "RefreshCaptcha", "Refreshing captcha image")
        refreshCaptchaJob = viewModelScope.launch {
            _isCaptchaRefreshing.value = true
            try {
                val result = authRepository.refreshCaptcha()
                result.onSuccess { bytes ->
                    _pageState.value = _pageState.value.copy(captchaBytes = bytes)
                    _captchaInput.value = ""
                    _isCaptchaAutoFilled.value = false
                    _captchaSoftMessage.value = null
                    _isSslError.value = false
                    captchaImageVersion++
                    AppLogger.logDebug("AuthViewModel", "RefreshCaptchaSuccess", "Captcha refreshed (${bytes.size} bytes)")
                    if (bytes.isNotEmpty()) {
                        maybeSolveCaptcha(bytes, captchaImageVersion)
                    }
                }.onFailure { error ->
                    val isSsl = com.example.data.network.NetworkErrorMapper.isSslHandshakeFailure(error)
                    _isSslError.value = isSsl
                    _errorMessage.value = com.example.data.network.NetworkErrorMapper.toUserFriendlyMessage(
                        error,
                        "دریافت تصویر کد امنیتی از سرور ناموفق بود"
                    )
                    AppLogger.logWarn(
                        component = "AuthViewModel",
                        operation = "RefreshCaptchaFailed",
                        message = "Captcha refresh failed: ${error.message}",
                        throwable = error,
                        errorCategory = if (isSsl) "CAPTCHA_SSL_FAILED" else "CAPTCHA_REFRESH_FAILED"
                    )
                }
            } finally {
                _isCaptchaRefreshing.value = false
            }
        }
    }

    fun login(onSuccess: (UserSession) -> Unit) {
        val user = _username.value.trim()
        val pass = _password.value.trim()
        val captcha = _captchaInput.value.trim()

        if (user.isEmpty()) {
            AppLogger.logWarn("AuthViewModel", "LoginValidationFailed", "Username empty", errorCategory = "VALIDATION_ERROR")
            _errorMessage.value = "لطفاً نام کاربری را وارد نمایید."
            return
        }
        if (pass.isEmpty()) {
            AppLogger.logWarn("AuthViewModel", "LoginValidationFailed", "Password empty", errorCategory = "VALIDATION_ERROR")
            _errorMessage.value = "لطفاً رمز عبور را وارد نمایید."
            return
        }
        if (captcha.isEmpty()) {
            AppLogger.logWarn("AuthViewModel", "LoginValidationFailed", "Captcha empty", errorCategory = "VALIDATION_ERROR")
            _errorMessage.value = "لطفاً کد امنیتی را وارد نمایید."
            return
        }

        AppLogger.logInfo("AuthViewModel", "LoginSubmitted", "Submitting login form (rememberMe=${_rememberMe.value}, captchaLen=${captcha.length})")
        cancelCaptchaSolveAndClearStatus(clearSoftMessage = true)
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            _sessionNoticeMessage.value = null
            _isSslError.value = false

            val result = authRepository.login(
                usernamePlain = user,
                passwordPlain = pass,
                captchaInput = captcha,
                pageState = _pageState.value
            )

            result.onSuccess { session ->
                // Persist active session cookies & minimal user metadata in encrypted storage
                // completely independently of Remember Me credential storage.
                val currentCookies = CullinanHttpClient.cookieJar.snapshotAllCookies()
                sessionStore.persistAuthenticatedSession(
                    cookies = currentCookies,
                    meta = PersistedSessionMeta(
                        username = user,
                        studentName = session.studentName,
                        studentNumber = session.studentNumber.ifBlank { user },
                        savedAtMs = System.currentTimeMillis()
                    )
                )

                val normalizedUser = FoodNormalizationUtil.normalizeAccountUsername(
                    user.ifBlank { session.studentNumber }
                )
                if (normalizedUser.isNotBlank()) {
                    userPrefs.lastActiveNutritionUsername = normalizedUser
                    WidgetUpdateDispatcher.dispatchUpdate(getApplication())
                    viewModelScope.launch {
                        runCatching { attachedNutritionRepository?.ensureDefaultTagsSeeded(normalizedUser) }
                    }
                }
                _offlineSession.value = null

                if (_rememberMe.value && userPrefs.isEncryptionAvailable) {
                    userPrefs.rememberMe = true
                    userPrefs.saveCredentials(user, pass)
                } else {
                    userPrefs.clearCredentials()
                }
                _username.value = ""
                _password.value = ""
                _isPasswordVisible.value = false
                _captchaInput.value = ""
                isBiometricUnlockedForCurrentForm = false
                suppressAutoFillAfterLogout = false
                _requiresBiometricUnlock.value = false
                _biometricUnavailableWhileLocked.value = false
                _canQuickFillSavedCredentials.value = false
                _isSslError.value = false
                _sessionRestoreState.value = SessionRestoreState.Restored(session)
                AppLogger.logInfo("AuthViewModel", "LoginSuccess", "Login succeeded (hasUnreadMessages=${session.hasUnreadMessages})")
                onSuccess(session)
            }.onFailure { error ->
                if (!_rememberMe.value || !userPrefs.isEncryptionAvailable) {
                    userPrefs.clearCredentials()
                }
                val isSsl = com.example.data.network.NetworkErrorMapper.isSslHandshakeFailure(error)
                val msg = com.example.data.network.NetworkErrorMapper.toUserFriendlyMessage(
                    error,
                    "ورود به سامانه با خطا مواجه شد"
                )
                _isSslError.value = isSsl
                _errorMessage.value = msg
                AppLogger.logWarn(
                    component = "AuthViewModel",
                    operation = "LoginFailure",
                    message = "Login rejected or failed: $msg; isSsl=$isSsl",
                    throwable = error,
                    errorCategory = if (isSsl) "LOGIN_SSL_FAILED" else "LOGIN_FAILED"
                )
                // Refresh captcha on server rejection as ASP.NET invalidates the previous captcha
                if (!isSsl) {
                    refreshCaptcha()
                }
            }

            _isLoading.value = false
        }
    }

    @JvmOverloads
    fun onLogout(expiredNotice: String? = null) {
        restoreSessionJob?.cancel()
        restoreSessionJob = null
        cancelCaptchaSolveAndClearStatus(clearSoftMessage = true)
        CullinanHttpClient.clearLocalSession()
        sessionStore.clearSession()
        _sessionRestoreState.value = SessionRestoreState.RequiresLogin(noticeMessage = expiredNotice)
        captchaImageVersion++
        _captchaInput.value = ""
        _errorMessage.value = null
        _sessionNoticeMessage.value = expiredNotice?.takeIf { it.isNotBlank() }
        _isSslError.value = false
        // Always clear transient in-memory credentials and password visibility on logout
        _username.value = ""
        _password.value = ""
        _isPasswordVisible.value = false
        isBiometricUnlockedForCurrentForm = false

        if (!_rememberMe.value || !userPrefs.isEncryptionAvailable) {
            userPrefs.clearCredentials()
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            _canQuickFillSavedCredentials.value = false
            suppressAutoFillAfterLogout = false
        } else if (userPrefs.isBiometricLockEnabled) {
            val canAuth = biometricCapabilityChecker.canAuthenticate(getApplication())
            val hasSaved = userPrefs.hasSavedCredentials()
            _requiresBiometricUnlock.value = hasSaved && canAuth
            _biometricUnavailableWhileLocked.value = hasSaved && !canAuth
            _canQuickFillSavedCredentials.value = false
            suppressAutoFillAfterLogout = false
        } else {
            val hasSaved = userPrefs.hasSavedCredentials()
            _requiresBiometricUnlock.value = false
            _biometricUnavailableWhileLocked.value = false
            suppressAutoFillAfterLogout = hasSaved
            _canQuickFillSavedCredentials.value = hasSaved
        }
        loadLoginPage()
    }

    fun clearError() {
        _errorMessage.value = null
        _isSslError.value = false
    }

    fun clearSessionNotice() {
        _sessionNoticeMessage.value = null
    }

    private fun syncAutoCaptchaPreferenceState() {
        val enabled = userPrefs.isAutoCaptchaEnabled
        val previouslyEnabled = _isAutoCaptchaEnabled.value
        _isAutoCaptchaEnabled.value = enabled
        if (!enabled) {
            captchaSolveJob?.cancel()
            captchaSolveJob = null
            _isSolvingCaptcha.value = false
            if (previouslyEnabled) {
                _captchaSoftMessage.value = null
            }
            return
        }
        val currentBytes = _pageState.value.captchaBytes
        if (currentBytes != null &&
            currentBytes.isNotEmpty() &&
            _captchaInput.value.isEmpty() &&
            processedCaptchaVersion != captchaImageVersion &&
            captchaSolveJob?.isActive != true
        ) {
            maybeSolveCaptcha(currentBytes, captchaImageVersion)
        }
    }

    private fun cancelCaptchaSolveAndClearStatus(clearSoftMessage: Boolean) {
        captchaSolveJob?.cancel()
        captchaSolveJob = null
        _isSolvingCaptcha.value = false
        _isCaptchaAutoFilled.value = false
        if (clearSoftMessage) {
            _captchaSoftMessage.value = null
        }
    }

    private fun getOrCreateCaptchaSolver(): CaptchaSolver {
        return cachedCaptchaSolver ?: captchaSolverFactory().also { cachedCaptchaSolver = it }
    }

    private fun maybeSolveCaptcha(imageBytes: ByteArray, version: Long) {
        val enabled = userPrefs.isAutoCaptchaEnabled
        _isAutoCaptchaEnabled.value = enabled
        if (!enabled || imageBytes.isEmpty()) {
            return
        }
        if (processedCaptchaVersion == version) {
            return
        }
        processedCaptchaVersion = version

        captchaSolveJob?.cancel()
        captchaSolveJob = viewModelScope.launch {
            _isSolvingCaptcha.value = true
            try {
                val moduleReady = try {
                    ocrModuleAvailabilityChecker()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    false
                }
                if (!isActive || version != captchaImageVersion) {
                    return@launch
                }
                if (!moduleReady) {
                    // Never trigger an implicit background OCR download on the login screen;
                    // disable auto-captcha and keep manual captcha entry ready.
                    if (userPrefs.isAutoCaptchaEnabled) {
                        userPrefs.isAutoCaptchaEnabled = false
                    }
                    _isAutoCaptchaEnabled.value = false
                    _isCaptchaAutoFilled.value = false
                    _captchaSoftMessage.value = null
                    AppLogger.logInfo(
                        "CaptchaOCR",
                        "AutoSolveSkippedModuleUnavailable",
                        "Auto captcha disabled because Play Services OCR module is not installed or GMS is unavailable"
                    )
                    return@launch
                }
                val outcome = getOrCreateCaptchaSolver().solveWithDiagnostics(imageBytes)
                if (!isActive || version != captchaImageVersion) {
                    return@launch
                }
                logCaptchaOcrOutcome(outcome.result, outcome.diagnostics)
                when (val result = outcome.result) {
                    is CaptchaResult.Success -> {
                        val validDigits = result.digits.filter { it.isDigit() }.take(4)
                        if (_captchaInput.value.isEmpty() && validDigits.length == 4) {
                            _captchaInput.value = validDigits
                            _isCaptchaAutoFilled.value = true
                            _captchaSoftMessage.value = null
                        }
                    }
                    is CaptchaResult.NotConfident,
                    is CaptchaResult.Error -> {
                        _isCaptchaAutoFilled.value = false
                        if (_captchaInput.value.isEmpty()) {
                            _captchaSoftMessage.value = CAPTCHA_SOLVE_FAILED_MESSAGE
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (version == captchaImageVersion) {
                    _isSolvingCaptcha.value = false
                }
            }
        }
    }

    private fun logCaptchaOcrOutcome(result: CaptchaResult, diag: OcrDiagnosticReport) {
        when (result) {
            is CaptchaResult.Success -> {
                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = LogLevel.INFO,
                        component = "CaptchaOCR",
                        operation = "AutoSolveSuccess",
                        durationMs = diag.elapsedMs,
                        message = "On-device captcha solved (stage=${diag.stage.name}, attempts=${diag.attemptCount}, elements=${diag.elementCount ?: -1}, elapsedMs=${diag.elapsedMs})"
                    )
                )
            }
            is CaptchaResult.NotConfident -> {
                val rejection = diag.lastRejectionCode ?: "UNSPECIFIED"
                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = LogLevel.WARN,
                        component = "CaptchaOCR",
                        operation = "AutoSolveNotConfident",
                        durationMs = diag.elapsedMs,
                        errorCategory = "CAPTCHA_OCR_$rejection",
                        message = "On-device captcha not confident (stage=${diag.stage.name}, reason=$rejection, attempts=${diag.attemptCount}, elements=${diag.elementCount ?: -1}, foundDigitsCount=${diag.extractedDigitCount ?: -1}, elapsedMs=${diag.elapsedMs})"
                    )
                )
            }
            is CaptchaResult.Error -> {
                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = LogLevel.WARN,
                        component = "CaptchaOCR",
                        operation = "AutoSolveError",
                        durationMs = diag.elapsedMs,
                        errorCategory = "CAPTCHA_OCR_${diag.stage.name}",
                        exceptionType = diag.exceptionType,
                        exceptionMessage = diag.causeChain,
                        message = "On-device captcha failed (stage=${diag.stage.name}, attempts=${diag.attemptCount}, mlKitErrorCode=${diag.mlKitErrorCode ?: "none"}, rejection=${diag.lastRejectionCode ?: "none"}, ex=${diag.exceptionType ?: "none"}, elapsedMs=${diag.elapsedMs})"
                    )
                )
            }
        }
    }

    override fun onCleared() {
        profilesCollectJob?.cancel()
        restoreSessionJob?.cancel()
        loadPageJob?.cancel()
        refreshCaptchaJob?.cancel()
        captchaSolveJob?.cancel()
        super.onCleared()
    }

    companion object {
        internal const val CAPTCHA_SOLVE_FAILED_MESSAGE = "تشخیص ممکن نشد، دستی وارد کنید"
    }
}
