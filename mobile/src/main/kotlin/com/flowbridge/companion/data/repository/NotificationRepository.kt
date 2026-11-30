package com.flowbridge.companion.data.repository

import android.content.Context
import com.flowbridge.companion.audio.AndroidTtsPlaybackBridge
import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.audio.PrivateCacheAudioStorageManager
import com.flowbridge.companion.audio.PrivateCacheTtsBridgeStorage
import com.flowbridge.companion.audio.TtsBridgeStorage
import com.flowbridge.companion.audio.TtsPlaybackBridge
import com.flowbridge.companion.auth.AndroidKeystoreAuthSessionStore
import com.flowbridge.companion.auth.AuthGateway
import com.flowbridge.companion.auth.AuthRepository
import com.flowbridge.companion.auth.AuthSessionStore
import com.flowbridge.companion.auth.RetrofitAuthGateway
import com.flowbridge.companion.wispr.WisprAcousticBridge
import com.flowbridge.companion.communication.PhoneWearDataLayerManager
import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.network.RetrofitSpeechBackendGateway
import com.flowbridge.companion.network.SpeechBackendConfigStore
import com.flowbridge.companion.network.SpeechBackendGateway
import com.flowbridge.companion.orchestration.DraftRecoveryStore
import com.flowbridge.companion.orchestration.FlowBridgeSessionOrchestrator
import com.flowbridge.companion.orchestration.SharedPreferencesDraftRecoveryStore
import com.flowbridge.companion.reply.AndroidRemoteInputSender
import com.flowbridge.companion.reply.PhoneAudioTransferCoordinator
import com.flowbridge.companion.reply.ReplyEditorCoordinator
import com.flowbridge.companion.reply.SpeechProcessingCoordinator
import com.flowbridge.companion.reply.WhatsAppReplyCoordinator
import com.flowbridge.companion.ui.screens.ReplyEditorSessionStore
import com.flowbridge.shared.protocol.SharedNotificationSummary
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionEvent
import com.flowbridge.shared.session.ReplySessionStateMachine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory contract for storing detected WhatsApp notifications, live reply handles,
 * and active reply sessions bound to specific notification keys.
 */
interface NotificationRepository {
    val notifications: StateFlow<List<WhatsAppNotificationRecord>>
    val isListenerConnected: StateFlow<Boolean>
    val replySessions: StateFlow<List<ReplySession>>
    val lastUpdatedMillis: StateFlow<Long?>

    fun setListenerConnected(connected: Boolean)
    fun upsertNotification(
        record: WhatsAppNotificationRecord,
        actionRecord: NotificationActionRecord? = null,
    )

    fun removeNotification(notificationKey: String, nowMillis: Long = System.currentTimeMillis())
    fun clearAllNotifications()
    fun getNotification(notificationKey: String): WhatsAppNotificationRecord?
    fun getActionRecord(notificationKey: String): NotificationActionRecord?
    fun getReplySession(replySessionId: String): ReplySession?
    fun getSharedNotificationSummaries(): List<SharedNotificationSummary>
    fun cleanupTerminalSessions(maxRetained: Int = 20)

    fun createReplySession(
        notificationKey: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<ReplySession>

    fun transitionReplySession(
        replySessionId: String,
        event: ReplySessionEvent,
    ): Result<ReplySession>
}

class InMemoryNotificationRepository : NotificationRepository {

    private val _notifications = MutableStateFlow<List<WhatsAppNotificationRecord>>(emptyList())
    override val notifications: StateFlow<List<WhatsAppNotificationRecord>> =
        _notifications.asStateFlow()

    private val _isListenerConnected = MutableStateFlow(false)
    override val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    private val _replySessions = MutableStateFlow<List<ReplySession>>(emptyList())
    override val replySessions: StateFlow<List<ReplySession>> = _replySessions.asStateFlow()

    private val _lastUpdatedMillis = MutableStateFlow<Long?>(null)
    override val lastUpdatedMillis: StateFlow<Long?> = _lastUpdatedMillis.asStateFlow()

    // Kept strictly in memory; never serialized or exposed in SharedNotificationSummary.
    private val actionStore = ConcurrentHashMap<String, NotificationActionRecord>()
    private val sessionStore = ConcurrentHashMap<String, ReplySession>()

    override fun setListenerConnected(connected: Boolean) {
        _isListenerConnected.value = connected
        _lastUpdatedMillis.value = System.currentTimeMillis()
    }

