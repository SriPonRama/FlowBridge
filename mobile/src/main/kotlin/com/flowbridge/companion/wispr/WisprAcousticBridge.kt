package com.flowbridge.companion.wispr

import com.flowbridge.companion.audio.TtsBridgeAudioRecord
import com.flowbridge.companion.audio.TtsBridgeStorage
import com.flowbridge.companion.audio.TtsPlaybackBridge
import com.flowbridge.companion.audio.TtsPlaybackSnapshot
import com.flowbridge.companion.audio.TtsPlaybackState
import com.flowbridge.shared.session.ReplySession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * Capability boundary for future supported Wispr Flow integrations.
 * No public Wispr Android SDK, Bubble trigger API, or external text-insertion callback
 * exists in this project; Phase E4 relies solely on manual Bubble activation alongside
 * an optional acoustic playback experiment.
 */
interface WisprIntegrationStrategy {
    val strategyName: String
    val supportsProgrammaticBubbleActivation: Boolean
    val supportsTranscriptionCallback: Boolean
}

object ExperimentalAcousticStrategy : WisprIntegrationStrategy {
    override val strategyName: String = "Experimental Acoustic Bridge (Manual Wispr Bubble)"
    override val supportsProgrammaticBubbleActivation: Boolean = false
    override val supportsTranscriptionCallback: Boolean = false
}

data class WisprAcousticBridgeState(
    val replySessionId: String,
    val strategyName: String = ExperimentalAcousticStrategy.strategyName,
    val isTtsAudioAvailable: Boolean = false,
    val audioDurationMillis: Long? = null,
    val sampleRateHz: Int? = null,
    val playbackState: TtsPlaybackState? = null,
    val experimentStatusLabel: String = STATUS_UNAVAILABLE,
    val experimentDetail: String = DEFAULT_UNAVAILABLE_DETAIL,
    val experimentalWarning: String = EXPERIMENTAL_WARNING_TEXT,
    val manualInstructions: List<String> = DEFAULT_INSTRUCTIONS,
    val errorMessage: String? = null,
    val canPlay: Boolean = false,
    val canPause: Boolean = false,
    val canResume: Boolean = false,
    val canStop: Boolean = false,
    val requiresExplicitUserAction: Boolean = true,
) {
    companion object {
        const val STATUS_UNAVAILABLE = "TTS audio unavailable"
        const val STATUS_READY = "TTS audio ready for manual playback"
        const val STATUS_PLAYING = "Playing TTS audio (experimental acoustic bridge)"
        const val STATUS_PAUSED = "TTS playback paused"
        const val STATUS_PLAYBACK_COMPLETED = "TTS playback completed"
        const val STATUS_PLAYBACK_FAILED = "TTS playback failed"

        const val DEFAULT_UNAVAILABLE_DETAIL =
            "Waiting for validated TTS WAV output for this reply session."

        const val EXPERIMENTAL_WARNING_TEXT =
            "Experimental Acoustic Bridge: Android speaker playback does NOT guarantee Wispr Flow microphone capture. " +
                "Audio focus does not route speaker output into Wispr, and FlowBridge cannot detect whether Wispr received or processed audio."

        val DEFAULT_INSTRUCTIONS = listOf(
            "1. Tap \"Focus Reply Text Field\" below so the text box has cursor focus.",
            "2. Manually tap the official Wispr Flow Bubble to start dictation.",
            "3. Tap \"Play\" here to play the Google TTS bridge audio aloud near the microphone.",
            "4. Review or edit the inserted text, then tap Preview and Approve & Send.",
        )
    }
}

/**
 * Isolated experimental Phase E4 coordinator bridging cached Google TTS WAV playback
 * to user-operated Wispr Flow dictation.
 *
 * Strictly enforces:
 * - No AccessibilityService or automated gesture/Bubble invocation.
 * - No undocumented APIs or private Wispr storage inspection.
 * - Explicit user tap required before any playback starts (never auto-plays).
 * - Playback state is bound strictly per [replySessionId].
 * - Never transitions [ReplySession] into WISPR_PROCESSING or AWAITING_APPROVAL.
 */
