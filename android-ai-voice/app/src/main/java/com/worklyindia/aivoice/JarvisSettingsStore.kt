package com.worklyindia.aivoice

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores the JARVIS provider and encrypts its API key with Android Keystore. */
object JarvisSettingsStore {
    data class Config(val provider: String, val apiKey: String)
    private const val PREFS = "chatwork_jarvis_settings"
    private const val KEY = "provider_api_key"
    private const val ALIAS = "chatwork_jarvis_api_key_v1"

    fun read(context: Context): Config {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encrypted = prefs.getString(KEY, null)
        val apiKey = encrypted?.let { runCatching { decrypt(it) }.getOrNull() }.orEmpty()
        return Config(prefs.getString("provider", "groq") ?: "groq", apiKey)
    }

    fun save(context: Context, provider: String, newKey: String) {
        require(provider == "groq" || provider == "gemini") { "Choose Groq or Google AI Studio · Gemini." }
        val old = read(context)
        require(newKey.isNotBlank() || (old.apiKey.isNotBlank() && old.provider == provider)) {
            "Enter an API key when saving or changing the AI provider."
        }
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("provider", provider)
        if (newKey.isNotBlank()) edit.putString(KEY, encrypt(newKey.trim()))
        check(edit.commit()) { "Could not save JARVIS settings." }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        require(bytes.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
}
