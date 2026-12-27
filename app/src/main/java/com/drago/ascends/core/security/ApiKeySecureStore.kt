package com.drago.ascends.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore AES-256-GCM storage for optional cloud API keys.
 * Only ciphertext + IV are written to private SharedPreferences. Plaintext keys are never
 * logged, serialized, or persisted outside this class.
 */
class ApiKeySecureStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun savedOrigins(): Set<String> = prefs.all.keys.asSequence()
        .filter { it.startsWith(KEY_CIPHERTEXT) }
        .map { it.removePrefix(KEY_CIPHERTEXT) }
        .filter { prefs.contains(KEY_IV + it) }
        .toSet()

    fun saveApiKey(baseUrl: String, rawKey: String): Boolean {
        val origin = credentialOrigin(baseUrl) ?: return false
        val clean = rawKey.trim()
        if (clean.isEmpty() || clean.any { it.code !in 33..126 }) return false
        return try {
            val secretKey = getOrCreateMasterKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            cipher.updateAAD(origin.toByteArray())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(KEY_IV + origin, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(KEY_CIPHERTEXT + origin, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encrypt API key with Android Keystore: ${e.javaClass.simpleName}")
            false
        }
    }

    fun readApiKey(baseUrl: String): String? {
        val origin = credentialOrigin(baseUrl) ?: return null
        val ivB64 = prefs.getString(KEY_IV + origin, null) ?: return null
        val ctB64 = prefs.getString(KEY_CIPHERTEXT + origin, null) ?: return null
        return try {
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val ciphertext = Base64.decode(ctB64, Base64.NO_WRAP)
            val secretKey = getExistingMasterKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(origin.toByteArray())
            String(cipher.doFinal(ciphertext), Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decrypt API key (Keystore reset or invalid): ${e.javaClass.simpleName}")
            null
        }
    }

    fun clearApiKey(baseUrl: String) {
        val origin = credentialOrigin(baseUrl) ?: return
        prefs.edit()
            .remove(KEY_IV + origin)
            .remove(KEY_CIPHERTEXT + origin)
            .apply()
        Log.d(TAG, "Cloud API key cleared (hasKey=false)")
    }

    private fun getExistingMasterKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateMasterKey(): SecretKey {
        getExistingMasterKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val TAG = "MobileUse"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "drago_ascends_api_key_master"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "drago_ascends_secure_prefs"
        private const val KEY_IV = "cloud_api_key_iv"
        private const val KEY_CIPHERTEXT = "cloud_api_key_ct"
    }
}
