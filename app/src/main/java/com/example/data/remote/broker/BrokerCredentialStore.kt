package com.example.data.remote.broker

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Local device-only encrypted storage for optional personal Broker Live Feed credentials
 * (Dhan / Angel One / Zerodha). Credentials are encrypted with an Android Keystore AES-256-GCM
 * key, stored exclusively in MODE_PRIVATE SharedPreferences, never logged, and never synced to cloud.
 */
class BrokerCredentialStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _configFlow = MutableStateFlow(loadConfigInternal())
    val configFlow: StateFlow<BrokerFeedConfig> = _configFlow.asStateFlow()

    fun getCurrentConfig(): BrokerFeedConfig = _configFlow.value

    fun saveConfig(raw: BrokerFeedConfig) {
        val sanitized = BrokerFeedConfig(
            provider = raw.provider,
            enabled = raw.enabled,
            clientId = sanitizeCredential(raw.clientId),
            accessToken = sanitizeCredential(raw.accessToken),
            apiKey = sanitizeCredential(raw.apiKey)
        )
        val payload = JSONObject().apply {
            put("provider", sanitized.provider.name)
            put("enabled", sanitized.enabled)
            put("clientId", sanitized.clientId)
            put("accessToken", sanitized.accessToken)
            put("apiKey", sanitized.apiKey)
        }.toString()

        val encrypted = encryptWithKeystore(payload)
        if (encrypted != null) {
            prefs.edit()
                .putString(KEY_ENCRYPTED_PAYLOAD, encrypted)
                .apply()
        }
        _configFlow.value = sanitized
    }

    fun clearCredentials() {
        prefs.edit().remove(KEY_ENCRYPTED_PAYLOAD).apply()
        _configFlow.value = BrokerFeedConfig(
            provider = _configFlow.value.provider,
            enabled = false,
            clientId = "",
            accessToken = "",
            apiKey = ""
        )
    }

    private fun loadConfigInternal(): BrokerFeedConfig {
        val blob = prefs.getString(KEY_ENCRYPTED_PAYLOAD, null) ?: return BrokerFeedConfig()
        val decrypted = decryptWithKeystore(blob) ?: return BrokerFeedConfig()
        return runCatching {
            val obj = JSONObject(decrypted)
            val provider = runCatching {
                BrokerProvider.valueOf(obj.optString("provider", BrokerProvider.DHAN.name))
            }.getOrDefault(BrokerProvider.DHAN)
            BrokerFeedConfig(
                provider = provider,
                enabled = obj.optBoolean("enabled", false),
                clientId = sanitizeCredential(obj.optString("clientId", "")),
                accessToken = sanitizeCredential(obj.optString("accessToken", "")),
                apiKey = sanitizeCredential(obj.optString("apiKey", ""))
            )
        }.getOrDefault(BrokerFeedConfig())
    }

    private fun sanitizeCredential(input: String): String =
        input.replace(Regex("[\\r\\n\\t]+"), "").trim().take(2048)

    private fun getOrCreateKeystoreKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return@runCatching existing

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
        generator.generateKey()
    }.getOrNull()

    private fun encryptWithKeystore(plainText: String): String? = runCatching {
        val key = getOrCreateKeystoreKey() ?: return@runCatching null
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherBytes.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
        Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrNull()

    private fun decryptWithKeystore(encoded: String): String? = runCatching {
        val key = getOrCreateKeystoreKey() ?: return@runCatching null
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size < 14) return@runCatching null
        val ivLen = combined[0].toInt() and 0xFF
        if (ivLen <= 0 || combined.size <= 1 + ivLen) return@runCatching null
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val PREFS_NAME = "grow_broker_feed_secure_prefs"
        const val KEY_ENCRYPTED_PAYLOAD = "enc_broker_config_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "grow_broker_feed_aes_key_v1"
        const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
