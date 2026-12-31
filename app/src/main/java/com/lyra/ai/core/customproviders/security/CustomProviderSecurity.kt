package com.lyra.ai.core.customproviders.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Isolated AndroidKeyStore AES-GCM vault exclusively for Custom Provider Studio secrets.
 * Completely separate from `lyra_secure_keystore_prefs` (Gemini & existing LLM keys) so the two
 * existing Gemini API key slots and credentials can never collide or be overwritten.
 */
class CustomProviderSecretVault(
    context: Context,
    private val inMemoryFallbackForTests: Boolean = false
) {
    private val prefs = context.getSharedPreferences(VAULT_PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val testMemoryVault = LinkedHashMap<String, String>()

    private val _vaultVersion = MutableStateFlow(0)
    val vaultVersion: StateFlow<Int> = _vaultVersion.asStateFlow()

    suspend fun saveSecret(providerId: String, rawSecret: String): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val safeId = sanitizeId(providerId)
                val trimmed = rawSecret.trim()
                val encKey = "cps_sec_${safeId}_enc"
                val last4Key = "cps_sec_${safeId}_last4"

                if (trimmed.isEmpty()) {
                    testMemoryVault.remove(safeId)
                    prefs.edit().remove(encKey).remove(last4Key).commit()
                    _vaultVersion.update { it + 1 }
                    ""
                } else {
                    val last4 = if (trimmed.length >= 4) trimmed.takeLast(4) else trimmed
                    if (inMemoryFallbackForTests) {
                        testMemoryVault[safeId] = trimmed
                        prefs.edit().putString(encKey, "mem_test_only").putString(last4Key, last4).commit()
                        _vaultVersion.update { it + 1 }
                        return@runCatching "••••$last4"
                    }
                    val enc = encryptText(trimmed)
                    val verified = decryptText(enc)
                    if (verified != trimmed) {
                        error("Keystore verification fail hui. Dobara save karein.")
                    }
                    val ok = prefs.edit().putString(encKey, enc).putString(last4Key, last4).commit()
                    if (!ok) error("Encrypted vault me secret write nahi ho paaya.")
                    _vaultVersion.update { it + 1 }
                    "••••$last4"
                }
            }
        }
    }

    suspend fun getSecret(providerId: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val safeId = sanitizeId(providerId)
            if (inMemoryFallbackForTests) {
                return@withLock testMemoryVault[safeId]
            }
            val enc = prefs.getString("cps_sec_${safeId}_enc", null) ?: return@withLock null
            decryptText(enc)?.takeIf { it.isNotBlank() }
        }
    }

    fun getMaskedSecret(providerId: String): String? {
        val safeId = sanitizeId(providerId)
        val enc = prefs.getString("cps_sec_${safeId}_enc", null) ?: return null
        if (enc.isBlank()) return null
        val last4 = prefs.getString("cps_sec_${safeId}_last4", null) ?: return null
        return "••••$last4"
    }

    fun hasSecret(providerId: String): Boolean {
        val safeId = sanitizeId(providerId)
        return if (inMemoryFallbackForTests) {
            testMemoryVault.containsKey(safeId)
        } else {
            !prefs.getString("cps_sec_${safeId}_enc", null).isNullOrBlank()
        }
    }

    suspend fun deleteSecret(providerId: String) {
        saveSecret(providerId, "")
    }

    private fun getOrCreateKey(forceRecreate: Boolean = false): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (forceRecreate && ks.containsAlias(KEY_ALIAS)) {
            runCatching { ks.deleteEntry(KEY_ALIAS) }
        }
        val existing = runCatching { ks.getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()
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

    private fun encryptText(plainText: String): String {
        return try {
            encryptWithKey(plainText, getOrCreateKey(false))
        } catch (_: Exception) {
            encryptWithKey(plainText, getOrCreateKey(true))
        }
    }

    private fun encryptWithKey(plainText: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(cipher.doFinal(plainText.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        return "$ivB64:$dataB64"
    }

    private fun decryptText(payload: String): String? = runCatching {
        val parts = payload.split(":")
        if (parts.size != 2) return null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(false), GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    private fun sanitizeId(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_")

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "lyra_custom_provider_vault_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val VAULT_PREFS_NAME = "lyra_custom_provider_vault_prefs"
    }
}

/**
 * Redacts all API keys, bearer headers, custom auth query params, and known secret patterns
 * before anything hits UI previews, console history, analytics, or diagnostic exports.
 */
object StudioSecretRedactor {
    fun redact(text: String, activeSecret: String? = null, authQueryParam: String? = null): String {
        var out = SecretRedactor.redact(text)
            .replace(Regex("(?i)(Authorization|x-api-key|x-goog-api-key|api-key)\\s*[:=]\\s*[^\\s,;\"'\\n]+"), "$1: [REDACTED]")
            .replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._\\-+/=]{6,}"), "Bearer [REDACTED]")
            .replace(Regex("(?i)Basic\\s+[A-Za-z0-9._\\-+/=]{6,}"), "Basic [REDACTED]")
        if (!activeSecret.isNullOrBlank() && activeSecret.length >= 4) {
            out = out.replace(activeSecret, "[REDACTED_KEY]")
        }
        if (!authQueryParam.isNullOrBlank()) {
            val escaped = Regex.escape(authQueryParam)
            out = out.replace(Regex("([?&]$escaped=)[^&#\\s]+", RegexOption.IGNORE_CASE), "$1[REDACTED]")
        }
        return out
    }

    fun redactHeaders(headers: Map<String, String>, activeSecret: String?): Map<String, String> =
        headers.mapValues { (k, v) ->
            val sensitiveKey = k.equals("Authorization", ignoreCase = true) ||
                k.contains("key", ignoreCase = true) ||
                k.contains("token", ignoreCase = true) ||
                k.contains("secret", ignoreCase = true)
            if (sensitiveKey) {
                if (v.startsWith("Bearer ", ignoreCase = true)) "Bearer ••••"
                else if (v.startsWith("Basic ", ignoreCase = true)) "Basic ••••"
                else "••••"
            } else {
                redact(v, activeSecret)
            }
        }
}

data class EndpointValidationResult(
    val valid: Boolean,
    val normalizedUrl: String = "",
    val host: String = "",
    val reason: String = ""
)

/**
 * Validates Base URL, optional Website URL, endpoint paths, HTTP methods, and blocks SSRF/private IPs.
 */
object EndpointSecurityValidator {

    private val ALLOWED_METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE")
    private val CONTROL_CHARS_REGEX = Regex("[\\r\\n\\u0000]")

    fun validateHttpMethod(method: String): Boolean =
        method.trim().uppercase() in ALLOWED_METHODS

    fun validateUrl(
        rawUrl: String,
        enforceHttps: Boolean = true,
        blockPrivateNetworks: Boolean = true,
        resolveDns: Boolean = false
    ): EndpointValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return EndpointValidationResult(false, reason = "URL khaali hai.")
        }
        if (CONTROL_CHARS_REGEX.containsMatchIn(trimmed)) {
            return EndpointValidationResult(false, reason = "URL me invalid control characters hain.")
        }
        val uri = runCatching { URI(trimmed) }.getOrElse {
            return EndpointValidationResult(false, reason = "Malformed URL syntax.")
        }
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "https" && (enforceHttps || scheme != "http")) {
            return EndpointValidationResult(
                false,
                reason = if (scheme == "http" && enforceHttps) {
                    "HTTPS required hai (insecure HTTP blocked by policy)."
                } else {
                    "Unsupported URL scheme '$scheme'. Sirf HTTPS allowed hai."
                }
            )
        }
        if (!uri.userInfo.isNullOrBlank()) {
            return EndpointValidationResult(false, reason = "URL userinfo (user:pass@host) security reasons se blocked hai.")
        }
        val host = uri.host?.trim()?.lowercase()?.trim('[', ']').orEmpty()
        if (host.isEmpty()) {
            return EndpointValidationResult(false, reason = "URL me valid hostname nahi mila.")
        }
        if (blockPrivateNetworks) {
            if (isBlockedHostLiteral(host)) {
                return EndpointValidationResult(
                    false,
                    host = host,
                    reason = "Private/loopback/metadata destination ($host) SSRF security se blocked hai."
                )
            }
            if (resolveDns) {
                val resolved = runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList())
                val badAddr = resolved.firstOrNull { isPrivateOrLinkLocalAddress(it) }
                if (badAddr != null) {
                    return EndpointValidationResult(
                        false,
                        host = host,
                        reason = "DNS resolution private/internal IP (${badAddr.hostAddress}) par resolve hui — blocked."
                    )
                }
            }
        }
        return EndpointValidationResult(
            valid = true,
            normalizedUrl = trimmed.trimEnd('/'),
            host = host
        )
    }

    fun validateProviderConfig(
        config: CustomProviderConfig,
        enforceHttps: Boolean = true,
        blockPrivateNetworks: Boolean = true
    ): EndpointValidationResult {
        if (config.name.trim().isEmpty()) {
            return EndpointValidationResult(false, reason = "Provider name zaroori hai.")
        }
        if (!validateHttpMethod(config.httpMethod)) {
            return EndpointValidationResult(false, reason = "Unsupported HTTP method: ${config.httpMethod}")
        }
        val baseRes = validateUrl(config.baseUrl, enforceHttps = enforceHttps, blockPrivateNetworks = blockPrivateNetworks)
        if (!baseRes.valid) return baseRes

        if (config.websiteUrl.isNotBlank()) {
            val webRes = validateUrl(config.websiteUrl, enforceHttps = false, blockPrivateNetworks = blockPrivateNetworks)
            if (!webRes.valid) {
                return EndpointValidationResult(false, reason = "Website URL invalid: ${webRes.reason}")
            }
        }
        val badPath = listOf(config.chatEndpoint, config.modelsEndpoint, config.streamingEndpoint)
            .firstOrNull { path ->
                val p = path.trim()
                p.isNotEmpty() && (CONTROL_CHARS_REGEX.containsMatchIn(p) || p.contains(".."))
            }
        if (badPath != null) {
            return EndpointValidationResult(false, reason = "Endpoint path me invalid sequence ('..' ya newline) mila.")
        }
        config.customHeadersMap().forEach { (k, v) ->
            if (CONTROL_CHARS_REGEX.containsMatchIn(k) || CONTROL_CHARS_REGEX.containsMatchIn(v)) {
                return EndpointValidationResult(false, reason = "Header '$k' me newline injection character mila.")
            }
        }
        return baseRes
    }

    fun isEndpointTrustSatisfied(config: CustomProviderConfig, willSendSecret: Boolean): Boolean {
        if (!willSendSecret) return true
        return config.endpointTrustConfirmed && config.trustedEndpointSignature == config.endpointSignature()
    }

    fun isBlockedHostLiteral(rawHost: String): Boolean {
        val h = rawHost.lowercase().trim('[', ']')
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal")) {
            return true
        }
        if (h == "::1" || h == "0:0:0:0:0:0:0:1" || h == "::" || h == "0.0.0.0") return true
        if (h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")) return true

        val ipv4 = h.split('.')
        if (ipv4.size == 4 && ipv4.all { it.toIntOrNull() in 0..255 }) {
            val a = ipv4[0].toInt()
            val b = ipv4[1].toInt()
            if (a == 0 || a == 10 || a == 127) return true
            if (a == 169 && b == 254) return true // AWS/GCP/Cloud metadata 169.254.169.254
            if (a == 172 && b in 16..31) return true
            if (a == 192 && b == 168) return true
            if (a == 100 && b in 64..127) return true // CGNAT 100.64.0.0/10
            if (a >= 224) return true // Multicast / reserved
        }
        return false
    }

    fun isPrivateOrLinkLocalAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return true
        }
        val host = addr.hostAddress ?: return false
        return isBlockedHostLiteral(host)
    }
}
