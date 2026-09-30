package com.ezhou.travelagent

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.Base64

private val Context.tokenDataStore by preferencesDataStore("tokens")

/**
 * Refresh token + account email, AEAD-encrypted with a key wrapped by Android Keystore.
 * The access token is never written.
 */
class TokenStore(context: Context) {

    private val app = context.applicationContext
    private val blobKey = stringPreferencesKey("blob")
    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(app, "tink_keyset", "trip_ledger")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://trip_ledger_master")
            .build()
            .keysetHandle
            .getPrimitive(Aead::class.java)
    }

    suspend fun load(): StoredAccount? {
        val encoded = app.tokenDataStore.data.first()[blobKey] ?: return null
        val plain = aead.decrypt(Base64.getDecoder().decode(encoded), AD)
        val json = JSONObject(String(plain, Charsets.UTF_8))
        val email = json.optString("email").ifBlank { return null }
        val refresh = json.optString("refreshToken").ifBlank { return null }
        return StoredAccount(email, refresh)
    }

    suspend fun save(account: StoredAccount) {
        val json = JSONObject()
            .put("email", account.email)
            .put("refreshToken", account.refreshToken)
            .toString()
        val cipher = aead.encrypt(json.toByteArray(Charsets.UTF_8), AD)
        app.tokenDataStore.edit { it[blobKey] = Base64.getEncoder().encodeToString(cipher) }
    }

    suspend fun clear() {
        app.tokenDataStore.edit { it.remove(blobKey) }
    }

    data class StoredAccount(val email: String, val refreshToken: String)

    private companion object {
        val AD = "trip-ledger-tokens".toByteArray(Charsets.UTF_8)
    }
}
