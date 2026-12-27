package com.trueflywood.ligmaraquilum.llm

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface LlmKeyCipher {
    fun encrypt(plain: String): String
    fun decrypt(stored: String): String
}

/** Настройки языковой модели. Ключ API хранится на устройстве в зашифрованном виде. */
class LlmSettings(
    context: Context,
    private val cipher: LlmKeyCipher = KeystoreCipher,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Режим «только правила» включён по умолчанию. */
    var rulesOnly: Boolean
        get() = prefs.getBoolean(KEY_RULES_ONLY, true)
        set(value) = prefs.edit().putBoolean(KEY_RULES_ONLY, value).apply()

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, null)?.takeIf { it.isNotBlank() }
            ?: OpenAiCompatibleLlmClient.DEFAULT_BASE_URL
        set(value) = prefs.edit().putString(KEY_BASE_URL, value.trim()).apply()

    var model: String
        get() = prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() }
            ?: OpenAiCompatibleLlmClient.DEFAULT_MODEL
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim()).apply()

    fun apiKey(): String? {
        val stored = prefs.getString(KEY_API_KEY, null) ?: return null
        return runCatching { cipher.decrypt(stored) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun setApiKey(key: String?) {
        val value = key?.trim().orEmpty()
        if (value.isEmpty()) {
            prefs.edit().remove(KEY_API_KEY).apply()
        } else {
            prefs.edit().putString(KEY_API_KEY, cipher.encrypt(value)).apply()
        }
    }

    fun service(): LlmService = LlmService(rulesOnly) {
        apiKey()?.let { OpenAiCompatibleLlmClient(baseUrl, model, it) }
    }

    companion object {
        const val PREFS = "llm_settings"
        private const val KEY_RULES_ONLY = "rules_only"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL = "model"
        private const val KEY_API_KEY = "api_key"
    }
}

private object KeystoreCipher : LlmKeyCipher {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "ligmar_llm_api_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(data, Base64.NO_WRAP)
    }

    override fun decrypt(stored: String): String {
        val (iv, data) = stored.split(':', limit = 2)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    }
}