    override fun upsertNotification(
        record: WhatsAppNotificationRecord,
        actionRecord: NotificationActionRecord?,
    ) {
        if (actionRecord != null && record.isReplyAvailable) {
            actionStore[record.originalNotificationKey] = actionRecord
        } else {
            // Ensure stale PendingIntent handles do not survive an update that removed reply capability.
            actionStore.remove(record.originalNotificationKey)
        }

        _notifications.update { current ->
            val filtered = current.filterNot {
                it.originalNotificationKey == record.originalNotificationKey
            }
            (listOf(record) + filtered).sortedByDescending { it.receivedTimestampMillis }
        }
        _lastUpdatedMillis.value = record.receivedTimestampMillis
    }

    override fun removeNotification(notificationKey: String, nowMillis: Long) {
        actionStore.remove(notificationKey)
        _notifications.update { current ->
            current.filterNot { it.originalNotificationKey == notificationKey }
        }

        // Fail any active non-terminal session bound to this notification so it cannot target another chat.
        var sessionChanged = false
        sessionStore.entries.forEach { (sessionId, session) ->
            if (session.notificationKey == notificationKey && !session.status.isTerminal) {
                sessionStore[sessionId] = ReplySessionStateMachine.transition(
                    session = session,
                    event = ReplySessionEvent.MarkFailed(
                        reason = "Original WhatsApp notification was dismissed or expired.",
                        timestampMillis = nowMillis,
                    ),
                )
                sessionChanged = true
            }
        }
        if (sessionChanged) {
            publishSessions()
        }
        _lastUpdatedMillis.value = nowMillis
    }

    override fun clearAllNotifications() {
        actionStore.clear()
        _notifications.value = emptyList()
        _lastUpdatedMillis.value = System.currentTimeMillis()
    }

    override fun getNotification(notificationKey: String): WhatsAppNotificationRecord? =
        _notifications.value.firstOrNull { it.originalNotificationKey == notificationKey }

    override fun getActionRecord(notificationKey: String): NotificationActionRecord? =
        actionStore[notificationKey]

    override fun getReplySession(replySessionId: String): ReplySession? =
        sessionStore[replySessionId]

    override fun cleanupTerminalSessions(maxRetained: Int) {
        val terminalSessions = sessionStore.values
            .filter { it.status.isTerminal }
            .sortedByDescending { it.updatedAtMillis }
        if (terminalSessions.size <= maxRetained) return

        terminalSessions.drop(maxRetained).forEach { stale ->
            sessionStore.remove(stale.replySessionId)
        }
        publishSessions()
    }

    override fun getSharedNotificationSummaries(): List<SharedNotificationSummary> =
        _notifications.value.map { record ->
            SharedNotificationSummary(
                notificationId = record.id,
                notificationKey = record.originalNotificationKey,
                packageName = record.packageName,
                senderName = record.senderName,
                messagePreview = record.messagePreview,
                receivedTimestampMillis = record.receivedTimestampMillis,
                isReplyAvailable = record.isReplyAvailable,
            )
        }

    override fun createReplySession(
        notificationKey: String,
        nowMillis: Long,
    ): Result<ReplySession> {
        val notification = _notifications.value.firstOrNull {
            it.originalNotificationKey == notificationKey
        } ?: return Result.failure(
            IllegalStateException("Notification is no longer active for key: $notificationKey"),
        )

        if (!notification.isReplyAvailable || actionStore[notificationKey] == null) {
            return Result.failure(
                IllegalStateException("Notification does not have an active RemoteInput reply action."),
            )
        }

        val session = ReplySessionStateMachine.create(
            replySessionId = UUID.randomUUID().toString(),
            notificationId = notification.id,
            notificationKey = notification.originalNotificationKey,
            senderDisplayName = notification.senderName,
            nowMillis = nowMillis,
        )
        sessionStore[session.replySessionId] = session
        publishSessions()
        return Result.success(session)
    }

    override fun transitionReplySession(
        replySessionId: String,
        event: ReplySessionEvent,
    ): Result<ReplySession> {
        val current = sessionStore[replySessionId]
            ?: return Result.failure(NoSuchElementException("Unknown replySessionId: $replySessionId"))

        return runCatching {
            val updated = ReplySessionStateMachine.transition(current, event)
            sessionStore[replySessionId] = updated
            publishSessions()
            updated
        }
    }

    private fun publishSessions() {
        _replySessions.value = sessionStore.values.sortedByDescending { it.updatedAtMillis }
    }
}

/**
 * Process-scoped service locator so [com.flowbridge.companion.service.FlowBridgeNotificationListenerService]
 * and the Compose UI share the exact same in-memory repository without third-party DI overhead in Phase A.
 */
object FlowBridgeServiceLocator {
    val notificationRepository: NotificationRepository by lazy {
        InMemoryNotificationRepository()
    }

    @Volatile
    private var wearDataLayerManager: PhoneWearDataLayerManager? = null

