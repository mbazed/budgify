package com.mbazed.budgify

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Store only an explicitly supplied and verified password, scoped to one owner and issuer.
internal class StatementUnlockProfile(context: Context) {
    private val app = context.applicationContext
    private val owner = accountScope(app).owner
    private val alias = "budgify-statement-$owner"
    private val prefs = app.getSharedPreferences(alias, Context.MODE_PRIVATE)
    val configured get() = owner != null && prefs.all.isNotEmpty()

    companion object {
        private const val HINTS_PROFILE_KEY = "__hints_profile_v1__"
    }

    private fun store(): KeyStore {
        check(owner != null && owner == accountScope(app).owner && Cloud(app).signedIn)
        return KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    }

    fun save(issuer: String, password: String) {
        val key = store().getKey(alias, null) as? SecretKey ?:
            KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(issuer.toByteArray())
        val bytes = password.toByteArray()
        val encoded = try { cipher.iv + cipher.doFinal(bytes) } finally { bytes.fill(0) }
        check(prefs.edit().putString(issuer, Base64.encodeToString(encoded, Base64.NO_WRAP)).commit())
    }

    fun read(issuer: String): String? {
        val saved = prefs.getString(issuer, null) ?: return null
        val bytes = Base64.decode(saved, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, store().getKey(alias, null) as SecretKey, GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(issuer.toByteArray())
        val plain = cipher.doFinal(bytes, 12, bytes.size - 12)
        return try { String(plain, Charsets.UTF_8) } finally { plain.fill(0) }
    }

    fun saveProfile(profile: UnlockHintsProfile) {
        if (profile.isEmpty) {
            store()
            check(prefs.edit().remove(HINTS_PROFILE_KEY).commit())
            return
        }
        val json = org.json.JSONObject()
            .put("n", profile.cardName.trim())
            .put("d", profile.dobDdMmYyyy.filter(Char::isDigit).take(8))
            .put("c", profile.cardLast4.filter(Char::isDigit).takeLast(4))
            .toString()
        save(HINTS_PROFILE_KEY, json)
    }

    fun readProfile(): UnlockHintsProfile? {
        val raw = read(HINTS_PROFILE_KEY) ?: return null
        return runCatching {
            val o = org.json.JSONObject(raw)
            UnlockHintsProfile(
                cardName = o.optString("n"),
                dobDdMmYyyy = o.optString("d"),
                cardLast4 = o.optString("c"),
            )
        }.getOrNull()?.takeUnless { it.isEmpty }
    }

    fun clear() {
        store().deleteEntry(alias)
        check(prefs.edit().clear().commit())
    }
}
