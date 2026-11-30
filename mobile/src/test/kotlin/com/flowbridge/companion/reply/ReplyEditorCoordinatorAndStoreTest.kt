package com.flowbridge.companion.reply

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.audio.StoredAudioRecord
import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.InMemoryNotificationRepository
import com.flowbridge.companion.ui.screens.ReplyEditorSessionStore
import com.flowbridge.companion.ui.screens.ReplyEditorStatus
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.WearDataPaths
import com.flowbridge.shared.session.ReplySessionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream

class ReplyEditorCoordinatorAndStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class RecordingSender(
        var resultProvider: () -> Result<Unit> = { Result.success(Unit) },
    ) : RemoteInputSender {
        val calls = mutableListOf<Pair<String, String>>()
        override fun sendReply(actionRecord: NotificationActionRecord, replyText: String): Result<Unit> {
            calls += actionRecord.notificationKey to replyText
            return resultProvider()
        }
    }

    private class FakeTempAudioStorage(private val dir: File) : AudioStorageManager {
        private val map = mutableMapOf<String, StoredAudioRecord>()

        override fun validateMetadata(payload: AudioReadyPayload, actualByteSize: Int): Result<Unit> =
            Result.success(Unit)

        override fun storeValidatedAudio(
            payload: AudioReadyPayload,
            wavBytes: ByteArray,
            nowMillis: Long,
        ): Result<StoredAudioRecord> {
            val file = File(dir, "${payload.replySessionId}.wav")
            FileOutputStream(file).use { it.write(wavBytes) }
            val record = StoredAudioRecord(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                filePath = file.absolutePath,
                byteSize = file.length(),
                durationMillis = 500L,
                storedAtMillis = nowMillis,
            )
            map[payload.replySessionId] = record
            return Result.success(record)
        }

        override fun getStoredAudio(replySessionId: String): StoredAudioRecord? {
            val rec = map[replySessionId] ?: return null
            val f = File(rec.filePath)
            return if (f.exists()) rec else null
        }

        override fun deleteAudioForSession(replySessionId: String): Boolean {
            map.remove(replySessionId)
            val f = File(dir, "${replySessionId}.wav")
            return if (f.exists()) f.delete() else false
        }

        override fun clearAllAudio() {
            map.clear()
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    private data class Harness(
        val repository: InMemoryNotificationRepository,
        val storage: FakeTempAudioStorage,
        val sender: RecordingSender,
        val audioCoordinator: PhoneAudioTransferCoordinator,
        val replyCoordinator: WhatsAppReplyCoordinator,
        val editorCoordinator: ReplyEditorCoordinator,
        val store: ReplyEditorSessionStore,
    )

    private fun createHarness(): Harness {
        val repository = InMemoryNotificationRepository()
        val storage = FakeTempAudioStorage(tempFolder.newFolder("audio"))
        val sender = RecordingSender()
        val audioCoordinator = PhoneAudioTransferCoordinator(repository, storage, clock = { 5_000L })
        val replyCoordinator = WhatsAppReplyCoordinator(
            repository = repository,
            remoteInputSender = sender,
            actionVerifier = { it.allowFreeFormInput },
            clock = { 6_000L },
        )
        val editorCoordinator = ReplyEditorCoordinator(
            repository = repository,
            whatsAppReplyCoordinator = replyCoordinator,
            audioStorageManager = storage,
            actionVerifier = { it.allowFreeFormInput },
            clock = { 7_000L },
        )
        val store = ReplyEditorSessionStore(repository, editorCoordinator)
        return Harness(repository, storage, sender, audioCoordinator, replyCoordinator, editorCoordinator, store)
    }

    private fun createTransferredSession(
        h: Harness,
        key: String,
        senderName: String,
    ): String {
        h.repository.upsertNotification(
            record = WhatsAppNotificationRecord(
                id = "com.whatsapp:$key",
                packageName = "com.whatsapp",
                senderName = senderName,
                messagePreview = "Hey, are you free?",
                receivedTimestampMillis = 1_000L,
                isReplyAvailable = true,
                originalNotificationKey = key,
            ),
            actionRecord = NotificationActionRecord(
                notificationKey = key,
                actionTitle = "Reply",
                pendingIntent = null,
                remoteInput = null,
                allowFreeFormInput = true,
                capturedAtMillis = 1_000L,
            ),
        )
        val session = h.repository.createReplySession(key, 2_000L).getOrThrow()
        h.audioCoordinator.onRecordingStarted(
            RecordingStartedPayload(session.replySessionId, key, 2_100L),
        ).getOrThrow()
        val wav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
        val result = h.audioCoordinator.receiveAudioForSession(
            payload = AudioReadyPayload(
                replySessionId = session.replySessionId,
                assetDataPath = WearDataPaths.audioPathForSession(session.replySessionId),
                notificationKey = key,
                senderName = senderName,
                durationMillis = 500L,
                byteSize = wav.size.toLong(),
                mimeType = WavAudioSpec.MIME_TYPE,
            ),
            wavBytes = wav,
        )
        assertTrue(result.success)
        return session.replySessionId
    }

    @Test
    fun `initial store has no session and auto-opens newly transferred session`() {
        val h = createHarness()
        assertEquals(ReplyEditorStatus.NO_SESSION, h.store.uiState.status)
        assertFalse(h.store.uiState.canApproveAndSend)

        val sessionId = createTransferredSession(h, "0|com.whatsapp|1", "Aarav")
        val autoOpened = h.store.syncFromRepository()

        assertEquals(sessionId, autoOpened)
        assertEquals(ReplyEditorStatus.WAITING_FOR_REPLY_TEXT, h.store.uiState.status)
        assertEquals("Aarav", h.store.uiState.activeSession?.senderDisplayName)
        assertFalse(h.store.uiState.canApproveAndSend)
    }

    @Test
    fun `text field updates, preview, empty preview rejection, and clear work cleanly`() {
        val h = createHarness()
        createTransferredSession(h, "0|com.whatsapp|2", "Maya")
        h.store.syncFromRepository()

        // Preview when empty must stay hidden and never enable send.
        h.store.previewDraft()
        assertFalse(h.store.uiState.isPreviewVisible)
        assertTrue(h.store.uiState.emptyPreviewNotice)
        assertFalse(h.store.uiState.canApproveAndSend)

        // Dictated / typed insertion updates text, selection, and honest status.
        h.store.onTextFieldValueChange(TextFieldValue("On my way!", TextRange(10)))
        assertEquals("On my way!", h.store.uiState.fieldValue.text)
        assertEquals(TextRange(10), h.store.uiState.fieldValue.selection)
        assertEquals(10, h.store.uiState.characterCount)
        assertEquals(ReplyEditorStatus.REPLY_TEXT_AVAILABLE, h.store.uiState.status)
        assertTrue(h.store.uiState.canApproveAndSend)

        // Preview displays text and allows returning to edit.
        h.store.previewDraft()
        assertTrue(h.store.uiState.isPreviewVisible)
        assertEquals("On my way!", h.store.uiState.previewText)
        assertEquals(ReplyEditorStatus.PREVIEW_READY, h.store.uiState.status)

        h.store.returnToEditFromPreview()
        assertFalse(h.store.uiState.isPreviewVisible)
        assertEquals(ReplyEditorStatus.REPLY_TEXT_AVAILABLE, h.store.uiState.status)

        // Clear resets field and disables send.
        h.store.clearDraft()
        assertEquals("", h.store.uiState.fieldValue.text)
        assertFalse(h.store.uiState.canApproveAndSend)
        assertEquals(ReplyEditorStatus.WAITING_FOR_REPLY_TEXT, h.store.uiState.status)
    }

    @Test
    fun `simultaneous sessions do not overwrite active draft or each other's audio`() {
        val h = createHarness()
        val sessionA = createTransferredSession(h, "0|com.whatsapp|10", "Alice")
        h.store.syncFromRepository()
        h.store.onTextFieldValueChange(TextFieldValue("Draft for Alice", TextRange(15)))

        val sessionB = createTransferredSession(h, "0|com.whatsapp|11", "Bob")
        val autoOpenB = h.store.syncFromRepository()

        // Must NOT overwrite Alice's active editor session!
        assertNull(autoOpenB)
        assertEquals(sessionA, h.store.uiState.activeSession?.replySessionId)
        assertEquals("Draft for Alice", h.store.uiState.fieldValue.text)
        assertEquals(1, h.store.uiState.otherPendingSessions.size)
        assertEquals(sessionB, h.store.uiState.otherPendingSessions.first().replySessionId)

        // Switching to Bob preserves Alice's draft and keeps both audio files isolated.
        h.store.selectSession(sessionB)
        h.store.onTextFieldValueChange(TextFieldValue("Draft for Bob", TextRange(13)))
        assertNotNull(h.storage.getStoredAudio(sessionA))
        assertNotNull(h.storage.getStoredAudio(sessionB))

        // Cancelling Bob deletes Bob's audio only, leaving Alice's audio intact.
        h.store.cancelActiveSession()
        assertNull(h.storage.getStoredAudio(sessionB))
        assertNotNull(h.storage.getStoredAudio(sessionA))
        assertTrue(h.sender.calls.isEmpty())

        h.store.selectSession(sessionA)
        assertEquals("Draft for Alice", h.store.uiState.fieldValue.text)
    }

    @Test
    fun `approve and send delivers via WhatsAppReplyCoordinator, cleans up audio, and prevents duplicate sends`() {
        val h = createHarness()
        val key = "0|com.whatsapp|20"
        val sessionId = createTransferredSession(h, key, "Priya")
        h.store.syncFromRepository()

        // Blank reply rejected cleanly.
        val blankResult = h.editorCoordinator.approveAndSendFromEditor(sessionId, key, "   ")
        assertFalse(blankResult.success)
        assertTrue(h.sender.calls.isEmpty())

        // Valid approval sends once and transitions to SENT.
        val sendResult = h.editorCoordinator.approveAndSendFromEditor(sessionId, key, "Be there in 5")
        h.store.applyDeliveryResult(sendResult)

        assertTrue(sendResult.success)
        assertEquals(listOf(key to "Be there in 5"), h.sender.calls)
        assertEquals(ReplySessionStatus.SENT, h.repository.getReplySession(sessionId)?.status)
        assertEquals(ReplyEditorStatus.SENT, h.store.uiState.status)
        assertNull(h.storage.getStoredAudio(sessionId))

        // Duplicate send must be rejected.
        val duplicateAttempt = h.editorCoordinator.approveAndSendFromEditor(sessionId, key, "Be there in 5")
        assertFalse(duplicateAttempt.success)
        assertEquals(1, h.sender.calls.size)
    }

    @Test
    fun `dismissed notification prevents sending and failed send retains text for recovery`() {
        val h = createHarness()
        val key1 = "0|com.whatsapp|30"
        val session1 = createTransferredSession(h, key1, "Karthik")
        h.store.syncFromRepository()
        h.store.onTextFieldValueChange(TextFieldValue("Important reply text", TextRange(20)))

        // Notification dismissed on phone before approval.
        h.repository.removeNotification(key1, nowMillis = 8_000L)
        h.store.syncFromRepository()
        assertFalse(h.store.uiState.canApproveAndSend)
        assertEquals("Important reply text", h.store.uiState.fieldValue.text)

        val rejectedAfterDismiss = h.editorCoordinator.approveAndSendFromEditor(session1, key1, "Important reply text")
        assertFalse(rejectedAfterDismiss.success)
        assertTrue(h.sender.calls.isEmpty())

        // Now test PendingIntent failure during send: keeps text for recovery, prevents duplicate send, cleans up audio.
        val key2 = "0|com.whatsapp|31"
        val session2 = createTransferredSession(h, key2, "Divya")
        h.store.selectSession(session2)
        h.store.onTextFieldValueChange(TextFieldValue("Recoverable text", TextRange(16)))
        h.sender.resultProvider = {
            Result.failure(IllegalStateException("Original WhatsApp PendingIntent expired"))
        }

        val failedSend = h.editorCoordinator.approveAndSendFromEditor(session2, key2, "Recoverable text")
        h.store.applyDeliveryResult(failedSend)

        assertFalse(failedSend.success)
        assertEquals(ReplyEditorStatus.DELIVERY_FAILED, h.store.uiState.status)
        assertEquals("Recoverable text", h.store.uiState.fieldValue.text)
        assertFalse(h.store.uiState.canApproveAndSend)
        assertNull(h.storage.getStoredAudio(session2))
    }
}