    @Volatile
    private var replyCoordinator: WhatsAppReplyCoordinator? = null

    @Volatile
    private var audioStorageManager: AudioStorageManager? = null

    @Volatile
    private var audioTransferCoordinator: PhoneAudioTransferCoordinator? = null

    @Volatile
    private var replyEditorCoordinator: ReplyEditorCoordinator? = null

    @Volatile
    private var replyEditorStore: ReplyEditorSessionStore? = null

    @Volatile
    private var ttsBridgeStorage: TtsBridgeStorage? = null

    @Volatile
    private var backendConfigStore: SpeechBackendConfigStore? = null

    @Volatile
    private var backendGateway: SpeechBackendGateway? = null

    @Volatile
    private var speechProcessingCoordinator: SpeechProcessingCoordinator? = null

    @Volatile
    private var ttsPlaybackBridge: TtsPlaybackBridge? = null

    @Volatile
    private var wisprAcousticBridge: WisprAcousticBridge? = null

    @Volatile
    private var draftRecoveryStore: DraftRecoveryStore? = null

    @Volatile
    private var sessionOrchestrator: FlowBridgeSessionOrchestrator? = null

    @Volatile
    private var authSessionStore: AuthSessionStore? = null

    @Volatile
    private var authGateway: AuthGateway? = null

    @Volatile
    private var authRepository: AuthRepository? = null

    fun getWearDataLayerManager(context: Context): PhoneWearDataLayerManager =
        wearDataLayerManager ?: synchronized(this) {
            wearDataLayerManager ?: PhoneWearDataLayerManager(
                context = context.applicationContext,
                repository = notificationRepository,
            ).also { wearDataLayerManager = it }
        }

    fun getAudioStorageManager(context: Context): AudioStorageManager =
        audioStorageManager ?: synchronized(this) {
            audioStorageManager ?: PrivateCacheAudioStorageManager(
                context = context.applicationContext,
            ).also { audioStorageManager = it }
        }

    fun getAudioTransferCoordinator(context: Context): PhoneAudioTransferCoordinator =
        audioTransferCoordinator ?: synchronized(this) {
            audioTransferCoordinator ?: PhoneAudioTransferCoordinator(
                repository = notificationRepository,
                audioStorageManager = getAudioStorageManager(context),
            ).also { audioTransferCoordinator = it }
        }

    fun getReplyCoordinator(context: Context): WhatsAppReplyCoordinator =
        replyCoordinator ?: synchronized(this) {
            replyCoordinator ?: WhatsAppReplyCoordinator(
                repository = notificationRepository,
                remoteInputSender = AndroidRemoteInputSender(context.applicationContext),
            ).also { replyCoordinator = it }
        }

    fun getReplyEditorCoordinator(context: Context): ReplyEditorCoordinator =
        replyEditorCoordinator ?: synchronized(this) {
            replyEditorCoordinator ?: ReplyEditorCoordinator(
                repository = notificationRepository,
                whatsAppReplyCoordinator = getReplyCoordinator(context),
                audioStorageManager = getAudioStorageManager(context),
                ttsBridgeStorage = getTtsBridgeStorage(context),
                ttsPlaybackBridge = getTtsPlaybackBridge(context),
            ).also { replyEditorCoordinator = it }
        }

    fun getDraftRecoveryStore(context: Context): DraftRecoveryStore =
        draftRecoveryStore ?: synchronized(this) {
            draftRecoveryStore ?: SharedPreferencesDraftRecoveryStore(
                context = context.applicationContext,
            ).also { draftRecoveryStore = it }
        }

    fun getReplyEditorStore(context: Context): ReplyEditorSessionStore =
        replyEditorStore ?: synchronized(this) {
            replyEditorStore ?: ReplyEditorSessionStore(
                repository = notificationRepository,
                editorCoordinator = getReplyEditorCoordinator(context),
                wisprAcousticBridge = getWisprAcousticBridge(context),
                draftRecoveryStore = getDraftRecoveryStore(context),
            ).also { replyEditorStore = it }
        }

    fun getSessionOrchestrator(context: Context): FlowBridgeSessionOrchestrator =
        sessionOrchestrator ?: synchronized(this) {
            val appCtx = context.applicationContext
            sessionOrchestrator ?: FlowBridgeSessionOrchestrator(
                repository = notificationRepository,
                audioStorageManager = getAudioStorageManager(appCtx),
                ttsBridgeStorage = getTtsBridgeStorage(appCtx),
                audioTransferCoordinator = getAudioTransferCoordinator(appCtx),
                speechProcessingCoordinator = getSpeechProcessingCoordinator(appCtx),
                ttsPlaybackBridge = getTtsPlaybackBridge(appCtx),
                wisprAcousticBridge = getWisprAcousticBridge(appCtx),
                replyEditorCoordinator = getReplyEditorCoordinator(appCtx),
                draftRecoveryStore = getDraftRecoveryStore(appCtx),
                watchStatusNotifier = { statusPayload ->
                    getWearDataLayerManager(appCtx).broadcastProcessingStatus(statusPayload)
                },
            ).also { sessionOrchestrator = it }
        }

