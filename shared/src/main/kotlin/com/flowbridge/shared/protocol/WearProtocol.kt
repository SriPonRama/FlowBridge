package com.flowbridge.shared.protocol

import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.session.ReplySessionStatus
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Wear OS Data Layer paths and command identifiers shared between :mobile and :wear.
 *
 * Notice: PendingIntent and RemoteInput objects are NEVER included here; they remain
 * strictly in memory on the phone companion inside NotificationRepository.
 */
object WearDataPaths {
    const val COMMAND_PATH_PREFIX = "/flowbridge/command"
    const val DATA_MESSAGES_PATH = "/flowbridge/messages"
    const val DATA_MESSAGES_KEY = "messages_payload_json"
    const val DATA_AUDIO_PATH_PREFIX = "/flowbridge/audio"
    const val DATA_AUDIO_ASSET_KEY = "audio_wav_asset"
    const val DATA_AUDIO_META_KEY = "audio_metadata_json"

    fun audioPathForSession(replySessionId: String): String =
        "$DATA_AUDIO_PATH_PREFIX/$replySessionId"
}

/**
 * Protocol commands exchanged over Wear OS MessageClient.
 */
@Serializable
enum class WearCommand {
    GET_MESSAGES,
    MESSAGE_LIST,
    START_REPLY,
    REPLY_SESSION_CREATED,
    RECORDING_STARTED,
    AUDIO_READY,
    AUDIO_RECEIVED,
    AUDIO_FAILED,
    PROCESS_REPLY,
    PROCESSING_STATUS,
    POLISHED_TEXT,
    SEND_REPLY,
    REPLY_SENT,
    REPLY_FAILED,
    CANCEL_REPLY,
}

/**
 * Sanitized notification summary suitable for serialization to the paired Wear OS watch.
 * Does not contain PendingIntent or sensitive OS handles.
 */
@Serializable
data class SharedNotificationSummary(
    val notificationId: String,
    val notificationKey: String,
    val packageName: String,
    val senderName: String,
    val messagePreview: String,
    val receivedTimestampMillis: Long,
    val isReplyAvailable: Boolean,
)

@Serializable
data class MessageListPayload(
    val messages: List<SharedNotificationSummary>,
    val generatedAtMillis: Long,
)

@Serializable
data class StartReplyRequest(
    val notificationId: String,
    val notificationKey: String,
    val requestedAtMillis: Long,
)

@Serializable
data class ReplySessionCreatedPayload(
    val replySessionId: String,
    val notificationId: String,
    val notificationKey: String,
    val senderName: String,
    val createdAtMillis: Long,
)

@Serializable
data class RecordingStartedPayload(
    val replySessionId: String,
    val notificationKey: String,
    val startedAtMillis: Long,
)

@Serializable
data class AudioReadyPayload(
    val replySessionId: String,
    val assetDataPath: String,
    val sampleRateHz: Int = WavAudioSpec.SAMPLE_RATE_HZ,
    val channelCount: Int = WavAudioSpec.CHANNEL_COUNT,
    val encodingBitDepth: Int = WavAudioSpec.BITS_PER_SAMPLE,
    val notificationKey: String = "",
    val senderName: String = "",
    val durationMillis: Long = 0L,
    val byteSize: Long = 0L,
    val mimeType: String = WavAudioSpec.MIME_TYPE,
)

@Serializable
data class AudioTransferResultPayload(
    val replySessionId: String,
    val notificationKey: String,
    val senderName: String,
    val success: Boolean,
    val storedByteSize: Long = 0L,
    val durationMillis: Long = 0L,
    val errorMessage: String? = null,
    val completedAtMillis: Long,
)

/**
 * Phase B plain-text draft submitted from the watch for explicit Send/Cancel review.
 * No AI/Wispr processing is performed on this draft in Phase B.
 */
@Serializable
data class SubmitDraftReplyRequest(
    val replySessionId: String,
    val notificationKey: String,
    val draftText: String,
    val submittedAtMillis: Long,
)

@Serializable
data class ProcessingStatusPayload(
    val replySessionId: String,
    val status: ReplySessionStatus,
    val detail: String? = null,
    val updatedAtMillis: Long,
)

@Serializable
data class PolishedTextPayload(
    val replySessionId: String,
    val notificationKey: String,
    val senderName: String,
    val polishedText: String,
    val readyAtMillis: Long,
)

@Serializable
data class SendReplyRequest(
    val replySessionId: String,
    val notificationKey: String,
    val approvedText: String,
    val approvedAtMillis: Long,
)

@Serializable
data class ReplyDeliveryResultPayload(
    val replySessionId: String,
    val notificationKey: String,
    val success: Boolean,
    val errorMessage: String? = null,
    val completedAtMillis: Long,
)

@Serializable
data class CancelReplyRequest(
    val replySessionId: String,
    val reason: String? = null,
    val cancelledAtMillis: Long,
)

@Serializable
data class WearMessageEnvelope(
    val command: WearCommand,
    val payloadJson: String? = null,
    val sentAtMillis: Long,
)

/**
 * Shared JSON codec for Wear Data Layer messages and DataItems.
 */
object WearProtocolCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeEnvelope(
        command: WearCommand,
        payloadJson: String? = null,
        sentAtMillis: Long = System.currentTimeMillis(),
    ): ByteArray {
        val envelope = WearMessageEnvelope(
            command = command,
            payloadJson = payloadJson,
            sentAtMillis = sentAtMillis,
        )
        return json.encodeToString(WearMessageEnvelope.serializer(), envelope).encodeToByteArray()
    }

    fun <T> encodeEnvelope(
        command: WearCommand,
        serializer: KSerializer<T>,
        payload: T,
        sentAtMillis: Long = System.currentTimeMillis(),
    ): ByteArray = encodeEnvelope(
        command = command,
        payloadJson = json.encodeToString(serializer, payload),
        sentAtMillis = sentAtMillis,
    )

    fun decodeEnvelope(bytes: ByteArray): Result<WearMessageEnvelope> = runCatching {
        json.decodeFromString(WearMessageEnvelope.serializer(), bytes.decodeToString())
    }

    fun <T> decodePayload(envelope: WearMessageEnvelope, serializer: KSerializer<T>): Result<T> =
        runCatching {
            val raw = requireNotNull(envelope.payloadJson) {
                "Missing payloadJson for command ${envelope.command}"
            }
            json.decodeFromString(serializer, raw)
        }
}
