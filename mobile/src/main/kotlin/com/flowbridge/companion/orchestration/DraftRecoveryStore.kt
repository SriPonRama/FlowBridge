package com.flowbridge.companion.orchestration

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * Persists plain-text reply drafts keyed strictly by replySessionId so user-typed or
 * Wispr-dictated text survives Activity/configuration or process recreation.
 *
 * Security rule: NEVER stores PendingIntent, RemoteInput, notification keys,
 * message previews, or credentials.
 */
interface DraftRecoveryStore {
    val drafts: StateFlow<Map<String, String>>

    fun getDraft(replySessionId: String): String?
    fun saveDraft(replySessionId: String, draftText: String)
    fun removeDraft(replySessionId: String)
    fun clearAll()
}

class InMemoryDraftRecoveryStore : DraftRecoveryStore {
    private val store = ConcurrentHashMap<String, String>()
    private val _drafts = MutableStateFlow<Map<String, String>>(emptyMap())
    override val drafts: StateFlow<Map<String, String>> = _drafts.asStateFlow()

    override fun getDraft(replySessionId: String): String? = store[replySessionId]

    override fun saveDraft(replySessionId: String, draftText: String) {
        if (replySessionId.isBlank()) return
        if (draftText.isEmpty()) {
            store.remove(replySessionId)
        } else {
            store[replySessionId] = draftText
        }
        _drafts.value = store.toMap()
    }

    override fun removeDraft(replySessionId: String) {
        if (store.remove(replySessionId) != null) {
            _drafts.value = store.toMap()
        }
    }

    override fun clearAll() {
        store.clear()
        _drafts.value = emptyMap()
    }
}

class SharedPreferencesDraftRecoveryStore(
    private val prefs: SharedPreferences,
) : DraftRecoveryStore {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val _drafts = MutableStateFlow(loadAll())
    override val drafts: StateFlow<Map<String, String>> = _drafts.asStateFlow()

    @Synchronized
    override fun getDraft(replySessionId: String): String? =
        _drafts.value[replySessionId]

    @Synchronized
    override fun saveDraft(replySessionId: String, draftText: String) {
        if (replySessionId.isBlank()) return
        val key = keyFor(replySessionId)
        prefs.edit().apply {
            if (draftText.isEmpty()) {
                remove(key)
            } else {
                putString(key, draftText)
            }
        }.apply()
        _drafts.update { current ->
            if (draftText.isEmpty()) current - replySessionId else current + (replySessionId to draftText)
        }
    }

    @Synchronized
    override fun removeDraft(replySessionId: String) {
        prefs.edit().remove(keyFor(replySessionId)).apply()
        _drafts.update { it - replySessionId }
    }

    @Synchronized
    override fun clearAll() {
        prefs.edit().clear().apply()
        _drafts.value = emptyMap()
    }

    private fun loadAll(): Map<String, String> =
        prefs.all.entries.mapNotNull { (k, v) ->
            if (k.startsWith(KEY_PREFIX) && v is String && v.isNotEmpty()) {
                k.removePrefix(KEY_PREFIX) to v
            } else {
                null
            }
        }.toMap()

    private fun keyFor(replySessionId: String): String = "$KEY_PREFIX$replySessionId"

    private companion object {
        const val PREFS_NAME = "flowbridge_reply_drafts"
        const val KEY_PREFIX = "draft_"
    }
}
