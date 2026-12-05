package com.bobos.shell.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Which assistant answers. */
enum class Provider(val label: String) { CLAUDE("Claude"), GEMINI("Gemini") }

/**
 * Assistant settings. API keys are entered on the tablet, encrypted with a
 * key that lives in the Android Keystore, and only ever sent to the
 * provider they belong to.
 */
object AssistantStore {
    private const val PREFS = "bob_assistant"
    private const val ALIAS = "bob_assistant_keys"

    val claudeModels = listOf(
        "claude-opus-5-5" to "Claude Opus 5.5 · smartest",
        "claude-sonnet-5-5" to "Claude Sonnet 5.5 · faster",
        "claude-haiku-5-5" to "Claude Haiku 5.5 · fastest, cheapest",
    )
    const val DEFAULT_GEMINI_MODEL = "gemini-pro-latest"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun provider(c: Context) = runCatching { Provider.valueOf(prefs(c).getString("provider", null)!!) }.getOrDefault(Provider.CLAUDE)
    fun setProvider(c: Context, p: Provider) = prefs(c).edit().putString("provider", p.name).apply()

    fun claudeModel(c: Context) = prefs(c).getString("claude_model", claudeModels[0].first)!!
    fun setClaudeModel(c: Context, m: String) = prefs(c).edit().putString("claude_model", m).apply()

    fun geminiModel(c: Context) = prefs(c).getString("gemini_model", DEFAULT_GEMINI_MODEL)!!.ifBlank { DEFAULT_GEMINI_MODEL }
    fun setGeminiModel(c: Context, m: String) = prefs(c).edit().putString("gemini_model", m.trim()).apply()

    /** Attach a picture of the screen to the first question after opening. Off until the user turns it on. */
    fun shareScreen(c: Context) = prefs(c).getBoolean("share_screen", false)
    fun setShareScreen(c: Context, on: Boolean) = prefs(c).edit().putBoolean("share_screen", on).apply()

    /** Let the assistant open apps, move windows and open panels. */
    fun allowControl(c: Context) = prefs(c).getBoolean("allow_control", true)
    fun setAllowControl(c: Context, on: Boolean) = prefs(c).edit().putBoolean("allow_control", on).apply()

    fun apiKey(c: Context, p: Provider): String? =
        prefs(c).getString("key_" + p.name, null)?.let { runCatching { decrypt(it) }.getOrNull() }?.takeIf { it.isNotBlank() }

    fun setApiKey(c: Context, p: Provider, key: String?) {
        val e = prefs(c).edit()
        if (key.isNullOrBlank()) e.remove("key_" + p.name) else e.putString("key_" + p.name, encrypt(key.trim()))
        e.apply()
    }

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val body = cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(body, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val (iv, body) = stored.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(body, Base64.NO_WRAP)))
    }
}
