package tech.xerife.teledisco.tdlib

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import tech.xerife.teledisco.security.EncryptedCredentialsStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Authorization states exposed to the UI. */
sealed interface AuthState {
    /** No TDLib client is running yet. */
    data object Idle : AuthState

    /** TDLib needs `api_id` / `api_hash`; none are stored. */
    data object NeedsCredentials : AuthState

    /** TDLib is preparing the local encrypted database. */
    data object PreparingDatabase : AuthState

    /** Waiting for the user's phone number. */
    data object WaitPhoneNumber : AuthState

    /** Waiting for the login code sent by Telegram. */
    data class WaitCode(val codeTypeHint: String?) : AuthState

    /** Waiting for the 2FA password; `passwordHint` comes from the server. */
    data class WaitPassword(val passwordHint: String?) : AuthState

    /** Fully logged in. */
    data object Ready : AuthState

    /** `logOut()` was requested and is being processed. */
    data object LoggingOut : AuthState

    /** The client was closed (after logout or a fatal error). */
    data object Closed : AuthState

    /** Terminal error; `floodWaitSeconds > 0` for rate-limit errors. */
    data class Failure(val message: String, val floodWaitSeconds: Int = 0) : AuthState
}

/**
 * Single owner of the TDLib client lifecycle.
 *
 * Runs one `libtdjson.so` client, routes updates (authorization state, files,
 * new messages) to flows, correlates request responses, and automatically drives
 * the `WaitTdlibParameters` → `WaitEncryptionKey` → `WaitPhoneNumber`/`WaitCode` →
 * `WaitPassword` → `Ready` state machine so the UI only reacts to [authState].
 */
