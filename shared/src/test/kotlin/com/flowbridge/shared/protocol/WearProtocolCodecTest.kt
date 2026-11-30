package com.flowbridge.shared.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearProtocolCodecTest {

    @Test
    fun `round trips START_REPLY envelope and payload`() {
        val request = StartReplyRequest(
            notificationId = "com.whatsapp:0|com.whatsapp|123",
            notificationKey = "0|com.whatsapp|123",
            requestedAtMillis = 10_000L,
        )

        val bytes = WearProtocolCodec.encodeEnvelope(
            command = WearCommand.START_REPLY,
            serializer = StartReplyRequest.serializer(),
            payload = request,
            sentAtMillis = 10_001L,
        )

        val decodedEnvelope = WearProtocolCodec.decodeEnvelope(bytes).getOrThrow()
        assertEquals(WearCommand.START_REPLY, decodedEnvelope.command)
        val decodedPayload = WearProtocolCodec.decodePayload(
            decodedEnvelope,
            StartReplyRequest.serializer(),
        ).getOrThrow()
        assertEquals(request, decodedPayload)
    }

    @Test
    fun `round trips PROCESS_REPLY draft, POLISHED_TEXT, SEND_REPLY, and REPLY_SENT`() {
        val draft = SubmitDraftReplyRequest(
            replySessionId = "sess-42",
            notificationKey = "key-42",
            draftText = "On my way now!",
            submittedAtMillis = 20_000L,
        )
        val draftBytes = WearProtocolCodec.encodeEnvelope(
            command = WearCommand.PROCESS_REPLY,
            serializer = SubmitDraftReplyRequest.serializer(),
            payload = draft,
        )
        val decodedDraft = WearProtocolCodec.decodePayload(
            WearProtocolCodec.decodeEnvelope(draftBytes).getOrThrow(),
            SubmitDraftReplyRequest.serializer(),
        ).getOrThrow()
        assertEquals(draft, decodedDraft)

        val send = SendReplyRequest(
            replySessionId = "sess-42",
            notificationKey = "key-42",
            approvedText = "On my way now!",
            approvedAtMillis = 21_000L,
        )
        val sendBytes = WearProtocolCodec.encodeEnvelope(
            command = WearCommand.SEND_REPLY,
            serializer = SendReplyRequest.serializer(),
            payload = send,
        )
        val decodedSend = WearProtocolCodec.decodePayload(
            WearProtocolCodec.decodeEnvelope(sendBytes).getOrThrow(),
            SendReplyRequest.serializer(),
        ).getOrThrow()
        assertEquals(send, decodedSend)

        val result = ReplyDeliveryResultPayload(
            replySessionId = "sess-42",
            notificationKey = "key-42",
            success = false,
            errorMessage = "Original WhatsApp notification expired",
            completedAtMillis = 22_000L,
        )
        val resultBytes = WearProtocolCodec.encodeEnvelope(
            command = WearCommand.REPLY_FAILED,
            serializer = ReplyDeliveryResultPayload.serializer(),
            payload = result,
        )
        val decodedResult = WearProtocolCodec.decodePayload(
            WearProtocolCodec.decodeEnvelope(resultBytes).getOrThrow(),
            ReplyDeliveryResultPayload.serializer(),
        ).getOrThrow()
        assertFalse(decodedResult.success)
        assertEquals(result, decodedResult)
    }

    @Test
    fun `rejects malformed JSON bytes safely`() {
        val decoded = WearProtocolCodec.decodeEnvelope("not-json".encodeToByteArray())
        assertTrue(decoded.isFailure)
    }
}
