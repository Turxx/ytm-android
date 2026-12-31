package com.ytmrs.android

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.ytmrs.core.Account
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the signed-in Google cookie header and cached account profile in
 * app-private storage, encrypted with a key that lives in the Android
 * Keystore. The cookie never goes to logs, commits or backups.
 */
object AccountStore {
    private const val PREFS = "ytm_account"
    private const val KEY_IV = "iv"
    private const val KEY_DATA = "data"
    private const val KEY_ACCOUNT_IV = "account_iv"
    private const val KEY_ACCOUNT_DATA = "account_data"
    private const val ALIAS = "ytm_account_cookie"

    @Volatile
    private var app: Context? = null

    /** The last cookie written, to skip encrypting the same value again. */
    @Volatile
    private var lastSaved: String? = null

    /** Saved session details for a signed-in account. */
    data class Session(
        val cookie: String,
        val index: Int,
        val pageId: String?,
        val visitorData: String?
    )

    private const val KEY_SESSION_IV = "session_iv"
    private const val KEY_SESSION_DATA = "session_data"

    fun init(context: Context) {
        app = context.applicationContext
    }

    private fun prefs(): SharedPreferences? =
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The stored cookie header, or null when signed out or unreadable. */
    @Synchronized
    fun load(): String? {
        val prefs = prefs() ?: return null
        val iv = prefs.getString(KEY_IV, null)
        val data = prefs.getString(KEY_DATA, null)
        if (iv == null || data == null) return null
        return try {
            decrypt(
                Base64.decode(iv, Base64.NO_WRAP),
                Base64.decode(data, Base64.NO_WRAP)
            )
        } catch (e: Exception) {
            android.util.Log.w("AccountStore", "load failed: ${e.javaClass.simpleName}: ${e.message}")
            // The key is gone (or the data is corrupt): forget it.
            prefs.edit().clear().apply()
            lastSaved = null
            null
        }
    }

    /** The saved session details, or a cookie-only session when only the
     *  older cookie store exists. */
    @Synchronized
    fun loadSession(): Session? {
        val prefs = prefs() ?: return null
        val iv = prefs.getString(KEY_SESSION_IV, null)
        val data = prefs.getString(KEY_SESSION_DATA, null)
        if (iv != null && data != null) {
            return try {
                val text = decrypt(
                    Base64.decode(iv, Base64.NO_WRAP),
                    Base64.decode(data, Base64.NO_WRAP)
                )
                val json = org.json.JSONObject(text)
                Session(
                    cookie = json.getString("cookie"),
                    index = json.optInt("index", 0),
                    pageId = json.optString("pageId").takeIf { it.isNotBlank() },
                    visitorData = json.optString("visitorData").takeIf { it.isNotBlank() }
                )
            } catch (e: Exception) {
                android.util.Log.w("AccountStore", "session load failed: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
        }
        // Fall back to the older cookie-only store.
        val cookie = load()
        return cookie?.let { Session(it, 0, null, null) }
    }

    /** Encrypt and store the full session details. */
    @Synchronized
    fun saveSession(cookie: String?, index: Int, pageId: String?, visitorData: String?) {
        if (cookie.isNullOrEmpty()) return
        val prefs = prefs() ?: return
        try {
            val json = org.json.JSONObject().apply {
                put("cookie", cookie)
                put("index", index)
                put("pageId", pageId ?: org.json.JSONObject.NULL)
                put("visitorData", visitorData ?: org.json.JSONObject.NULL)
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(KEY_SESSION_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(KEY_SESSION_DATA, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .apply()
            lastSaved = cookie
        } catch (e: Exception) {
            android.util.Log.w("AccountStore", "session save failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Encrypt and store [cookie]; does nothing when it is null or unchanged. */
    @Synchronized
    fun save(cookie: String?) {
        if (cookie.isNullOrEmpty()) return
        if (lastSaved == cookie) return
        val prefs = prefs() ?: return
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            // The Keystore key makes a fresh random IV for every encryption.
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(cookie.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(KEY_DATA, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .apply()
            lastSaved = cookie
        } catch (e: Exception) {
            android.util.Log.w("AccountStore", "save failed: ${e.javaClass.simpleName}: ${e.message}")
            // Keep any older stored cookie; the session still works in memory.
        }
    }

    /** Store the account name and photo so the signed-in user shows offline. */
    @Synchronized
    fun saveProfile(account: Account) {
        val prefs = prefs() ?: return
        try {
            val json = JSONObject().apply {
                put("name", account.name ?: JSONObject.NULL)
                put("photo", account.photo ?: JSONObject.NULL)
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(KEY_ACCOUNT_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(KEY_ACCOUNT_DATA, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .apply()
        } catch (e: Exception) {
            android.util.Log.w("AccountStore", "profile save failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Cached account name and photo, readable without a network call. */
    @Synchronized
    fun loadProfile(): Account? {
        val prefs = prefs() ?: return null
        val iv = prefs.getString(KEY_ACCOUNT_IV, null)
        val data = prefs.getString(KEY_ACCOUNT_DATA, null)
        if (iv == null || data == null) return null
        return try {
            val text = decrypt(
                Base64.decode(iv, Base64.NO_WRAP),
                Base64.decode(data, Base64.NO_WRAP)
            )
            val json = JSONObject(text)
            Account(
                name = if (json.isNull("name")) null else json.optString("name").takeIf { it.isNotBlank() },
                photo = if (json.isNull("photo")) null else json.optString("photo").takeIf { it.isNotBlank() }
            )
        } catch (e: Exception) {
            android.util.Log.w("AccountStore", "profile load failed: ${e.javaClass.simpleName}: ${e.message}")
            prefs.edit().remove(KEY_ACCOUNT_IV).remove(KEY_ACCOUNT_DATA).apply()
            null
        }
    }

    /** Remove the stored cookie and cached profile. */
    @Synchronized
    fun clear() {
        lastSaved = null
        prefs()?.edit()?.clear()?.apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun decrypt(iv: ByteArray, data: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), Charsets.UTF_8)
    }
}
