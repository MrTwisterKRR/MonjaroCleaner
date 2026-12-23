package com.monjaro.accelerator.diag

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Credential stays in app-private storage, encrypted with a per-install AndroidKeyStore key.
 *  Do not include it in settings export, reports, BuildConfig, or UI state. */
internal class DiagnosticTokenStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("private_log_credential", Context.MODE_PRIVATE)

    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    fun read(): String? = runCatching {
        val blob = prefs.getString("cipher", null) ?: return@runCatching null
        val parts = blob.split(":")
        if (parts.size != 2) return@runCatching null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false) ?: return@runCatching null,
            GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }.getOrNull()

    fun write(raw: String): Boolean {
        val value = raw.trim()
        if (!validToken(value)) return false
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(true)!!)
            val encoded = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            prefs.edit().putString("cipher", encoded).commit()
        }.getOrDefault(false)
    }

    fun clear(): Boolean = prefs.edit().remove("cipher").commit()

    companion object {
        private const val ALIAS = "monjaro-private-report-v1"
        internal fun validToken(value: String): Boolean =
            value.length in 20..512 && (value.startsWith("github_pat_") || value.startsWith("ghp_")) &&
                value.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' }
    }
}
