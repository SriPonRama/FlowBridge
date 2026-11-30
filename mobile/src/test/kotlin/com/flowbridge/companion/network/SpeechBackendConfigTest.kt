package com.flowbridge.companion.network

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechBackendConfigTest {

    @Test
    fun `default base url points to production Render HTTPS endpoint`() {
        assertEquals("https://flowbridge-api.onrender.com/", SpeechBackendConfig.DEFAULT_BASE_URL)
        assertEquals("https://flowbridge-api.onrender.com/", SpeechBackendConfig().baseUrl)
    }

    @Test
    fun `fresh store without saved preference uses production default url`() {
        val store = SpeechBackendConfigStore(prefs = InMemorySharedPreferences())
        assertEquals("https://flowbridge-api.onrender.com/", store.config.value.baseUrl)
    }

    @Test
    fun `existing saved user url is preserved on initialization`() {
        val prefs = InMemorySharedPreferences(
            initial = mutableMapOf("backend_base_url" to "http://127.0.0.1:8000/"),
        )
        val store = SpeechBackendConfigStore(prefs = prefs)
        assertEquals("http://127.0.0.1:8000/", store.config.value.baseUrl)
    }

    @Test
    fun `validateAndNormalizeBaseUrl accepts production https and local http urls`() {
        val prodNoSlash = SpeechBackendConfig.validateAndNormalizeBaseUrl("https://flowbridge-api.onrender.com")
        assertTrue(prodNoSlash.isSuccess)
        assertEquals("https://flowbridge-api.onrender.com/", prodNoSlash.getOrNull())

        val prodWithSlash = SpeechBackendConfig.validateAndNormalizeBaseUrl(" https://flowbridge-api.onrender.com/ ")
        assertTrue(prodWithSlash.isSuccess)
        assertEquals("https://flowbridge-api.onrender.com/", prodWithSlash.getOrNull())

        val localHttp = SpeechBackendConfig.validateAndNormalizeBaseUrl("http://127.0.0.1:8000")
        assertTrue(localHttp.isSuccess)
        assertEquals("http://127.0.0.1:8000/", localHttp.getOrNull())
    }

    @Test
    fun `validateAndNormalizeBaseUrl rejects blank invalid scheme and embedded credentials`() {
        assertTrue(SpeechBackendConfig.validateAndNormalizeBaseUrl("   ").isFailure)
        assertTrue(SpeechBackendConfig.validateAndNormalizeBaseUrl("ftp://flowbridge-api.onrender.com/").isFailure)
        assertTrue(SpeechBackendConfig.validateAndNormalizeBaseUrl("https://user:pass@flowbridge-api.onrender.com/").isFailure)
    }

    private class InMemorySharedPreferences(
        initial: MutableMap<String, Any?> = mutableMapOf(),
    ) : SharedPreferences {
        private val data = initial.toMutableMap()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = (data[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = this
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = this
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = this
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = this
            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) removals.add(key)
            }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                data.putAll(pending)
            }
        }
    }
}
