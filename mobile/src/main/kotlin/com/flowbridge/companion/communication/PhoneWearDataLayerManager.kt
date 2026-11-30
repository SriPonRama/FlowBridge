package com.flowbridge.companion.communication

import android.content.Context
import android.net.Uri
import android.util.Log
import com.flowbridge.companion.data.repository.NotificationRepository
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.protocol.MessageListPayload
import com.flowbridge.shared.protocol.ProcessingStatusPayload
import com.flowbridge.shared.protocol.SharedNotificationSummary
import com.flowbridge.shared.protocol.WearCommand
import com.flowbridge.shared.protocol.WearDataPaths
import com.flowbridge.shared.protocol.WearProtocolCodec
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.NodeClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import java.io.ByteArrayOutputStream

/**
 * Manages Wear OS Data Layer communication on the phone companion:
 * - Node discovery and live connection state
 * - Structured notification syncing via DataClient
 * - Command & reply status messaging via MessageClient
 */
class PhoneWearDataLayerManager(
    context: Context,
    private val repository: NotificationRepository,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val nodeClient: NodeClient by lazy { Wearable.getNodeClient(appContext) }
    private val messageClient: MessageClient by lazy { Wearable.getMessageClient(appContext) }
    private val dataClient: DataClient by lazy { Wearable.getDataClient(appContext) }

    private val _watchConnectionState = MutableStateFlow(
        WatchConnectionState(localApplicationId = appContext.packageName),
    )
    val watchConnectionState: StateFlow<WatchConnectionState> = _watchConnectionState.asStateFlow()

    suspend fun refreshConnectionState(): List<Node> {
        if (!isPlayServicesAvailable()) {
            _watchConnectionState.value = WatchConnectionState(
                isConnected = false,
                localApplicationId = appContext.packageName,
                lastError = "Google Play Services unavailable on this device.",
            )
            return emptyList()
        }

        return try {
            val nodes = withTimeoutOrNull(NODE_QUERY_TIMEOUT_MS) {
                nodeClient.connectedNodes.await()
            }
            if (nodes == null) {
                _watchConnectionState.value = _watchConnectionState.value.copy(
                    isConnected = false,
                    connectedNodeCount = 0,
                    connectedNodeNames = emptyList(),
                    lastError = "Timed out checking Wear OS connected nodes.",
                )
                emptyList()
            } else {
                val wasDisconnected = !_watchConnectionState.value.isConnected
                _watchConnectionState.value = _watchConnectionState.value.copy(
                    isConnected = nodes.isNotEmpty(),
                    connectedNodeCount = nodes.size,
                    connectedNodeNames = nodes.map { it.displayName },
                    localApplicationId = appContext.packageName,
                    lastError = null,
                )
                if (wasDisconnected && nodes.isNotEmpty()) {
                    syncNotificationsAsync()
                }
                nodes
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Failed to query connected Wear OS nodes: ${ex.message}")
            _watchConnectionState.value = _watchConnectionState.value.copy(
                isConnected = false,
                connectedNodeCount = 0,
                connectedNodeNames = emptyList(),
                lastError = "Wear OS node check failed: ${ex.message ?: "unknown error"}",
            )
            emptyList()
        }
    }

    fun syncNotificationsAsync() {
        scope.launch {
            syncNotificationsToWatch()
        }
    }

    suspend fun syncNotificationsToWatch(targetNodeId: String? = null): Result<Unit> {
        val summaries = repository.getSharedNotificationSummaries()
        val now = System.currentTimeMillis()
        val payload = MessageListPayload(
            messages = summaries,
            generatedAtMillis = now,
        )

        val nodes = refreshConnectionState()
        if (!isPlayServicesAvailable()) {
            return Result.failure(IllegalStateException("Google Play Services unavailable"))
        }

        return try {
            // Persist structured notification list in DataClient for reliable watch hydration.
            val payloadJson = WearProtocolCodec.json.encodeToString(
                MessageListPayload.serializer(),
                payload,
            )
            val request = PutDataMapRequest.create(WearDataPaths.DATA_MESSAGES_PATH).apply {
                dataMap.putString(WearDataPaths.DATA_MESSAGES_KEY, payloadJson)
            }.asPutDataRequest().setUrgent()

            withTimeoutOrNull(TRANSFER_TIMEOUT_MS) {
                dataClient.putDataItem(request).await()
            } ?: return Result.failure(IllegalStateException("Timed out writing DataItem to watch."))

            // Also send lightweight MESSAGE_LIST notification to active nodes for immediate UI refresh.
            val recipientIds = if (targetNodeId != null) {
                listOf(targetNodeId)
            } else {
                nodes.map { it.id }
            }
            val bytes = WearProtocolCodec.encodeEnvelope(
                command = WearCommand.MESSAGE_LIST,
                serializer = MessageListPayload.serializer(),
                payload = payload,
                sentAtMillis = now,
            )
            recipientIds.forEach { nodeId ->
                withTimeoutOrNull(TRANSFER_TIMEOUT_MS) {
                    messageClient.sendMessage(nodeId, WearDataPaths.COMMAND_PATH_PREFIX, bytes).await()
                }
            }

            _watchConnectionState.value = _watchConnectionState.value.copy(
                lastSyncAtMillis = now,
                lastError = null,
            )
            Log.d(TAG, "Synced ${summaries.size} WhatsApp notification summaries to Wear Data Layer")
            Result.success(Unit)
        } catch (ex: Exception) {
            Log.w(TAG, "Failed syncing notifications to watch: ${ex.message}")
            _watchConnectionState.value = _watchConnectionState.value.copy(
                lastError = "Sync failed: ${ex.message ?: "unknown error"}",
            )
            Result.failure(ex)
        }
    }

    suspend fun <T> sendCommand(
        nodeId: String,
        command: WearCommand,
        serializer: KSerializer<T>,
        payload: T,
    ): Result<Unit> {
        if (!isPlayServicesAvailable()) {
            return Result.failure(IllegalStateException("Google Play Services unavailable"))
        }
        return try {
            val bytes = WearProtocolCodec.encodeEnvelope(
                command = command,
                serializer = serializer,
                payload = payload,
            )
            val sent = withTimeoutOrNull(TRANSFER_TIMEOUT_MS) {
                messageClient.sendMessage(nodeId, WearDataPaths.COMMAND_PATH_PREFIX, bytes).await()
            }
            if (sent == null) {
                Result.failure(IllegalStateException("Timed out sending $command to watch node."))
            } else {
                Result.success(Unit)
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Failed sending $command to watch: ${ex.message}")
            Result.failure(ex)
        }
    }

    suspend fun broadcastProcessingStatus(
        payload: ProcessingStatusPayload,
        targetNodeId: String? = null,
    ) {
        if (!isPlayServicesAvailable()) return
        val recipientIds = if (targetNodeId != null) {
            listOf(targetNodeId)
        } else {
            refreshConnectionState().map { it.id }
        }
        recipientIds.forEach { nodeId ->
            sendCommand(
                nodeId = nodeId,
                command = WearCommand.PROCESSING_STATUS,
                serializer = ProcessingStatusPayload.serializer(),
                payload = payload,
            )
        }
    }

    suspend fun readAndDeleteAudioAsset(assetDataPath: String): Result<ByteArray> {
        if (!isPlayServicesAvailable()) {
            return Result.failure(IllegalStateException("Google Play Services unavailable"))
        }
        val uri = Uri.parse("wear://*$assetDataPath")

        repeat(AUDIO_DATAITEM_POLL_ATTEMPTS) { attempt ->
            val items = withTimeoutOrNull(TRANSFER_TIMEOUT_MS) {
                dataClient.getDataItems(uri).await()
            }
            if (items != null) {
                var assetBytes: ByteArray? = null
                var readFailure: Throwable? = null
                items.use { buffer ->
                    val firstItem = buffer.firstOrNull()
                    if (firstItem != null) {
                        val asset = DataMapItem.fromDataItem(firstItem)
                            .dataMap
                            .getAsset(WearDataPaths.DATA_AUDIO_ASSET_KEY)
                        if (asset == null) {
                            readFailure = IllegalStateException("Audio Asset missing in DataItem.")
                        } else {
                            assetBytes = readBoundedAssetBytes(asset)
                        }
                    }
                }
                readFailure?.let { failure ->
                    runCatching { dataClient.deleteDataItems(uri).await() }
                    return Result.failure(failure)
                }
                assetBytes?.let { bytes ->
                    runCatching { dataClient.deleteDataItems(uri).await() }
                    return Result.success(bytes)
                }
            }
            if (attempt < AUDIO_DATAITEM_POLL_ATTEMPTS - 1) {
                delay(AUDIO_DATAITEM_POLL_DELAY_MS)
            }
        }
        return Result.failure(IllegalStateException("Timed out waiting for watch audio Asset in Data Layer."))
    }

    private suspend fun readBoundedAssetBytes(asset: com.google.android.gms.wearable.Asset): ByteArray? {
        val response = withTimeoutOrNull(AUDIO_ASSET_READ_TIMEOUT_MS) {
            dataClient.getFdForAsset(asset).await()
        } ?: return null

        return try {
            response.inputStream.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                val maxAllowed = WavAudioSpec.MAX_WAV_BYTES + 1L
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxAllowed) {
                        throw IllegalArgumentException("Incoming audio asset exceeds maximum allowed size.")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } finally {
            response.release()
        }
    }

    fun updateConnectionFromWatchMessage() {
        scope.launch {
            refreshConnectionState()
        }
    }

    private fun isPlayServicesAvailable(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) ==
            ConnectionResult.SUCCESS

    companion object {
        private const val TAG = "PhoneWearDataLayer"
        private const val NODE_QUERY_TIMEOUT_MS = 5_000L
        private const val TRANSFER_TIMEOUT_MS = 8_000L
        private const val AUDIO_ASSET_READ_TIMEOUT_MS = 15_000L
        private const val AUDIO_DATAITEM_POLL_ATTEMPTS = 8
        private const val AUDIO_DATAITEM_POLL_DELAY_MS = 350L

        fun toMessageListPayload(summaries: List<SharedNotificationSummary>, now: Long): MessageListPayload =
            MessageListPayload(messages = summaries, generatedAtMillis = now)
    }
}
