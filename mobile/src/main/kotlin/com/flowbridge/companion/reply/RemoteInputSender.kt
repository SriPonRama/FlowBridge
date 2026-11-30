package com.flowbridge.companion.reply

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.flowbridge.companion.data.models.NotificationActionRecord

/**
 * Abstraction over Android [RemoteInput] + [PendingIntent] reply dispatch so
 * validation and delivery behavior can be unit-tested cleanly on the JVM.
 */
interface RemoteInputSender {
    fun sendReply(actionRecord: NotificationActionRecord, replyText: String): Result<Unit>
}

class AndroidRemoteInputSender(
    private val context: Context,
) : RemoteInputSender {

    override fun sendReply(
        actionRecord: NotificationActionRecord,
        replyText: String,
    ): Result<Unit> {
        val pendingIntent = actionRecord.pendingIntent
            ?: return Result.failure(
                IllegalStateException("Original notification PendingIntent is unavailable."),
            )
        val remoteInput = actionRecord.remoteInput
            ?: return Result.failure(
                IllegalStateException("Original notification RemoteInput is unavailable."),
            )
        if (!actionRecord.allowFreeFormInput) {
            return Result.failure(
                IllegalStateException("Notification action does not allow free-form text input."),
            )
        }

        return try {
            val fillInIntent = Intent()
            val resultsBundle = Bundle().apply {
                putCharSequence(remoteInput.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(
                arrayOf(remoteInput),
                fillInIntent,
                resultsBundle,
            )
            pendingIntent.send(context, 0, fillInIntent)
            Result.success(Unit)
        } catch (_: PendingIntent.CanceledException) {
            Result.failure(
                IllegalStateException(
                    "Original WhatsApp notification reply action expired or was cancelled.",
                ),
            )
        } catch (ex: SecurityException) {
            Result.failure(
                IllegalStateException(
                    "Android blocked sending the WhatsApp reply PendingIntent: ${ex.message}",
                    ex,
                ),
            )
        } catch (ex: RuntimeException) {
            Result.failure(
                IllegalStateException(
                    "Failed to dispatch WhatsApp notification reply: ${ex.message}",
                    ex,
                ),
            )
        }
    }
}
