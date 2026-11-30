package com.flowbridge.companion.reply

import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.audio.TtsBridgeAudioRecord
import com.flowbridge.companion.audio.TtsBridgeStorage
import com.flowbridge.companion.audio.TtsPlaybackBridge
import com.flowbridge.companion.data.repository.NotificationRepository
import com.flowbridge.companion.network.SpeechBackendCallResult
import com.flowbridge.companion.network.SpeechBackendConfig
import com.flowbridge.companion.network.SpeechBackendConfigStore
import com.flowbridge.companion.network.SpeechBackendGateway
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.session.ReplySessionEvent
import com.flowbridge.shared.session.ReplySessionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Honest UI-facing stages for Phase E3 FastAPI STT -> TTS speech bridging.
 * Never claims Google STT output is Wispr-final text or that audio reached Wispr Flow.
 */
enum class SpeechBridgeStage(val label: String) {
    AUDIO_RECEIVED("Audio received"),
    CONNECTING("Connecting to speech service"),
    PROCESSING_SPEECH("Processing speech"),
    INTERMEDIATE_TRANSCRIPT_RECEIVED("Intermediate transcript received"),
    PREPARING_AUDIO_BRIDGE("Preparing audio bridge"),
    SERVICE_UNAVAILABLE("Speech service unavailable"),
    FAILED("Processing failed"),
    CANCELLED("Processing cancelled"),
}

data class SessionSpeechProcessingState(
    val replySessionId: String,
    val stage: SpeechBridgeStage,
    val intermediateTranscript: String? = null,
    val isIntermediateVerbatim: Boolean = false,
    val ttsAudioRecord: TtsBridgeAudioRecord? = null,
    val statusDetail: String? = null,
    val errorMessage: String? = null,
    val updatedAtMillis: Long = 0L,
)

/**
 * Coordinates uploading cached Phase C watch WAV files to the Phase D FastAPI backend,
 * validating the response, decoding/storing TTS WAV audio in private cache, and isolating
 * per-session processing state & cancellation.
 */
