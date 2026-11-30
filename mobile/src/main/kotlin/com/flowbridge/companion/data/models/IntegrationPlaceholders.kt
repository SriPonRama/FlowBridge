package com.flowbridge.companion.data.models

import com.flowbridge.shared.protocol.SharedNotificationSummary
import com.flowbridge.shared.session.ReplySession

/**
 * Explicit placeholder state for integrations scheduled for Phases B–F.
 */
enum class IntegrationImplementationState {
    NOT_IMPLEMENTED,
}

data class IntegrationPlaceholderInfo(
    val name: String,
    val targetPhase: String,
    val state: IntegrationImplementationState = IntegrationImplementationState.NOT_IMPLEMENTED,
    val statusLabel: String = "NOT IMPLEMENTED",
    val summary: String,
)

/**
 * Phase B placeholder: Wear OS Data Layer transport (MessageClient / DataClient).
 */
interface WearCommunicationClient {
    val implementationState: IntegrationImplementationState
        get() = IntegrationImplementationState.NOT_IMPLEMENTED

    suspend fun publishMessages(messages: List<SharedNotificationSummary>): Result<Unit> =
        Result.failure(NotImplementedError("WearCommunicationClient is NOT IMPLEMENTED in Phase A"))
}

/**
 * Phase C placeholder: Watch-to-phone audio asset transfer.
 */
interface AudioTransferManager {
    val implementationState: IntegrationImplementationState
        get() = IntegrationImplementationState.NOT_IMPLEMENTED

    suspend fun receiveAudioForSession(replySessionId: String): Result<ByteArray> =
        Result.failure(NotImplementedError("AudioTransferManager is NOT IMPLEMENTED in Phase A"))
}

/**
 * Phase D placeholder: Python FastAPI Google STT -> Google TTS bridge.
 */
interface SpeechBridgeClient {
    val implementationState: IntegrationImplementationState
        get() = IntegrationImplementationState.NOT_IMPLEMENTED

    suspend fun synthesizeBridgeAudio(
        replySessionId: String,
        watchAudioPcm: ByteArray,
    ): Result<ByteArray> =
        Result.failure(NotImplementedError("SpeechBridgeClient is NOT IMPLEMENTED in Phase A"))
}

/**
 * Phase E placeholder: Isolated Official Wispr Flow integration boundary.
 * Keeps any future visible capture host / focused input field strictly isolated behind this contract.
 */
interface WisprIntegrationManager {
    val implementationState: IntegrationImplementationState
        get() = IntegrationImplementationState.NOT_IMPLEMENTED

    suspend fun activateDictation(): Result<Unit> =
        Result.failure(NotImplementedError("WisprIntegrationManager is NOT IMPLEMENTED in Phase A"))

    suspend fun submitAudioThroughSupportedRoute(audioBytes: ByteArray): Result<Unit> =
        Result.failure(NotImplementedError("WisprIntegrationManager is NOT IMPLEMENTED in Phase A"))

    suspend fun detectCompletion(): Result<Unit> =
        Result.failure(NotImplementedError("WisprIntegrationManager is NOT IMPLEMENTED in Phase A"))

    suspend fun retrievePolishedText(): Result<String> =
        Result.failure(NotImplementedError("WisprIntegrationManager is NOT IMPLEMENTED in Phase A"))
}

/**
 * Phase B/F placeholder: Executes stored WhatsApp RemoteInput + PendingIntent after watch approval.
 */
interface WhatsAppReplyDispatcher {
    val implementationState: IntegrationImplementationState
        get() = IntegrationImplementationState.NOT_IMPLEMENTED

    suspend fun sendApprovedReply(
        replySession: ReplySession,
        approvedText: String,
    ): Result<Unit> =
        Result.failure(NotImplementedError("WhatsAppReplyDispatcher is NOT IMPLEMENTED in Phase A"))
}

/**
 * Default non-functional stubs clearly labeled NOT IMPLEMENTED.
 */
object PhaseAIntegrationPlaceholders {
    val wearCommunication: WearCommunicationClient = object : WearCommunicationClient {}
    val audioTransfer: AudioTransferManager = object : AudioTransferManager {}
    val speechBridge: SpeechBridgeClient = object : SpeechBridgeClient {}
    val wisprIntegration: WisprIntegrationManager = object : WisprIntegrationManager {}
    val whatsAppReplyDispatcher: WhatsAppReplyDispatcher = object : WhatsAppReplyDispatcher {}

    val statusList: List<IntegrationPlaceholderInfo> = listOf(
        IntegrationPlaceholderInfo(
            name = "Android TTS Playback & Experimental Acoustic Bridge (Phase E4)",
            targetPhase = "Phase E4",
            statusLabel = "EXPERIMENTAL",
            summary = "EXPERIMENTAL READY — Manual TTS WAV speaker playback is available in Reply Editor; microphone capture by Official Wispr Flow is unverified and hardware-dependent.",
        ),
        IntegrationPlaceholderInfo(
            name = "Official Wispr Flow Automation / Callback SDK",
            targetPhase = "Phase E4 / F",
            statusLabel = "NOT IMPLEMENTED",
            summary = "NOT IMPLEMENTED — No public Wispr Android SDK, Bubble trigger API, or external text-insertion callback exists; manual Wispr Flow Bubble dictation remains required.",
        ),
    )
}