@Singleton
class TdLibClientManager @Inject constructor(
    private val context: Context,
    private val credentialsStore: EncryptedCredentialsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState

    private val _errors = MutableSharedFlow<TdException>(extraBufferCapacity = 16)
    val errors: SharedFlow<TdException> = _errors

    /** Latest TDLib state for every known file id. */
    private val _fileUpdates = MutableStateFlow<Map<Int, TdApi.File>>(emptyMap())
    val fileUpdates: StateFlow<Map<Int, TdApi.File>> = _fileUpdates

    private val _newMessages = MutableSharedFlow<TdApi.Message>(extraBufferCapacity = 64)
    val newMessages: SharedFlow<TdApi.Message> = _newMessages

    @Volatile
    private var client: Client? = null

    private val clientLock = Any()
    private val startingClient = AtomicBoolean(false)
    private val intentionalLogout = AtomicBoolean(false)
    private val tdlibParametersLock = Mutex()

    /** Credentials held in memory between the UI entering them and TDLib consuming them. */
    @Volatile
    private var pendingCredentials: StoredCredentials? = null

    @Volatile
    private var meUserId: Long = 0L

    val currentUserId: Long get() = meUserId

    // ------------------------------------------------------------------ client

    /** Starts the TDLib client if it is not running. Safe to call repeatedly. */
    fun ensureClientStarted() {
        if (client != null) return
        if (!startingClient.compareAndSet(false, true)) return
        try {
            synchronized(clientLock) {
                if (client != null) return
                // libtdjson.so is loaded by the official binding as well; loading it
                // here explicitly keeps the contract visible and fails fast.
                try {
                    System.loadLibrary("tdjson")
                } catch (alreadyLoaded: UnsatisfiedLinkError) {
                    // Already mapped into the process: nothing to do.
                }
                intentionalLogout.set(false)
                client = Client.create(::processObject, null, null)
            }
        } finally {
            startingClient.set(false)
        }
    }

    private fun processObject(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> handleAuthorizationState(obj.authorizationState)
            is TdApi.UpdateFile -> _fileUpdates.update { current ->
                current + (obj.file.id to obj.file)
            }
            is TdApi.UpdateNewMessage -> _newMessages.tryEmit(obj.message)
            else -> Unit
        }
    }

    // ------------------------------------------------------- request plumbing

    /**
     * Sends a TDLib function and suspends until its correlated response arrives.
     * Errors (including 429 FLOOD_WAIT_X) are thrown as [TdException].
     */
    suspend fun sendAwait(function: TdApi.Function): TdApi.Object = withContext(Dispatchers.IO) {
        val active = client ?: throw TdException(0, "TDLib client is not running")
        val deferred = CompletableDeferred<TdApi.Object>()
        active.send(function, { obj: TdApi.Object -> deferred.complete(obj) }, null)
        val result = deferred.await()
        if (result is TdApi.Error) throw TdException(result.code, result.message)
        result
    }

    private fun fail(throwable: Throwable) {
        val exception = throwable as? TdException ?: TdException(0, throwable.message ?: "خطأ غير معروف")
        _errors.tryEmit(exception)
        _authState.value = AuthState.Failure(exception.message ?: "خطأ", exception.floodWaitSeconds)
    }

    // ------------------------------------------------------------- auth state

    private fun handleAuthorizationState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val credentials = pendingCredentials ?: credentialsStore.loadCredentials()
                if (credentials == null) {
                    _authState.value = AuthState.NeedsCredentials
                } else {
                    _authState.value = AuthState.PreparingDatabase
                    sendSetTdlibParameters(credentials)
                }
            }
            is TdApi.AuthorizationStateWaitEncryptionKey -> {
                _authState.value = AuthState.PreparingDatabase
                scope.launch {
                    runCatching { sendAwait(TdApi.CheckDatabaseEncryptionKey(ByteArray(0))) }
                        .onFailure { fail(it) }
                }
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                val phone = pendingCredentials?.phone ?: credentialsStore.loadPhone()
                if (phone.isNullOrBlank()) {
                    _authState.value = AuthState.WaitPhoneNumber
                } else {
                    scope.launch {
                        runCatching {
                            sendAwait(
                                TdApi.SetAuthenticationPhoneNumber(phone, authPhoneSettings()),
                            )
                        }.onFailure { fail(it) }
                    }
                }
            }
            is TdApi.AuthorizationStateWaitCode -> {
                _authState.value = AuthState.WaitCode(codeTypeHint(state.type))
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                _authState.value = AuthState.WaitPassword(
                    passwordHint = state.passwordHint.takeIf { it.isNotBlank() },
                )
            }
            is TdApi.AuthorizationStateReady -> {
                _authState.value = AuthState.Ready
                scope.launch {
                    runCatching { (sendAwait(TdApi.GetMe()) as TdApi.User).id }
                        .onSuccess { meUserId = it }
                        .onFailure { fail(it) }
                }
            }
            is TdApi.AuthorizationStateLoggingOut -> {
                _authState.value = AuthState.LoggingOut
            }
            is TdApi.AuthorizationStateClosing -> Unit
            is TdApi.AuthorizationStateClosed -> {
                synchronized(clientLock) { client = null }
                _authState.value = if (intentionalLogout.get()) AuthState.Idle else AuthState.Closed
            }
            else -> Unit
        }
    }

    private fun sendSetTdlibParameters(credentials: StoredCredentials) {
        scope.launch {
            tdlibParametersLock.withLock {
                runCatching { sendAwait(buildSetTdlibParameters(credentials)) }
                    .onFailure { fail(it) }
            }
        }
    }

    private fun buildSetTdlibParameters(credentials: StoredCredentials): TdApi.SetTdlibParameters =
        TdApi.SetTdlibParameters(
            useTestDc = false,
            databaseDirectory = context.getDir("tdlib_db", Context.MODE_PRIVATE).absolutePath,
            filesDirectory = context.getDir("tdlib_files", Context.MODE_PRIVATE).absolutePath,
            databaseEncryptionKey = ByteArray(0),
            useFileDatabase = true,
            useChatDatabase = true,
            useMessageDatabase = true,
            useSecretChats = false,
            apiId = credentials.apiId,
            apiHash = credentials.apiHash,
            systemLanguageCode = "ar",
            deviceModel = Build.MODEL ?: "Android",
            systemVersion = "Android ${Build.VERSION.RELEASE}",
            applicationVersion = "1.0.0",
            enableStorageOptimizer = true,
            ignoreFileNames = false,
        )

    private fun authPhoneSettings(): TdApi.PhoneNumberAuthenticationSettings =
        TdApi.PhoneNumberAuthenticationSettings(
            allowFlashCall = false,
            allowMissedCall = false,
            isCurrentPhoneNumber = false,
            allowSmsRetrieverApi = false,
        )

    private fun codeTypeHint(type: TdApi.AuthenticationCodeType?): String? = when (type) {
        is TdApi.AuthenticationCodeTypeTelegramMessage -> "رمز تيليجرام"
        is TdApi.AuthenticationCodeTypeSms -> "رسالة SMS"
        is TdApi.AuthenticationCodeTypeCall -> "مكالمة هاتفية"
        is TdApi.AuthenticationCodeTypeFlashCall -> "مكالمة فلاش"
        is TdApi.AuthenticationCodeTypeMissedCall -> "مكالمة فائتة"
        else -> null
    }

    // -------------------------------------------------------------- user input

    /** Feeds API credentials from the encrypted store into the running client. */
    fun provideCredentials(apiId: Int, apiHash: String, phone: String) {
        pendingCredentials = StoredCredentials(apiId, apiHash, phone)
        ensureClientStarted()
        // If the client is already waiting on parameters, trigger the handshake now;
        // for a freshly created client the WaitTdlibParameters update arrives on its own.
        if (_authState.value is AuthState.NeedsCredentials || _authState.value is AuthState.Idle) {
            _authState.value = AuthState.PreparingDatabase
            sendSetTdlibParameters(pendingCredentials!!)
        }
    }

    /** Sends the phone number once TDLib reaches `WaitPhoneNumber`. */
    fun submitPhoneNumber(phone: String) {
        pendingCredentials = (pendingCredentials ?: credentialsStore.loadCredentials())?.copy(phone = phone)
            ?: StoredCredentials(apiId = 0, apiHash = "", phone = phone)
        scope.launch {
            runCatching {
                sendAwait(TdApi.SetAuthenticationPhoneNumber(phone, authPhoneSettings()))
            }.onSuccess {
                _authState.value = AuthState.WaitCode(codeTypeHint(null))
            }.onFailure { fail(it) }
        }
    }

    /** Submits the login code for `AuthorizationStateWaitCode`. */
    fun submitCode(code: String) {
        scope.launch {
            runCatching { sendAwait(TdApi.CheckAuthenticationCode(code)) }
                .onFailure { fail(it) }
        }
    }

    /** Resends the login code. */
    fun resendCode() {
        scope.launch {
            runCatching { sendAwait(TdApi.ResendAuthenticationCode(authPhoneSettings())) }
                .onFailure { fail(it) }
        }
    }

    /** Submits the 2FA password for `AuthorizationStateWaitPassword`. */
    fun submitPassword(password: String) {
        scope.launch {
            runCatching { sendAwait(TdApi.CheckAuthenticationPassword(password)) }
                .onFailure { fail(it) }
        }
    }

    /** Logs out of the current session. The next login starts a fresh client. */
    suspend fun logOut() {
        intentionalLogout.set(true)
        runCatching { sendAwait(TdApi.LogOut()) }
            .onFailure { fail(it) }
    }

    // ---------------------------------------------------------- chat helpers

    /** Own user id (Saved Messages chat id). 0 until known. */
    suspend fun getMeId(): Long = withContext(Dispatchers.IO) {
        if (meUserId != 0L) return@withContext meUserId
        val me = sendAwait(TdApi.GetMe()) as TdApi.User
        meUserId = me.id
        me.id
    }

    /** Creates a private Telegram channel and returns its chat. */
    suspend fun createPrivateChannel(title: String, description: String): TdApi.Chat =
        withContext(Dispatchers.IO) {
            sendAwait(
                TdApi.CreateNewSupergroupChat(
                    title = title,
                    isChannel = true,
                    description = description,
                    forImport = false,
                ),
            ) as TdApi.Chat
        }

    /** Fetches up to [limit] messages from a chat, newest first. */
    suspend fun getChatHistory(chatId: Long, fromMessageId: Long, limit: Int): List<TdApi.Message> =
        withContext(Dispatchers.IO) {
            val response = sendAwait(
                TdApi.GetChatHistory(
                    chatId = chatId,
                    fromMessageId = fromMessageId,
                    offset = 0,
                    limit = limit,
                    onlyLocal = false,
                ),
            )
            (response as? TdApi.Messages)?.messages?.toList() ?: emptyList()
        }

    /** Fetches a single message (used to resolve chunk file ids). */
    suspend fun getMessage(chatId: Long, messageId: Long): TdApi.Message =
        withContext(Dispatchers.IO) {
            sendAwait(TdApi.GetMessage(chatId = chatId, messageId = messageId)) as TdApi.Message
        }

    /** Uploads a local file to a chat as a document and returns the sent message. */
    suspend fun sendMessageDocument(chatId: Long, path: String, caption: String): TdApi.Message =
        withContext(Dispatchers.IO) {
            sendAwait(
                TdApi.SendMessage(
                    chatId = chatId,
                    messageThreadId = 0L,
                    replyToMessageId = 0L,
                    options = TdApi.SendMessageOptions(disableNotification = true, fromBackground = true),
                    replyMarkup = null,
                    inputMessageContent = TdApi.InputMessageDocument(
                        document = TdApi.InputFileLocal(path = path),
                        thumbnail = null,
                        disableContentDetection = true,
                        caption = TdApi.FormattedText(text = caption, entities = emptyArray()),
                    ),
                ),
            ) as TdApi.Message
        }

    /** Deletes messages (revoke = remove for everyone in the private channel). */
    suspend fun deleteMessages(chatId: Long, messageIds: List<Long>, revoke: Boolean) {
        if (messageIds.isEmpty()) return
        withContext(Dispatchers.IO) {
            sendAwait(
                TdApi.DeleteMessages(
                    chatId = chatId,
                    messageIds = messageIds.toLongArray(),
                    revoke = revoke,
                ),
            )
        }
    }

    // ---------------------------------------------------------- file helpers

    fun currentFile(fileId: Int): TdApi.File? = _fileUpdates.value[fileId]

    /**
     * Suspends until [predicate] holds for the file's latest state, polling the
     * live update flow. Returns null when [timeoutMs] elapses first.
     */
    suspend fun waitForFile(
        fileId: Int,
        timeoutMs: Long,
        predicate: (TdApi.File) -> Boolean,
    ): TdApi.File? {
        currentFile(fileId)?.let { if (predicate(it)) return it }
        return withTimeoutOrNull(timeoutMs) {
            _fileUpdates
                .map { it[fileId] }
                .filterNotNull()
                .first(predicate)
        }
    }

    /** Waits for a full TDLib download to complete and returns the final file. */
    suspend fun awaitFullDownload(fileId: Int, expectedBytes: Long, timeoutMs: Long): TdApi.File? =
        waitForFile(fileId, timeoutMs) { file ->
            file.local.isDownloadingCompleted ||
                (expectedBytes > 0 && file.local.downloadedSize >= expectedBytes)
        }

    /** Reads a (1024-aligned) block of a remote file into memory. */
    suspend fun readFilePart(fileId: Int, offset: Long, count: Long): ByteArray =
        withContext(Dispatchers.IO) {
            val response = sendAwait(TdApi.ReadFilePart(fileId = fileId, offset = offset, count = count))
            (response as TdApi.Bytes).data
        }

    companion object {
        /** TDLib chunk reads: every readFilePart must be 1 KiB aligned (except the final part). */
        const val READ_ALIGNMENT = 1024L
        const val MAX_READ_PART_BYTES = 1L * 1024L * 1024L // 1 MiB server limit
    }
}