    fun getTtsBridgeStorage(context: Context): TtsBridgeStorage =
        ttsBridgeStorage ?: synchronized(this) {
            ttsBridgeStorage ?: PrivateCacheTtsBridgeStorage(
                context = context.applicationContext,
            ).also { ttsBridgeStorage = it }
        }

    fun getTtsPlaybackBridge(context: Context): TtsPlaybackBridge =
        ttsPlaybackBridge ?: synchronized(this) {
            ttsPlaybackBridge ?: AndroidTtsPlaybackBridge(
                context = context.applicationContext,
                ttsBridgeStorage = getTtsBridgeStorage(context),
                sessionProvider = { sessionId -> notificationRepository.getReplySession(sessionId) },
            ).also { ttsPlaybackBridge = it }
        }

    fun getWisprAcousticBridge(context: Context): WisprAcousticBridge =
        wisprAcousticBridge ?: synchronized(this) {
            wisprAcousticBridge ?: WisprAcousticBridge(
                ttsBridgeStorage = getTtsBridgeStorage(context),
                playbackBridge = getTtsPlaybackBridge(context),
                sessionProvider = { sessionId -> notificationRepository.getReplySession(sessionId) },
            ).also { wisprAcousticBridge = it }
        }

    fun getSpeechBackendConfigStore(context: Context): SpeechBackendConfigStore =
        backendConfigStore ?: synchronized(this) {
            backendConfigStore ?: SpeechBackendConfigStore.create(
                context = context.applicationContext,
            ).also { backendConfigStore = it }
        }

    fun getAuthSessionStore(context: Context): AuthSessionStore =
        authSessionStore ?: synchronized(this) {
            authSessionStore ?: AndroidKeystoreAuthSessionStore(
                context = context.applicationContext,
            ).also { authSessionStore = it }
        }

    fun getAuthGateway(): AuthGateway =
        authGateway ?: synchronized(this) {
            authGateway ?: RetrofitAuthGateway().also { authGateway = it }
        }

    fun getAuthRepository(context: Context): AuthRepository =
        authRepository ?: synchronized(this) {
            val appCtx = context.applicationContext
            authRepository ?: AuthRepository(
                sessionStore = getAuthSessionStore(appCtx),
                authGateway = getAuthGateway(),
                configStore = getSpeechBackendConfigStore(appCtx),
                onAccountSwitched = { _, _ ->
                    // Isolate cached audio, TTS clips, and pending drafts when switching user accounts.
                    runCatching { getTtsPlaybackBridge(appCtx).releaseAll() }
                    runCatching { getAudioStorageManager(appCtx).clearAllAudio() }
                    runCatching { getTtsBridgeStorage(appCtx).clearAll() }
                    runCatching { getDraftRecoveryStore(appCtx).clearAll() }
                },
            ).also { authRepository = it }
        }

    fun getSpeechBackendGateway(context: Context): SpeechBackendGateway =
        backendGateway ?: synchronized(this) {
            val authRepo = getAuthRepository(context.applicationContext)
            backendGateway ?: RetrofitSpeechBackendGateway(
                accessTokenProvider = { forceRefresh ->
                    authRepo.getValidAccessTokenOrRefresh(forceRefresh = forceRefresh)
                },
                onUnauthorizedSession = {
                    authRepo.onUnauthorizedSessionInvalidated()
                },
                failedTokenAwareProvider = { forceRefresh, failedAccessToken ->
                    authRepo.getValidAccessTokenOrRefresh(
                        forceRefresh = forceRefresh,
                        failedAccessToken = failedAccessToken,
                    )
                },
            ).also { backendGateway = it }
        }

    fun getSpeechProcessingCoordinator(context: Context): SpeechProcessingCoordinator =
        speechProcessingCoordinator ?: synchronized(this) {
            speechProcessingCoordinator ?: SpeechProcessingCoordinator(
                repository = notificationRepository,
                audioStorageManager = getAudioStorageManager(context),
                ttsBridgeStorage = getTtsBridgeStorage(context),
                configStore = getSpeechBackendConfigStore(context),
                backendGateway = getSpeechBackendGateway(context),
                ttsPlaybackBridge = getTtsPlaybackBridge(context),
            ).also { speechProcessingCoordinator = it }
        }
}
