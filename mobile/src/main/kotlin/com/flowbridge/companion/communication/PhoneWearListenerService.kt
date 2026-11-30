package com.flowbridge.companion.communication

import android.util.Log
import com.flowbridge.companion.data.repository.FlowBridgeServiceLocator
import com.flowbridge.companion.reply.PhoneAudioTransferCoordinator
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.AudioTransferResultPayload
import com.flowbridge.shared.protocol.CancelReplyRequest
import com.flowbridge.shared.protocol.PolishedTextPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.ReplyDeliveryResultPayload
import com.flowbridge.shared.protocol.ReplySessionCreatedPayload
import com.flowbridge.shared.protocol.SendReplyRequest
import com.flowbridge.shared.protocol.StartReplyRequest
import com.flowbridge.shared.protocol.SubmitDraftReplyRequest
import com.flowbridge.shared.protocol.WearCommand
import com.flowbridge.shared.protocol.WearDataPaths
import com.flowbridge.shared.protocol.WearMessageEnvelope
import com.flowbridge.shared.protocol.WearProtocolCodec
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receives commands from the paired Wear OS watch over MessageClient and coordinates
 * notification sync, reply session creation, plain-text approval, and WhatsApp delivery.
 */
class PhoneWearListenerService : WearableListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        super.onCapabilityChanged(capabilityInfo)
        val dataLayerManager = FlowBridgeServiceLocator.getWearDataLayerManager(applicationContext)
        serviceScope.launch {
            dataLayerManager.refreshConnectionState()
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (!messageEvent.path.startsWith(WearDataPaths.COMMAND_PATH_PREFIX)) {
            return
        }

        val dataLayerManager = FlowBridgeServiceLocator.getWearDataLayerManager(applicationContext)
        val coordinator = FlowBridgeServiceLocator.getReplyCoordinator(applicationContext)
        val audioCoordinator = FlowBridgeServiceLocator.getAudioTransferCoordinator(applicationContext)
        val speechCoordinator = FlowBridgeServiceLocator.getSpeechProcessingCoordinator(applicationContext)
        val sourceNodeId = messageEvent.sourceNodeId

        val envelope = WearProtocolCodec.decodeEnvelope(messageEvent.data).getOrElse { ex ->
            Log.w(TAG, "Ignoring malformed Wear message envelope: ${ex.message}")
            return
        }

        serviceScope.launch {
            dataLayerManager.refreshConnectionState()
            handleEnvelope(
                sourceNodeId = sourceNodeId,
                envelope = envelope,
                dataLayerManager = dataLayerManager,
                coordinator = coordinator,
                audioCoordinator = audioCoordinator,
                speechCoordinator = speechCoordinator,
            )
        }
    }

    private suspend fun handleEnvelope(
        sourceNodeId: String,
        envelope: WearMessageEnvelope,
        dataLayerManager: PhoneWearDataLayerManager,
        coordinator: com.flowbridge.companion.reply.WhatsAppReplyCoordinator,
        audioCoordinator: PhoneAudioTransferCoordinator,
        speechCoordinator: com.flowbridge.companion.reply.SpeechProcessingCoordinator,
    ) {
        when (envelope.command) {
            WearCommand.GET_MESSAGES -> {
                dataLayerManager.syncNotificationsToWatch(targetNodeId = sourceNodeId)
            }

            WearCommand.START_REPLY -> {
                val request = WearProtocolCodec.decodePayload(
                    envelope,
                    StartReplyRequest.serializer(),
                ).getOrElse {
                    sendFailure(
                        dataLayerManager = dataLayerManager,
                        nodeId = sourceNodeId,
                        replySessionId = "",
                        notificationKey = "",
                        message = "Invalid START_REPLY payload from watch.",
                    )
                    return
                }

                coordinator.startReplySession(request)
                    .onSuccess { created ->
                        dataLayerManager.sendCommand(
                            nodeId = sourceNodeId,
                            command = WearCommand.REPLY_SESSION_CREATED,
                            serializer = ReplySessionCreatedPayload.serializer(),
                            payload = created,
                        )
                    }
                    .onFailure { error ->
                        sendFailure(
                            dataLayerManager = dataLayerManager,
                            nodeId = sourceNodeId,
                            replySessionId = "",
                            notificationKey = request.notificationKey,
                            message = error.message ?: "Unable to start reply session.",
                        )
                    }
            }

            WearCommand.PROCESS_REPLY -> {
                val request = WearProtocolCodec.decodePayload(
                    envelope,
                    SubmitDraftReplyRequest.serializer(),
                ).getOrElse {
                    sendFailure(
                        dataLayerManager = dataLayerManager,
                        nodeId = sourceNodeId,
                        replySessionId = "",
                        notificationKey = "",
                        message = "Invalid plain-text draft payload.",
                    )
                    return
                }

                coordinator.submitDraftForApproval(request)
                    .onSuccess { readyPayload ->
                        dataLayerManager.sendCommand(
                            nodeId = sourceNodeId,
                            command = WearCommand.POLISHED_TEXT,
                            serializer = PolishedTextPayload.serializer(),
                            payload = readyPayload,
                        )
                    }
                    .onFailure { error ->
                        sendFailure(
                            dataLayerManager = dataLayerManager,
                            nodeId = sourceNodeId,
                            replySessionId = request.replySessionId,
                            notificationKey = request.notificationKey,
                            message = error.message ?: "Unable to prepare reply for approval.",
                        )
                    }
            }

            WearCommand.SEND_REPLY -> {
                val request = WearProtocolCodec.decodePayload(
                    envelope,
                    SendReplyRequest.serializer(),
                ).getOrElse {
                    sendFailure(
                        dataLayerManager = dataLayerManager,
                        nodeId = sourceNodeId,
                        replySessionId = "",
                        notificationKey = "",
                        message = "Invalid SEND_REPLY payload.",
                    )
                    return
                }

                val result = coordinator.sendApprovedReply(request)
                dataLayerManager.sendCommand(
                    nodeId = sourceNodeId,
                    command = if (result.success) WearCommand.REPLY_SENT else WearCommand.REPLY_FAILED,
                    serializer = ReplyDeliveryResultPayload.serializer(),
                    payload = result,
                )
            }

            WearCommand.RECORDING_STARTED -> {
                val payload = WearProtocolCodec.decodePayload(
                    envelope,
                    RecordingStartedPayload.serializer(),
                ).getOrNull() ?: return
                audioCoordinator.onRecordingStarted(payload)
            }

            WearCommand.AUDIO_READY -> {
                val payload = WearProtocolCodec.decodePayload(
                    envelope,
                    AudioReadyPayload.serializer(),
                ).getOrElse {
                    sendAudioFailure(
                        dataLayerManager = dataLayerManager,
                        nodeId = sourceNodeId,
                        replySessionId = "",
                        notificationKey = "",
                        message = "Invalid AUDIO_READY metadata payload.",
                    )
                    return
                }

                val assetBytes = dataLayerManager.readAndDeleteAudioAsset(payload.assetDataPath)
                    .getOrElse { error ->
                        val result = audioCoordinator.receiveAudioForSession(payload, null)
                        dataLayerManager.sendCommand(
                            nodeId = sourceNodeId,
                            command = WearCommand.AUDIO_FAILED,
                            serializer = AudioTransferResultPayload.serializer(),
                            payload = result.copy(
                                errorMessage = error.message ?: result.errorMessage,
                            ),
                        )
                        return
                    }

                val result = audioCoordinator.receiveAudioForSession(payload, assetBytes)
                dataLayerManager.sendCommand(
                    nodeId = sourceNodeId,
                    command = if (result.success) WearCommand.AUDIO_RECEIVED else WearCommand.AUDIO_FAILED,
                    serializer = AudioTransferResultPayload.serializer(),
                    payload = result,
                )
                if (result.success) {
                    speechCoordinator.onWatchAudioStored(payload.replySessionId)
                    speechCoordinator.processSessionAudioAsync(payload.replySessionId)
                }
            }

            WearCommand.CANCEL_REPLY -> {
                val request = WearProtocolCodec.decodePayload(
                    envelope,
                    CancelReplyRequest.serializer(),
                ).getOrNull() ?: return
                coordinator.cancelReplySession(request)
                audioCoordinator.cleanupAudioForSession(request.replySessionId)
                speechCoordinator.cancelAndCleanup(request.replySessionId)
            }

            else -> {
                Log.d(TAG, "Ignored non-phone-bound command: ${envelope.command}")
            }
        }
    }

    private suspend fun sendAudioFailure(
        dataLayerManager: PhoneWearDataLayerManager,
        nodeId: String,
        replySessionId: String,
        notificationKey: String,
        message: String,
    ) {
        dataLayerManager.sendCommand(
            nodeId = nodeId,
            command = WearCommand.AUDIO_FAILED,
            serializer = AudioTransferResultPayload.serializer(),
            payload = AudioTransferResultPayload(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                senderName = "",
                success = false,
                errorMessage = message,
                completedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun sendFailure(
        dataLayerManager: PhoneWearDataLayerManager,
        nodeId: String,
        replySessionId: String,
        notificationKey: String,
        message: String,
    ) {
        dataLayerManager.sendCommand(
            nodeId = nodeId,
            command = WearCommand.REPLY_FAILED,
            serializer = ReplyDeliveryResultPayload.serializer(),
            payload = ReplyDeliveryResultPayload(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                success = false,
                errorMessage = message,
                completedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PhoneWearListener"
    }
}
