package com.ftork.gamma.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API 키를 휴대폰 보안 저장소(Android Keystore, AES-256-GCM)로 잠가서 저장해요.
 * 저장 파일에는 잠근 값만 남고, 키를 푸는 열쇠는 기기 밖으로 나가지 않아요.
 * 잠그기에 실패하는 아주 드문 기기에서는 예전처럼 그대로 저장해요.
 */
class KeyVault(context: Context) {
    private val prefs = context.getSharedPreferences("ftalk_secrets", Context.MODE_PRIVATE)
    private val cache = HashMap<String, String>()

    @Synchronized
    fun get(name: String): String {
        cache[name]?.let { return it }
        val sealed = prefs.getString("enc_$name", null)
        val value = when {
            sealed != null -> open(sealed) ?: ""
            else -> prefs.getString(name, "") ?: ""
        }
        cache[name] = value
        return value
    }

    @Synchronized
    fun put(name: String, value: String) {
        val v = value.trim()
        val e = prefs.edit().remove(name).remove("enc_$name")
        if (v.isNotEmpty()) {
            val sealed = seal(v)
            if (sealed != null) e.putString("enc_$name", sealed) else e.putString(name, v)
        }
        e.apply()
        cache[name] = v
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }

    private fun seal(plain: String): String? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
    }.getOrNull()

    private fun open(sealed: String): String? = runCatching {
        val cut = sealed.indexOf(':')
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(sealed.substring(0, cut), Base64.NO_WRAP)))
        String(c.doFinal(Base64.decode(sealed.substring(cut + 1), Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    companion object {
        private const val ALIAS = "ftalk_secret_v1"
        const val GEMINI = "geminiKey"
    }
}
