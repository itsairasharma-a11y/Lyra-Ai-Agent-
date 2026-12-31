package com.lyra.ai.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed AES-GCM encryption using AndroidKeyStore.
 * Stores the user's Gemini API key encrypted at rest and provides helpers for
 * encrypting local memory vault records. Never logs or exposes full API keys.
 */
class ApiKeyStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _keyVersion = MutableStateFlow(0)
    val keyVersion: StateFlow<Int> = _keyVersion.asStateFlow()

    private fun getOrCreateKey(forceRecreate: Boolean = false): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (forceRecreate && keyStore.containsAlias(KEY_ALIAS)) {
            runCatching { keyStore.deleteEntry(KEY_ALIAS) }
        }
        val existing = runCatching { keyStore.getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()
        if (existing != null && !forceRecreate) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encryptText(plainText: String): String {
        return try {
            encryptWithKey(plainText, getOrCreateKey(forceRecreate = false))
        } catch (_: Exception) {
            // Recreate the Keystore alias once if invalidated by OS restore/lock changes.
            encryptWithKey(plainText, getOrCreateKey(forceRecreate = true))
        }
    }

    private fun encryptWithKey(plainText: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$ivB64:$dataB64"
    }

    fun decryptText(payload: String): String? {
        return runCatching {
            val parts = payload.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun saveGeminiKey(apiKey: String) {
        saveGeminiKeyResult(apiKey)
    }

    suspend fun saveGeminiKeyResult(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val trimmed = apiKey.trim()
                if (trimmed.isEmpty()) {
                    val ok = prefs.edit()
                        .remove(KEY_GEMINI_ENC)
                        .remove(KEY_GEMINI_LAST4)
                        .commit()
                    if (!ok) error("Key clear nahi ho paayi. Dobara try karo.")
                    _keyVersion.update { it + 1 }
                    ""
                } else {
                    val enc = encryptText(trimmed)
                    // Verify round-trip decrypt immediately before confirming save.
                    val verified = decryptText(enc)
                    if (verified != trimmed) {
                        error("Encryption verification fail hui. Dobara save karo.")
                    }
                    val last4 = if (trimmed.length >= 4) trimmed.takeLast(4) else trimmed
                    val ok = prefs.edit()
                        .putString(KEY_GEMINI_ENC, enc)
                        .putString(KEY_GEMINI_LAST4, last4)
                        .commit()
                    if (!ok) error("Storage me key write nahi ho paayi.")
                    _keyVersion.update { it + 1 }
                    "••••$last4"
                }
            }
        }
    }

    suspend fun getGeminiKey(): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val enc = prefs.getString(KEY_GEMINI_ENC, null) ?: return@withLock null
            decryptText(enc)?.takeIf { it.isNotBlank() }
        }
    }

    fun getMaskedGeminiKey(): String? {
        val enc = prefs.getString(KEY_GEMINI_ENC, null) ?: return null
        if (enc.isBlank()) return null
        val last4 = prefs.getString(KEY_GEMINI_LAST4, null) ?: return null
        return "••••$last4"
    }

    fun hasGeminiKey(): Boolean = !prefs.getString(KEY_GEMINI_ENC, null).isNullOrBlank()

    suspend fun saveProviderKey(providerId: String, apiKey: String) {
        saveProviderKeyResult(providerId, apiKey)
    }

    suspend fun saveProviderKeyResult(providerId: String, apiKey: String): Result<String> {
        if (providerId.equals("GEMINI", ignoreCase = true)) {
            return saveGeminiKeyResult(apiKey)
        }
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    val trimmed = apiKey.trim()
                    val encKey = "provider_${providerId.lowercase()}_enc"
                    val last4Key = "provider_${providerId.lowercase()}_last4"
                    if (trimmed.isEmpty()) {
                        val ok = prefs.edit().remove(encKey).remove(last4Key).commit()
                        if (!ok) error("Key clear nahi ho paayi.")
                        _keyVersion.update { it + 1 }
                        ""
                    } else {
                        val enc = encryptText(trimmed)
                        val verified = decryptText(enc)
                        if (verified != trimmed) error("Encryption verification fail hui.")
                        val last4 = if (trimmed.length >= 4) trimmed.takeLast(4) else trimmed
                        val ok = prefs.edit().putString(encKey, enc).putString(last4Key, last4).commit()
                        if (!ok) error("Storage me key write nahi ho paayi.")
                        _keyVersion.update { it + 1 }
                        "••••$last4"
                    }
                }
            }
        }
    }

    suspend fun getProviderKey(providerId: String): String? {
        if (providerId.equals("GEMINI", ignoreCase = true)) return getGeminiKey()
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                val enc = prefs.getString("provider_${providerId.lowercase()}_enc", null) ?: return@withLock null
                decryptText(enc)?.takeIf { it.isNotBlank() }
            }
        }
    }

    fun getMaskedProviderKey(providerId: String): String? {
        if (providerId.equals("GEMINI", ignoreCase = true)) return getMaskedGeminiKey()
        val enc = prefs.getString("provider_${providerId.lowercase()}_enc", null) ?: return null
        if (enc.isBlank()) return null
        val last4 = prefs.getString("provider_${providerId.lowercase()}_last4", null) ?: return null
        return "••••$last4"
    }

    fun hasProviderKey(providerId: String): Boolean {
        if (providerId.equals("GEMINI", ignoreCase = true)) return hasGeminiKey()
        return !prefs.getString("provider_${providerId.lowercase()}_enc", null).isNullOrBlank()
    }

    suspend fun saveGithubUpdateToken(token: String): Result<String> =
        saveProviderKeyResult(GITHUB_UPDATE_TOKEN_ID, token)

    suspend fun getGithubUpdateToken(): String? =
        getProviderKey(GITHUB_UPDATE_TOKEN_ID)

    fun getMaskedGithubUpdateToken(): String? =
        getMaskedProviderKey(GITHUB_UPDATE_TOKEN_ID)

    fun hasGithubUpdateToken(): Boolean =
        hasProviderKey(GITHUB_UPDATE_TOKEN_ID)

    suspend fun saveSkillGithubToken(token: String): Result<String> =
        saveProviderKeyResult(GITHUB_SKILL_TOKEN_ID, token)

    suspend fun getSkillGithubToken(): String? =
        getProviderKey(GITHUB_SKILL_TOKEN_ID)

    fun getMaskedSkillGithubToken(): String? =
        getMaskedProviderKey(GITHUB_SKILL_TOKEN_ID)

    fun hasSkillGithubToken(): Boolean =
        hasProviderKey(GITHUB_SKILL_TOKEN_ID)

    suspend fun saveSkillSecret(skillId: String, keyName: String, value: String): Result<String> {
        val safeId = skillId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val safeKey = keyName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return saveProviderKeyResult("skill_secret_${safeId}_$safeKey", value)
    }

    suspend fun getSkillSecret(skillId: String, keyName: String): String? {
        val safeId = skillId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val safeKey = keyName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return getProviderKey("skill_secret_${safeId}_$safeKey")
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "lyra_ai_master_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "lyra_secure_keystore_prefs"
        private const val KEY_GEMINI_ENC = "gemini_api_key_enc"
        private const val KEY_GEMINI_LAST4 = "gemini_api_key_last4"
        private const val GITHUB_UPDATE_TOKEN_ID = "github_update_pat"
        private const val GITHUB_SKILL_TOKEN_ID = "github_skill_engine_pat"
    }
}