class SpeechProcessingCoordinator(
    private val repository: NotificationRepository,
    private val audioStorageManager: AudioStorageManager,
    private val ttsBridgeStorage: TtsBridgeStorage,
    private val configStore: SpeechBackendConfigStore,
    private val backendGateway: SpeechBackendGateway,
    private val ttsPlaybackBridge: TtsPlaybackBridge? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    private val _sessionStates = MutableStateFlow<Map<String, SessionSpeechProcessingState>>(emptyMap())
    val sessionStates: StateFlow<Map<String, SessionSpeechProcessingState>> = _sessionStates.asStateFlow()

    private val inFlightJobs = ConcurrentHashMap<String, Job>()
    private val completedOrActiveKeys = ConcurrentHashMap.newKeySet<String>()
    private val activelyReadingSessions = ConcurrentHashMap.newKeySet<String>()

    init {
        audioStorageManager.registerActiveReadGuard { sessionId ->
            activelyReadingSessions.contains(sessionId)
        }
    }

    fun onWatchAudioStored(replySessionId: String) {
        updateSessionState(
            SessionSpeechProcessingState(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.AUDIO_RECEIVED,
                statusDetail = "Watch audio cached privately on phone.",
                updatedAtMillis = clock(),
            ),
        )
    }

    fun processSessionAudioAsync(replySessionId: String): Job? {
        if (!completedOrActiveKeys.add(replySessionId)) {
            return null
        }
        val job = scope.launch {
            try {
                executeSessionProcessing(replySessionId)
            } finally {
                inFlightJobs.remove(replySessionId)
            }
        }
        inFlightJobs[replySessionId] = job
        return job
    }

    suspend fun processSessionAudio(replySessionId: String): SessionSpeechProcessingState {
        if (!completedOrActiveKeys.add(replySessionId)) {
            return _sessionStates.value[replySessionId] ?: SessionSpeechProcessingState(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.FAILED,
                errorMessage = "Duplicate speech processing request ignored.",
                updatedAtMillis = clock(),
            )
        }
        return try {
            executeSessionProcessing(replySessionId)
        } finally {
            inFlightJobs.remove(replySessionId)
        }
    }

    fun retrySessionAudioAsync(replySessionId: String): Job? {
        if (!canRetrySession(replySessionId)) {
            return null
        }
        completedOrActiveKeys.remove(replySessionId)
        return processSessionAudioAsync(replySessionId)
    }

    suspend fun retrySessionAudio(replySessionId: String): SessionSpeechProcessingState {
        if (!canRetrySession(replySessionId)) {
            return _sessionStates.value[replySessionId] ?: SessionSpeechProcessingState(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.FAILED,
                errorMessage = "Speech backend retry is only allowed after a recoverable failure with cached audio.",
                updatedAtMillis = clock(),
            )
        }
        completedOrActiveKeys.remove(replySessionId)
        return processSessionAudio(replySessionId)
    }

    fun canRetrySession(replySessionId: String): Boolean {
        val currentStage = _sessionStates.value[replySessionId]?.stage
        if (currentStage != SpeechBridgeStage.SERVICE_UNAVAILABLE &&
            currentStage != SpeechBridgeStage.FAILED
        ) {
            return false
        }
        val session = repository.getReplySession(replySessionId) ?: return false
        if (session.status.isTerminal) return false
        return audioStorageManager.getStoredAudio(replySessionId) != null
    }

    private suspend fun executeSessionProcessing(replySessionId: String): SessionSpeechProcessingState {
        val session = repository.getReplySession(replySessionId)
        if (session == null || session.status.isTerminal) {
            return publishFailure(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.FAILED,
                message = "Reply session is no longer active.",
            )
        }

        val storedAudio = audioStorageManager.getStoredAudio(replySessionId)
            ?: return publishFailure(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.FAILED,
                message = "Cached watch WAV file is missing for this session.",
            )

        val audioFile = File(storedAudio.filePath)
        activelyReadingSessions.add(replySessionId)
        val wavBytes = try {
            runCatching {
                if (!audioFile.exists()) throw IllegalStateException("Cached WAV file missing on disk.")
                audioFile.readBytes()
            }.getOrElse { ex ->
                return publishFailure(
                    replySessionId = replySessionId,
                    stage = SpeechBridgeStage.FAILED,
                    message = ex.message ?: "Unable to read cached watch WAV file.",
                )
            }
        } finally {
            activelyReadingSessions.remove(replySessionId)
        }

        val config: SpeechBackendConfig = configStore.config.value
        if (wavBytes.size.toLong() > config.maxUploadBytes) {
            return publishFailure(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.FAILED,
                message = "Audio size (${wavBytes.size} bytes) exceeds configured limit (${config.maxUploadBytes} bytes).",
            )
        }

        updateSessionState(
            SessionSpeechProcessingState(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.CONNECTING,
                statusDetail = "Connecting to speech backend...",
                updatedAtMillis = clock(),
            ),
        )

        updateSessionState(
            SessionSpeechProcessingState(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.PROCESSING_SPEECH,
                statusDetail = "Uploading watch audio for intermediate STT -> TTS...",
                updatedAtMillis = clock(),
            ),
        )

        val callResult = try {
            backendGateway.processSpeech(
                config = config,
                replySessionId = replySessionId,
                wavBytes = wavBytes,
            )
        } catch (ce: CancellationException) {
            handleCancelledCleanup(replySessionId)
            throw ce
        }

        return when (callResult) {
            is SpeechBackendCallResult.Success -> handleSuccessResponse(
                replySessionId = replySessionId,
                response = callResult.response,
            )

            is SpeechBackendCallResult.ServiceUnavailable -> {
                publishFailure(
                    replySessionId = replySessionId,
                    stage = SpeechBridgeStage.SERVICE_UNAVAILABLE,
                    message = "${callResult.errorCode}: ${callResult.message}",
                )
            }

            is SpeechBackendCallResult.Failure -> {
                publishFailure(
                    replySessionId = replySessionId,
                    stage = SpeechBridgeStage.FAILED,
                    message = "${callResult.errorCode}: ${callResult.message}",
                )
            }
        }
    }

    private fun handleSuccessResponse(
        replySessionId: String,
        response: com.flowbridge.companion.network.BackendProcessSpeechResponse,
    ): SessionSpeechProcessingState {
        if (response.replySessionId != replySessionId) {
            return publishFailure(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.FAILED,
                message = "Session mismatch in backend response (${response.replySessionId}).",
            )
        }

        val transcript = response.transcription.transcript.trim()
        if (transcript.isEmpty()) {
            return publishFailure(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.FAILED,
                message = "Backend returned an empty intermediate transcript.",
            )
        }

        updateSessionState(
            SessionSpeechProcessingState(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.INTERMEDIATE_TRANSCRIPT_RECEIVED,
                intermediateTranscript = transcript,
                isIntermediateVerbatim = response.transcription.isIntermediateVerbatim,
                statusDetail = "Intermediate transcript received (not Wispr-final).",
                updatedAtMillis = clock(),
            ),
        )

        val storedTts = ttsBridgeStorage.decodeBase64AndStore(
            replySessionId = replySessionId,
            ttsAudio = response.ttsAudio,
            nowMillis = clock(),
        ).getOrElse { error ->
            return publishFailure(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.FAILED,
                message = error.message ?: "Invalid TTS audio returned by backend.",
                transcript = transcript,
                isVerbatim = response.transcription.isIntermediateVerbatim,
            )
        }

        val sessionSnapshot = repository.getReplySession(replySessionId)
        if (sessionSnapshot?.status == ReplySessionStatus.TRANSFERRING) {
            repository.transitionReplySession(
                replySessionId = replySessionId,
                event = ReplySessionEvent.BeginAiBridging(timestampMillis = clock()),
            )
        }

        ttsPlaybackBridge?.prepareSession(replySessionId)

        val readyState = SessionSpeechProcessingState(
            replySessionId = replySessionId,
            stage = SpeechBridgeStage.PREPARING_AUDIO_BRIDGE,
            intermediateTranscript = transcript,
            isIntermediateVerbatim = response.transcription.isIntermediateVerbatim,
            ttsAudioRecord = storedTts,
            statusDetail = "TTS bridge WAV cached locally (${storedTts.durationMillis} ms). Manual playback ready below.",
            updatedAtMillis = clock(),
        )
        updateSessionState(readyState)
        return readyState
    }

    fun cancelAndCleanup(replySessionId: String) {
        inFlightJobs.remove(replySessionId)?.cancel()
        handleCancelledCleanup(replySessionId)
    }

    fun cleanupCompletedSession(replySessionId: String) {
        inFlightJobs.remove(replySessionId)?.cancel()
        completedOrActiveKeys.remove(replySessionId)
        ttsPlaybackBridge?.cancelAndReleaseSession(replySessionId)
        audioStorageManager.deleteAudioForSession(replySessionId)
        ttsBridgeStorage.deleteTtsAudioForSession(replySessionId)
        _sessionStates.update { it - replySessionId }
    }

    private fun handleCancelledCleanup(replySessionId: String) {
        completedOrActiveKeys.remove(replySessionId)
        ttsPlaybackBridge?.cancelAndReleaseSession(replySessionId)
        audioStorageManager.deleteAudioForSession(replySessionId)
        ttsBridgeStorage.deleteTtsAudioForSession(replySessionId)
        updateSessionState(
            SessionSpeechProcessingState(
                replySessionId = replySessionId,
                stage = SpeechBridgeStage.CANCELLED,
                statusDetail = "Speech processing cancelled and temporary audio cleaned up.",
                updatedAtMillis = clock(),
            ),
        )
    }

    private fun publishFailure(
        replySessionId: String,
        stage: SpeechBridgeStage,
        message: String,
        transcript: String? = null,
        isVerbatim: Boolean = false,
    ): SessionSpeechProcessingState {
        ttsPlaybackBridge?.cancelAndReleaseSession(replySessionId)
        ttsBridgeStorage.deleteTtsAudioForSession(replySessionId)
        val failed = SessionSpeechProcessingState(
            replySessionId = replySessionId,
            stage = stage,
            intermediateTranscript = transcript,
            isIntermediateVerbatim = isVerbatim,
            errorMessage = message,
            updatedAtMillis = clock(),
        )
        updateSessionState(failed)
        return failed
    }

    private fun updateSessionState(state: SessionSpeechProcessingState) {
        _sessionStates.update { current ->
            current + (state.replySessionId to state)
        }
    }
}
