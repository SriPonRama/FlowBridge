package com.flowbridge.companion.wear.communication

import android.content.Context
import android.net.Uri
import android.util.Log
import com.flowbridge.companion.wear.data.PhoneConnectionState
import com.flowbridge.companion.wear.data.WatchRepository
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.CancelReplyRequest
import com.flowbridge.shared.protocol.MessageListPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.SendReplyRequest
import com.flowbridge.shared.protocol.StartReplyRequest
import com.flowbridge.shared.protocol.SubmitDraftReplyRequest
import com.flowbridge.shared.protocol.WearCommand
import com.flowbridge.shared.protocol.WearDataPaths
import com.flowbridge.shared.protocol.WearProtocolCodec
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.NodeClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Watch-side Wear OS Data Layer client managing phone node discovery,
 * DataClient notification hydration, and MessageClient reply commands.
 */
class WatchWearDataLayerClient(
    context: Context,
    private val repository: WatchRepository,
) {
    private val appContext = context.applicationContext
    private val nodeClient: NodeClient by lazy { Wearable.getNodeClient(appContext) }
    private val messageClient: MessageClient by lazy { Wearable.getMessageClient(appContext) }
    private val dataClient: DataClient by lazy { Wearable.getDataClient(appContext) }
    private val transferredOrInFlightSessions = ConcurrentHashMap.newKeySet<String>()

    suspend fun refreshPhoneConnection(): Node? {
        if (!isPlayServicesAvailable()) {
            repository.updatePhoneConnection(
                PhoneConnectionState(
                    isConnected = false,
                    localApplicationId = appContext.packageName,
                    errorMessage = "Google Play Services unavailable on watch.",
                ),
            )
            return null
        }

        return try {
            val nodes = withTimeoutOrNull(TIMEOUT_MS) {
                nodeClient.connectedNodes.await()
            }
            if (nodes == null) {
                repository.updatePhoneConnection(
                    PhoneConnectionState(
                        isConnected = false,
                        localApplicationId = appContext.packageName,
                        errorMessage = "Timed out checking paired phone connection.",
                    ),
                )
                null
            } else {
                val primaryNode = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
                repository.updatePhoneConnection(
                    PhoneConnectionState(
                        isConnected = primaryNode != null,
                        connectedNodeName = primaryNode?.displayName,
                        localApplicationId = appContext.packageName,
                        lastSyncedAtMillis = repository.phoneConnection.value.lastSyncedAtMillis,
                        errorMessage = if (primaryNode == null) {
                            "Phone companion not connected"
                        } else {
                            null
                        },
                    ),
                )
                primaryNode
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Failed querying phone nodes: ${ex.message}")
            repository.updatePhoneConnection(
                PhoneConnectionState(
                    isConnected = false,
                    localApplicationId = appContext.packageName,
                    errorMessage = "Connection error: ${ex.message ?: "unknown"}",
                ),
            )
            null
        }
    }

    suspend fun hydrateFromDataLayerAndRequestRefresh(): Result<Unit> {
        readCachedMessagesFromDataClient()
        return requestMessagesFromPhone()
    }

    suspend fun readCachedMessagesFromDataClient() {
        if (!isPlayServicesAvailable()) return
        try {
            val uri = Uri.parse("wear://*${WearDataPaths.DATA_MESSAGES_PATH}")
            val items = withTimeoutOrNull(TIMEOUT_MS) {
                dataClient.getDataItems(uri).await()
            } ?: return
            items.use { buffer ->
                for (item in buffer) {
                    val payloadJson = DataMapItem.fromDataItem(item)
                        .dataMap
                        .getString(WearDataPaths.DATA_MESSAGES_KEY)
                        ?: continue
                    val decoded = runCatching {
                        WearProtocolCodec.json.decodeFromString(
                            MessageListPayload.serializer(),
                            payloadJson,
                        )
                    }.getOrNull()
                    if (decoded != null) {
                        repository.updateNotifications(decoded.messages, decoded.generatedAtMillis)
                    }
                }
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Unable to read cached DataItems: ${ex.message}")
        }
    }

    suspend fun requestMessagesFromPhone(): Result<Unit> {
        val node = refreshPhoneConnection()
            ?: return Result.failure(IllegalStateException("Phone companion is not connected."))
        return sendRawCommand(
            nodeId = node.id,
            bytes = WearProtocolCodec.encodeEnvelope(command = WearCommand.GET_MESSAGES),
        )
    }

    suspend fun sendStartReply(request: StartReplyRequest): Result<Unit> =
        sendTypedCommand(WearCommand.START_REPLY, StartReplyRequest.serializer(), request)

    suspend fun sendRecordingStarted(payload: RecordingStartedPayload): Result<Unit> =
        sendTypedCommand(WearCommand.RECORDING_STARTED, RecordingStartedPayload.serializer(), payload)

    suspend fun transferAudioForSession(
        wavFile: File,
        payload: AudioReadyPayload,
    ): Result<Unit> {
        if (!transferredOrInFlightSessions.add(payload.replySessionId)) {
            return Result.failure(
                IllegalStateException("Audio transfer already initiated for this reply session."),
            )
        }

        if (!wavFile.exists() || wavFile.length() <= WavAudioSpec.HEADER_SIZE_BYTES) {
            transferredOrInFlightSessions.remove(payload.replySessionId)
            return Result.failure(IllegalStateException("Recorded WAV file is missing or empty."))
        }

        val wavBytes = runCatching { wavFile.readBytes() }.getOrElse { ex ->
            transferredOrInFlightSessions.remove(payload.replySessionId)
            return Result.failure(IllegalStateException("Failed reading audio file: ${ex.message}"))
        }

        val validation = WavHeaderCodec.validateWavBytes(wavBytes)
        if (validation.isFailure) {
            transferredOrInFlightSessions.remove(payload.replySessionId)
            return Result.failure(
                validation.exceptionOrNull() ?: IllegalStateException("Audio format validation failed."),
            )
        }

        val node = refreshPhoneConnection()
        if (node == null) {
            transferredOrInFlightSessions.remove(payload.replySessionId)
            return Result.failure(IllegalStateException("Phone companion is not connected."))
        }

        return try {
            val metadataJson = WearProtocolCodec.json.encodeToString(
                AudioReadyPayload.serializer(),
                payload,
            )
            val dataRequest = PutDataMapRequest.create(payload.assetDataPath).apply {
                dataMap.putAsset(WearDataPaths.DATA_AUDIO_ASSET_KEY, Asset.createFromBytes(wavBytes))
                dataMap.putString(WearDataPaths.DATA_AUDIO_META_KEY, metadataJson)
            }.asPutDataRequest().setUrgent()

            val dataStored = withTimeoutOrNull(AUDIO_TRANSFER_TIMEOUT_MS) {
                dataClient.putDataItem(dataRequest).await()
            }
            if (dataStored == null) {
                transferredOrInFlightSessions.remove(payload.replySessionId)
                return Result.failure(IllegalStateException("Timed out uploading audio Asset to Data Layer."))
            }

            val notifyBytes = WearProtocolCodec.encodeEnvelope(
                command = WearCommand.AUDIO_READY,
                serializer = AudioReadyPayload.serializer(),
                payload = payload,
            )
            sendRawCommand(node.id, notifyBytes).onFailure {
                transferredOrInFlightSessions.remove(payload.replySessionId)
            }
        } catch (ex: Exception) {
            transferredOrInFlightSessions.remove(payload.replySessionId)
            Log.w(TAG, "Audio Data Layer upload failed: ${ex.message}")
            Result.failure(IllegalStateException("Audio transfer failed: ${ex.message ?: "unknown error"}"))
        }
    }

    suspend fun cleanupSessionAudio(replySessionId: String, wavFile: File?) {
        transferredOrInFlightSessions.remove(replySessionId)
        if (wavFile != null && wavFile.exists()) {
            runCatching { wavFile.delete() }
        }
        if (isPlayServicesAvailable()) {
            runCatching {
                val uri = Uri.parse("wear://*${WearDataPaths.audioPathForSession(replySessionId)}")
                dataClient.deleteDataItems(uri).await()
            }
        }
    }

    suspend fun sendSubmitDraft(request: SubmitDraftReplyRequest): Result<Unit> =
        sendTypedCommand(WearCommand.PROCESS_REPLY, SubmitDraftReplyRequest.serializer(), request)

    suspend fun sendApprovedReply(request: SendReplyRequest): Result<Unit> =
        sendTypedCommand(WearCommand.SEND_REPLY, SendReplyRequest.serializer(), request)

    suspend fun sendCancelReply(request: CancelReplyRequest): Result<Unit> =
        sendTypedCommand(WearCommand.CANCEL_REPLY, CancelReplyRequest.serializer(), request)

    private suspend fun <T> sendTypedCommand(
        command: WearCommand,
        serializer: KSerializer<T>,
        payload: T,
    ): Result<Unit> {
        val node = refreshPhoneConnection()
            ?: return Result.failure(IllegalStateException("Phone companion is not connected."))
        val bytes = WearProtocolCodec.encodeEnvelope(
            command = command,
            serializer = serializer,
            payload = payload,
        )
        return sendRawCommand(node.id, bytes)
    }

    private suspend fun sendRawCommand(nodeId: String, bytes: ByteArray): Result<Unit> {
        return try {
            val result = withTimeoutOrNull(TIMEOUT_MS) {
                messageClient.sendMessage(nodeId, WearDataPaths.COMMAND_PATH_PREFIX, bytes).await()
            }
            if (result == null) {
                Result.failure(IllegalStateException("Timed out waiting for Wear Data Layer send."))
            } else {
                Result.success(Unit)
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Failed sending command to phone: ${ex.message}")
            Result.failure(IllegalStateException("Failed to reach phone companion: ${ex.message}"))
        }
    }

    private fun isPlayServicesAvailable(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) ==
            ConnectionResult.SUCCESS

    private companion object {
        const val TAG = "WatchWearDataLayer"
        const val TIMEOUT_MS = 8_000L
        const val AUDIO_TRANSFER_TIMEOUT_MS = 15_000L
    }
}
