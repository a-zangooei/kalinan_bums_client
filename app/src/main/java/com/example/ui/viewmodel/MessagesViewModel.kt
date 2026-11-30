package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.logger.AppLogger
import com.example.data.model.MessageItem
import com.example.data.model.MessagesPageState
import com.example.data.repository.MessageRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MessagesViewModel(
    application: Application,
    private val messageRepository: MessageRepository
) : AndroidViewModel(application) {

    constructor(application: Application) : this(application, MessageRepository())

    private val _pageState = MutableStateFlow(MessagesPageState(isLoading = false))
    val pageState: StateFlow<MessagesPageState> = _pageState.asStateFlow()

    private val _isReadingSerialized = MutableStateFlow(false)
    val isReadingSerialized: StateFlow<Boolean> = _isReadingSerialized.asStateFlow()

    private val _readingProgress = MutableStateFlow<String?>(null)
    val readingProgress: StateFlow<String?> = _readingProgress.asStateFlow()

    private val _selectedMessageDetail = MutableStateFlow<MessageItem?>(null)
    val selectedMessageDetail: StateFlow<MessageItem?> = _selectedMessageDetail.asStateFlow()

    private val _isDetailLoading = MutableStateFlow(false)
    val isDetailLoading: StateFlow<Boolean> = _isDetailLoading.asStateFlow()

    private val _userMessage = MutableStateFlow<String?>(null)
    val userMessage: StateFlow<String?> = _userMessage.asStateFlow()

    private val detailMutex = Mutex()
    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null
    private var detailJob: Job? = null
    private var markAllJob: Job? = null

    fun cancelPendingRequests() {
        loadJob?.cancel()
        loadMoreJob?.cancel()
        detailJob?.cancel()
        markAllJob?.cancel()
        loadJob = null
        loadMoreJob = null
        detailJob = null
        markAllJob = null
    }

    fun clearSession() {
        cancelPendingRequests()
        _pageState.value = MessagesPageState(isLoading = false)
        _isReadingSerialized.value = false
        _readingProgress.value = null
        _selectedMessageDetail.value = null
        _isDetailLoading.value = false
        _userMessage.value = null
    }

    fun loadMessages() {
        AppLogger.logInfo("MessagesViewModel", "LoadMessages", "Fetching MyMessage.aspx messages")
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _pageState.value = _pageState.value.copy(isLoading = true, isLoadingMore = false, errorMessage = null)
            val result = messageRepository.fetchMessagesPage()
            result.onSuccess { state ->
                _pageState.value = state
                AppLogger.logInfo(
                    "MessagesViewModel",
                    "LoadMessagesSuccess",
                    "Loaded ${state.messages.size} messages (unread=${state.unreadCount}, unlocked=${state.isReservationUnlocked}, hasNext=${state.hasNextPage})"
                )
            }.onFailure { error ->
                val msg = com.example.data.network.NetworkErrorMapper.toUserFriendlyMessage(
                    error,
                    "خطا در دریافت پیام‌ها از سرور"
                )
                _pageState.value = _pageState.value.copy(
                    isLoading = false,
                    errorMessage = msg
                )
                AppLogger.logError("MessagesViewModel", "LoadMessages failed: $msg", error, operation = "LoadMessagesError", errorCategory = "MESSAGES_LOAD_ERROR")
            }
        }
    }

    fun loadMoreMessages() {
        val current = _pageState.value
        if (current.isLoading || current.isLoadingMore || _isReadingSerialized.value || !current.hasNextPage) {
            return
        }

        AppLogger.logInfo(
            "MessagesViewModel",
            "LoadMoreMessages",
            "Loading next messages page (${current.nextPageEventArgument})"
        )

        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _pageState.value = _pageState.value.copy(isLoadingMore = true, errorMessage = null)
            detailMutex.withLock {
                val latestState = _pageState.value
                val result = messageRepository.fetchNextMessagesPage(latestState)
                result.onSuccess { updatedState ->
                    _pageState.value = updatedState
                }.onFailure { error ->
                    val msg = com.example.data.network.NetworkErrorMapper.toUserFriendlyMessage(
                        error,
                        "خطا در دریافت صفحه بعدی پیام‌ها"
                    )
                    _pageState.value = _pageState.value.copy(
                        isLoadingMore = false,
                        errorMessage = msg
                    )
                    AppLogger.logError(
                        "MessagesViewModel",
                        "LoadMoreMessages failed: $msg",
                        error,
                        operation = "LoadMoreMessagesError",
                        errorCategory = "MESSAGES_LOAD_MORE_ERROR"
                    )
                }
            }
        }
    }

    fun selectMessageForDetails(message: MessageItem) {
        // If message text is already cached in memory, display it immediately
        if (!message.messageText.isNullOrBlank() && !message.messageText.startsWith("خطا")) {
            AppLogger.logDebug("MessagesViewModel", "OpenCachedMessage", "Showing cached message row=${message.rowIndex} page=${message.pageNumber}")
            _selectedMessageDetail.value = message
            return
        }

        if (message.buttonInputName.isBlank()) {
            AppLogger.logWarn("MessagesViewModel", "MessageMissingButtonId", "Message row=${message.rowIndex} has blank buttonInputName", errorCategory = "MESSAGE_NO_BUTTON")
            _selectedMessageDetail.value = message.copy(
                messageText = "شناسه دکمه پیام موجود نیست یا این پیام محتوای متنی ندارد."
            )
            return
        }

        // Cancel any pending detail fetch job to prevent race conditions
        detailJob?.cancel()
        AppLogger.logInfo("MessagesViewModel", "OpenMessageDetail", "Opening message row=${message.rowIndex} page=${message.pageNumber} (unread=${!message.isRead})")

        // Fetch message text from server via Delta POST with mutex protection
        detailJob = viewModelScope.launch {
            _selectedMessageDetail.value = message
            _isDetailLoading.value = true

            detailMutex.withLock {
                val currentState = _pageState.value
                val result = messageRepository.openMessageForItem(
                    message = message,
                    currentState = currentState
                )

                result.onSuccess { (updatedPageState, updatedItem) ->
                    _pageState.value = updatedPageState
                    _selectedMessageDetail.value = updatedItem
                    AppLogger.logInfo(
                        "MessagesViewModel",
                        "OpenMessageDetailSuccess",
                        "Opened row=${message.rowIndex} page=${message.pageNumber}; remainingUnread=${updatedPageState.unreadCount}"
                    )
                }.onFailure { err ->
                    val errMsg = (err as? com.example.data.model.MessageError)?.userMessage
                        ?: err.message
                        ?: "خطای نامشخص"
                    AppLogger.logError("MessagesViewModel", "Failed to load message text: $errMsg", err, operation = "OpenMessageDetailError", errorCategory = "MESSAGE_OPEN_ERROR")
                    _selectedMessageDetail.value = message.copy(
                        messageText = "خطا در دریافت متن پیام: $errMsg"
                    )
                }

                _isDetailLoading.value = false
            }
        }
    }

    fun dismissMessageDetails() {
        detailJob?.cancel()
        _selectedMessageDetail.value = null
        _isDetailLoading.value = false
        AppLogger.logDebug("MessagesViewModel", "DismissMessageDetail", "Closed message detail dialog")
    }

    fun markAllUnreadAsRead(onUnlocked: () -> Unit) {
        val currentState = _pageState.value
        val unreadCount = currentState.messages.count { !it.isRead }
        if (unreadCount == 0) {
            AppLogger.logInfo("MessagesViewModel", "MarkAllUnreadSkipped", "No unread messages remaining; invoking onUnlocked()")
            onUnlocked()
            return
        }

        AppLogger.logInfo("MessagesViewModel", "MarkAllUnreadStart", "Starting serialized read for $unreadCount unread messages")
        markAllJob?.cancel()
        markAllJob = viewModelScope.launch {
            _isReadingSerialized.value = true
            _readingProgress.value = "آماده‌سازی برای ثبت خوانده‌شدن پیام‌ها..."
            _pageState.value = _pageState.value.copy(errorMessage = null)

            val result = messageRepository.markAllUnreadAsReadSerialized(currentState) { currentIdx, total, title, _ ->
                _readingProgress.value = "در حال ثبت پیام $currentIdx از $total:\n$title"
            }

            result.onSuccess { finalState ->
                _pageState.value = finalState
                _isReadingSerialized.value = false
                _readingProgress.value = null

                if (finalState.isReservationUnlocked || !finalState.hasUnreadMessages) {
                    _userMessage.value = "تمامی پیام‌ها با موفقیت خوانده شدند و دسترسی به منوی رزرو غذا فعال گردید."
                    AppLogger.logInfo("MessagesViewModel", "MarkAllUnreadSuccess", "All messages marked read (unlocked=${finalState.isReservationUnlocked})")
                    onUnlocked()
                } else {
                    AppLogger.logWarn("MessagesViewModel", "MarkAllUnreadStillLocked", "Messages processed but reservation still locked (remaining=${finalState.unreadCount})", errorCategory = "MESSAGES_STILL_LOCKED")
                    _pageState.value = finalState.copy(
                        errorMessage = "تعدادی از پیام‌ها خوانده شدند اما منوی رزرو هنوز قفل است. لطفاً صفحه را تازه‌سازی کنید."
                    )
                }
            }.onFailure { err ->
                _isReadingSerialized.value = false
                _readingProgress.value = null
                val friendly = com.example.data.network.NetworkErrorMapper.toUserFriendlyMessage(
                    err,
                    "خطای شبکه"
                )
                _pageState.value = _pageState.value.copy(
                    errorMessage = "خطا در فرآیند ثبت خوانده‌شدن پیام‌ها: $friendly"
                )
                AppLogger.logError("MessagesViewModel", "MarkAllUnread failed: ${err.message}", err, operation = "MarkAllUnreadError", errorCategory = "MESSAGES_SERIAL_ERROR")
            }
        }
    }

    fun dismissUserMessage() {
        _userMessage.value = null
    }
}