class WisprAcousticBridge(
    private val ttsBridgeStorage: TtsBridgeStorage,
    private val playbackBridge: TtsPlaybackBridge,
    private val sessionProvider: (String) -> ReplySession?,
    val strategy: WisprIntegrationStrategy = ExperimentalAcousticStrategy,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {

    private val _bridgeStates = MutableStateFlow<Map<String, WisprAcousticBridgeState>>(emptyMap())
    val bridgeStates: StateFlow<Map<String, WisprAcousticBridgeState>> = _bridgeStates.asStateFlow()

    init {
        scope.launch {
            playbackBridge.playbackStates.collect { snapshots ->
                syncSnapshots(snapshots)
            }
        }
    }

    fun getStateForSession(replySessionId: String): WisprAcousticBridgeState {
        return _bridgeStates.value[replySessionId] ?: computeStateForSession(
            replySessionId = replySessionId,
            snapshot = playbackBridge.getSnapshot(replySessionId),
        )
    }

    fun refreshSessionAvailability(replySessionId: String): WisprAcousticBridgeState {
        if (replySessionId.isNotBlank() &&
            playbackBridge.getSnapshot(replySessionId) == null &&
            validTtsRecordOrNull(replySessionId) != null
        ) {
            playbackBridge.prepareSession(replySessionId)
        }
        val state = computeStateForSession(
            replySessionId = replySessionId,
            snapshot = playbackBridge.getSnapshot(replySessionId),
        )
        publishSessionState(state)
        return state
    }

    fun startManualPlayback(replySessionId: String): Result<TtsPlaybackSnapshot> {
        val session = sessionProvider(replySessionId)
        if (session == null || session.status.isTerminal) {
            val err = IllegalStateException("Cannot start TTS playback for missing or terminal session.")
            publishSessionState(computeStateForSession(replySessionId, playbackBridge.getSnapshot(replySessionId)))
            return Result.failure(err)
        }

        val result = playbackBridge.playSession(replySessionId)
        publishSessionState(computeStateForSession(replySessionId, playbackBridge.getSnapshot(replySessionId)))
        return result
    }

    fun pauseManualPlayback(replySessionId: String): Result<TtsPlaybackSnapshot> {
        val result = playbackBridge.pauseSession(replySessionId)
        publishSessionState(computeStateForSession(replySessionId, playbackBridge.getSnapshot(replySessionId)))
        return result
    }

    fun resumeManualPlayback(replySessionId: String): Result<TtsPlaybackSnapshot> {
        val result = playbackBridge.resumeSession(replySessionId)
        publishSessionState(computeStateForSession(replySessionId, playbackBridge.getSnapshot(replySessionId)))
        return result
    }

    fun stopManualPlayback(replySessionId: String): Result<TtsPlaybackSnapshot> {
        val result = playbackBridge.stopSession(replySessionId)
        publishSessionState(computeStateForSession(replySessionId, playbackBridge.getSnapshot(replySessionId)))
        return result
    }

    /**
     * Prevents audio from a previous session from continuing to play when switching sessions
     * or clearing selection in the Reply Editor.
     */
    fun onSelectedSessionChanged(selectedSessionId: String?) {
        playbackBridge.playbackStates.value.forEach { (sessionId, snapshot) ->
            if (sessionId != selectedSessionId &&
                (snapshot.state == TtsPlaybackState.PLAYING || snapshot.state == TtsPlaybackState.PAUSED)
            ) {
                playbackBridge.stopSession(
                    replySessionId = sessionId,
                    detail = "Playback stopped because another reply session is active.",
                )
            }
        }
        if (selectedSessionId != null) {
            refreshSessionAvailability(selectedSessionId)
        }
    }

    fun onAppBackgrounded() {
        playbackBridge.handleAppBackgrounded()
        syncSnapshots(playbackBridge.playbackStates.value)
    }

    fun cancelSessionBridge(replySessionId: String) {
        playbackBridge.cancelAndReleaseSession(replySessionId)
        _bridgeStates.update { it - replySessionId }
    }

    private fun syncSnapshots(snapshots: Map<String, TtsPlaybackSnapshot>) {
        val sessionIds = snapshots.keys + _bridgeStates.value.keys
        val updated = buildMap {
            sessionIds.forEach { id ->
                val session = sessionProvider(id)
                if (session != null && !session.status.isTerminal) {
                    put(id, computeStateForSession(id, snapshots[id]))
                }
            }
        }
        _bridgeStates.value = updated
    }

    private fun publishSessionState(state: WisprAcousticBridgeState) {
        _bridgeStates.update { it + (state.replySessionId to state) }
    }

    private fun computeStateForSession(
        replySessionId: String,
        snapshot: TtsPlaybackSnapshot?,
    ): WisprAcousticBridgeState {
        val session = sessionProvider(replySessionId)
        if (session == null || session.status.isTerminal) {
            return WisprAcousticBridgeState(
                replySessionId = replySessionId,
                strategyName = strategy.strategyName,
                isTtsAudioAvailable = false,
                experimentStatusLabel = WisprAcousticBridgeState.STATUS_UNAVAILABLE,
                experimentDetail = "Session is inactive or already completed.",
            )
        }

        val record = validTtsRecordOrNull(replySessionId)
        val hasAudio = record != null
        val durationMs = snapshot?.durationMillis?.takeIf { it > 0L } ?: record?.durationMillis

        if (!hasAudio) {
            val failedDetail = if (snapshot?.state == TtsPlaybackState.FAILED && snapshot.errorMessage != null) {
                snapshot.errorMessage
            } else {
                WisprAcousticBridgeState.DEFAULT_UNAVAILABLE_DETAIL
            }
            return WisprAcousticBridgeState(
                replySessionId = replySessionId,
                strategyName = strategy.strategyName,
                isTtsAudioAvailable = false,
                playbackState = snapshot?.state,
                experimentStatusLabel = if (snapshot?.state == TtsPlaybackState.FAILED) {
                    WisprAcousticBridgeState.STATUS_PLAYBACK_FAILED
                } else {
                    WisprAcousticBridgeState.STATUS_UNAVAILABLE
                },
                experimentDetail = failedDetail,
                errorMessage = snapshot?.errorMessage,
            )
        }

        val effectivePlaybackState = snapshot?.state ?: TtsPlaybackState.READY
        return when (effectivePlaybackState) {
            TtsPlaybackState.READY -> WisprAcousticBridgeState(
                replySessionId = replySessionId,
                strategyName = strategy.strategyName,
                isTtsAudioAvailable = true,
                audioDurationMillis = durationMs,
                sampleRateHz = record.sampleRateHz,
                playbackState = TtsPlaybackState.READY,
                experimentStatusLabel = WisprAcousticBridgeState.STATUS_READY,
                experimentDetail = snapshot?.statusDetail
                    ?: "Validated TTS WAV ready. Focus the text box and open the Wispr Flow Bubble before tapping Play.",
                canPlay = true,
            )

            TtsPlaybackState.PLAYING -> WisprAcousticBridgeState(
                replySessionId = replySessionId,
                strategyName = strategy.strategyName,
                isTtsAudioAvailable = true,
                audioDurationMillis = durationMs,
                sampleRateHz = record.sampleRateHz,
                playbackState = TtsPlaybackState.PLAYING,
                experimentStatusLabel = WisprAcousticBridgeState.STATUS_PLAYING,
                experimentDetail = "Playing TTS WAV aloud. FlowBridge cannot confirm whether Wispr Flow is capturing speaker audio.",
                canPause = true,
                canStop = true,
            )

            TtsPlaybackState.PAUSED -> WisprAcousticBridgeState(
                replySessionId = replySessionId,
                strategyName = strategy.strategyName,
                isTtsAudioAvailable = true,
                audioDurationMillis = durationMs,
                sampleRateHz = record.sampleRateHz,
                playbackState = TtsPlaybackState.PAUSED,
                experimentStatusLabel = WisprAcousticBridgeState.STATUS_PAUSED,
                experimentDetail = snapshot?.statusDetail ?: "TTS playback paused. Resume or stop when ready.",
                canResume = true,
                canStop = true,
            )

            TtsPlaybackState.COMPLETED -> WisprAcousticBridgeState(
                replySessionId = replySessionId,
                strategyName = strategy.strategyName,
                isTtsAudioAvailable = true,
                audioDurationMillis = durationMs,
                sampleRateHz = record.sampleRateHz,
                playbackState = TtsPlaybackState.COMPLETED,
                experimentStatusLabel = WisprAcousticBridgeState.STATUS_PLAYBACK_COMPLETED,
                experimentDetail = "TTS playback completed on device audio output. Check the text field below to see if Wispr Flow inserted text; Wispr receipt is NOT verified automatically.",
                canPlay = true,
            )

            TtsPlaybackState.FAILED -> WisprAcousticBridgeState(
                replySessionId = replySessionId,
                strategyName = strategy.strategyName,
                isTtsAudioAvailable = true,
                audioDurationMillis = durationMs,
                sampleRateHz = record.sampleRateHz,
                playbackState = TtsPlaybackState.FAILED,
                experimentStatusLabel = WisprAcousticBridgeState.STATUS_PLAYBACK_FAILED,
                experimentDetail = snapshot?.errorMessage ?: "Android TTS playback failed.",
                errorMessage = snapshot?.errorMessage,
                canPlay = true,
            )
        }
    }

    private fun validTtsRecordOrNull(replySessionId: String): TtsBridgeAudioRecord? {
        val record = ttsBridgeStorage.getTtsAudio(replySessionId) ?: return null
        val file = File(record.filePath)
        return if (file.exists() && file.length() == record.byteSize) record else null
    }
}
