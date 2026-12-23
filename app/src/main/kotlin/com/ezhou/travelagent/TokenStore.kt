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
import java.security.GeneralSecurityException
import java.util.Base64

private val Context.tokenDataStore by preferencesDataStore("tokens")

/**
 * Refresh token + account email, AEAD-encrypted with a key wrapped by Android Keystore.
 * The access token is never written.
 */
class TokenStore(context: Context) {

    private val app = context.applicationContext
    private val blobKey = stringPreferencesKey("blob")

    private fun aead(): Aead {
        AeadConfig.register()
        return AndroidKeysetManager.Builder()
            .withSharedPref(app, "tink_keyset", KEYSET_PREFERENCES)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://trip_ledger_master")
            .build()
            .keysetHandle
            .getPrimitive(Aead::class.java)
    }

    suspend fun load(): StoredAccount? {
        val encoded = app.tokenDataStore.data.first()[blobKey] ?: return null
        val plain = try {
            aead().decrypt(Base64.getDecoder().decode(encoded), AD)
        } catch (_: GeneralSecurityException) {
            // Android dropped the Keystore key. Nothing can read the token again, and the
            // keyset has to go with it or the next sign-in could not be saved either.
            app.tokenDataStore.edit { it.remove(blobKey) }
            app.deleteSharedPreferences(KEYSET_PREFERENCES)
            return null
        }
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
        val cipher = aead().encrypt(json.toByteArray(Charsets.UTF_8), AD)
        app.tokenDataStore.edit { it[blobKey] = Base64.getEncoder().encodeToString(cipher) }
    }

    data class StoredAccount(val email: String, val refreshToken: String)

    private companion object {
        const val KEYSET_PREFERENCES = "trip_ledger"
        val AD = "trip-ledger-tokens".toByteArray(Charsets.UTF_8)
    }
}
