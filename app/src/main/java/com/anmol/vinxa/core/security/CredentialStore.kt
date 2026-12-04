package com.anmol.vinxa.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

enum class Credential(val prefKey: String, val label: String, val secret: Boolean) {
    GNANI_API_KEY("gnani_api_key", "Gnani AI API key", true),
    GEMINI_API_KEY("gemini_api_key", "Gemini API key", true),
    GEMINI_MODEL("gemini_model", "Gemini model", false),
}

/**
 * Runtime provider credentials entered by the device owner. Values are encrypted with an AES-GCM key
 * held in the Android Keystore and stored in app-private preferences that are excluded from backup.
 * This protects keys at rest on the device; it does not make a client-side key secret from the
 * device owner (see API_CONTRACT §1).
 */
interface CredentialStore {
    val configured: StateFlow<Set<Credential>>
    fun get(credential: Credential): String?
    fun set(credential: Credential, value: String?)
}

@Singleton
class KeystoreCredentialStore @Inject constructor(
    @ApplicationContext context: Context,
) : CredentialStore {

    private val prefs = context.getSharedPreferences("vinxa_credentials", Context.MODE_PRIVATE)
    private val _configured = MutableStateFlow(Credential.entries.filter { prefs.contains(it.prefKey) }.toSet())
    override val configured: StateFlow<Set<Credential>> = _configured.asStateFlow()

    override fun get(credential: Credential): String? {
        val stored = prefs.getString(credential.prefKey, null) ?: return null
        return runCatching { decrypt(stored) }.getOrNull()
    }

    override fun set(credential: Credential, value: String?) {
        val trimmed = value?.trim()
        if (trimmed.isNullOrEmpty()) {
            prefs.edit().remove(credential.prefKey).apply()
        } else {
            prefs.edit().putString(credential.prefKey, encrypt(trimmed)).apply()
        }
        _configured.value = Credential.entries.filter { prefs.contains(it.prefKey) }.toSet()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val sealed = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_BYTES))
        return String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES), Charsets.UTF_8)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "vinxa_credentials_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
