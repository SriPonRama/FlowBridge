package com.flowbridge.companion.wear.communication

import android.util.Log
import com.flowbridge.companion.wear.data.WatchServiceLocator
import com.flowbridge.shared.protocol.AudioTransferResultPayload
import com.flowbridge.shared.protocol.MessageListPayload
import com.flowbridge.shared.protocol.PolishedTextPayload
import com.flowbridge.shared.protocol.ProcessingStatusPayload
import com.flowbridge.shared.protocol.ReplyDeliveryResultPayload
import com.flowbridge.shared.protocol.ReplySessionCreatedPayload
import com.flowbridge.shared.protocol.WearCommand
import com.flowbridge.shared.protocol.WearDataPaths
import com.flowbridge.shared.protocol.WearProtocolCodec
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receives notification updates, reply session acknowledgements, and WhatsApp delivery results
 * from the paired Android phone companion.
 */
class WatchWearListenerService : WearableListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        super.onCapabilityChanged(capabilityInfo)
        val client = WatchServiceLocator.getDataLayerClient(applicationContext)
        serviceScope.launch {
            val node = client.refreshPhoneConnection()
            if (node != null) {
                client.hydrateFromDataLayerAndRequestRefresh()
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val repository = WatchServiceLocator.repository
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED &&
                event.dataItem.uri.path == WearDataPaths.DATA_MESSAGES_PATH
            ) {
                val payloadJson = DataMapItem.fromDataItem(event.dataItem)
                    .dataMap
                    .getString(WearDataPaths.DATA_MESSAGES_KEY)
                    ?: continue
                runCatching {
                    WearProtocolCodec.json.decodeFromString(
                        MessageListPayload.serializer(),
                        payloadJson,
                    )
                }.onSuccess { payload ->
                    repository.updateNotifications(payload.messages, payload.generatedAtMillis)
                }
            }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (!messageEvent.path.startsWith(WearDataPaths.COMMAND_PATH_PREFIX)) {
            return
        }

        val repository = WatchServiceLocator.repository
        val envelope = WearProtocolCodec.decodeEnvelope(messageEvent.data).getOrElse { ex ->
            Log.w(TAG, "Ignoring malformed message from phone: ${ex.message}")
            return
        }

        when (envelope.command) {
            WearCommand.MESSAGE_LIST -> {
                WearProtocolCodec.decodePayload(envelope, MessageListPayload.serializer())
                    .onSuccess { payload ->
                        repository.updateNotifications(payload.messages, payload.generatedAtMillis)
                    }
            }

            WearCommand.REPLY_SESSION_CREATED -> {
                WearProtocolCodec.decodePayload(envelope, ReplySessionCreatedPayload.serializer())
                    .onSuccess { payload ->
                        repository.onSessionCreated(payload)
                    }
            }

            WearCommand.POLISHED_TEXT -> {
                WearProtocolCodec.decodePayload(envelope, PolishedTextPayload.serializer())
                    .onSuccess { payload ->
                        repository.onPolishedTextReady(payload)
                    }
            }

            WearCommand.REPLY_SENT, WearCommand.REPLY_FAILED -> {
                WearProtocolCodec.decodePayload(envelope, ReplyDeliveryResultPayload.serializer())
                    .onSuccess { payload ->
                        repository.onDeliveryResult(payload)
                    }
            }

            WearCommand.AUDIO_RECEIVED, WearCommand.AUDIO_FAILED -> {
                WearProtocolCodec.decodePayload(envelope, AudioTransferResultPayload.serializer())
                    .onSuccess { payload ->
                        repository.onAudioTransferResult(payload)
                    }
            }

            WearCommand.PROCESSING_STATUS -> {
                WearProtocolCodec.decodePayload(envelope, ProcessingStatusPayload.serializer())
                    .onSuccess { payload ->
                        repository.onProcessingStatusUpdate(payload)
                    }
            }

            else -> {
                Log.d(TAG, "Ignored non-watch-bound command: ${envelope.command}")
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "WatchWearListener"
    }
}
