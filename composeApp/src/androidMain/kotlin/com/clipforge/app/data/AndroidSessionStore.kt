package com.clipforge.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.clipforge.app.data.remote.StringSessionStore
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Saves the login on Android, encrypted.
 *
 * - The **key** lives in the Android Keystore: a secure part of the phone that never lets
 *   the key itself out, so other apps (or someone copying the app's files) can't read it.
 * - The **encrypted session** is saved in the app's private SharedPreferences file.
 *
 * Encryption is AES-GCM, which also detects if the saved data was tampered with.
 * If anything can't be decrypted (e.g. the app's data was restored onto a new phone,
 * where this key doesn't exist), it's treated as "not logged in".
 */
class AndroidSessionStore(context: Context) : StringSessionStore() {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readString(): String? {
        val saved = prefs.getString(KEY_SESSION, null) ?: return null
        return runCatching {
            val (iv, encrypted) = saved.split(SEPARATOR).map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(encrypted).decodeToString()
        }.getOrNull()
    }

    override fun writeString(value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey()) // a fresh random IV every time
        val encrypted = cipher.doFinal(value.encodeToByteArray())
        val saved = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + SEPARATOR +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        prefs.edit().putString(KEY_SESSION, saved).apply()
    }

    override fun deleteString() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    /** Our AES key from the Android Keystore, created the first time it's needed. */
    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "clipforge_session_key"
        const val PREFS_NAME = "clipforge_session"
        const val KEY_SESSION = "session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val SEPARATOR = ":"
    }
}
