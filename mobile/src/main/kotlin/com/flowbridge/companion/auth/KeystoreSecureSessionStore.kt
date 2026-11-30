package com.flowbridge.companion.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Contract for persisted authentication session tokens.
 * Production builds MUST back this with Android Keystore encryption, never ordinary SharedPreferences.
 */
interface AuthSessionStore {
    fun readSession(): PersistedAuthSession?
    fun saveSession(session: PersistedAuthSession)
    fun clearSession()
}

class InMemoryAuthSessionStore : AuthSessionStore {
    @Volatile
    private var current: PersistedAuthSession? = null

    @Synchronized
    override fun readSession(): PersistedAuthSession? = current

    @Synchronized
    override fun saveSession(session: PersistedAuthSession) {
        current = session
    }

    @Synchronized
    override fun clearSession() {
        current = null
    }
}

/**
 * Encrypts serialized [PersistedAuthSession] tokens using an AES-256-GCM key stored inside
 * AndroidKeyStore and writes ciphertext + random 12-byte IV to an app-private file.
 * Never stores plaintext passwords or plaintext tokens.
 */
class AndroidKeystoreAuthSessionStore(
    context: Context,
) : AuthSessionStore {

    private val encryptedFile = File(context.applicationContext.filesDir, SESSION_FILE_NAME)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    override fun readSession(): PersistedAuthSession? {
        if (!encryptedFile.exists() || !encryptedFile.isFile) {
            return null
        }
        return runCatching {
            val encoded = encryptedFile.readText(Charsets.UTF_8).trim()
            if (encoded.isEmpty()) return null
            val combined = Base64.getDecoder().decode(encoded)
            if (combined.size <= GCM_IV_LENGTH_BYTES) return null

            val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainJson = cipher.doFinal(cipherBytes).toString(Charsets.UTF_8)
            json.decodeFromString(PersistedAuthSession.serializer(), plainJson)
        }.getOrElse {
            // Corrupted ciphertext or invalidated Keystore key -> wipe cleanly and require login.
            clearSession()
            null
        }
    }

    @Synchronized
    override fun saveSession(session: PersistedAuthSession) {
        val plainBytes = json.encodeToString(PersistedAuthSession.serializer(), session).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainBytes)

        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)

        val tempFile = File(encryptedFile.parentFile, "$SESSION_FILE_NAME.tmp")
        tempFile.writeText(Base64.getEncoder().encodeToString(combined), Charsets.UTF_8)
        if (encryptedFile.exists()) {
            encryptedFile.delete()
        }
        if (!tempFile.renameTo(encryptedFile)) {
            tempFile.copyTo(encryptedFile, overwrite = true)
            tempFile.delete()
        }
    }

    @Synchronized
    override fun clearSession() {
        runCatching {
            if (encryptedFile.exists()) {
                encryptedFile.delete()
            }
            val tempFile = File(encryptedFile.parentFile, "$SESSION_FILE_NAME.tmp")
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) {
            return existing
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "flowbridge_auth_session_aes_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val SESSION_FILE_NAME = "flowbridge_auth_session.enc"
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_BITS = 128
    }
}
