package com.ezhou.travelagent

import android.content.Intent
import android.net.Uri
import google.AccessTokens
import google.GoogleApis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ledger.ReAuthRequired
import org.json.JSONObject
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

object GoogleAuth {

    val SCOPES = listOf(
        "https://www.googleapis.com/auth/gmail.readonly",
        "https://www.googleapis.com/auth/drive.file",
    )

    private val config = AuthorizationServiceConfiguration(
        Uri.parse("https://accounts.google.com/o/oauth2/v2/auth"),
        Uri.parse("https://oauth2.googleapis.com/token"),
    )

    fun redirectUri(clientId: String): Uri {
        val prefix = clientId.removeSuffix(".apps.googleusercontent.com")
        return Uri.parse("com.googleusercontent.apps.$prefix:/oauth2redirect")
    }

    fun authorizationIntent(service: AuthorizationService, clientId: String): Intent {
        val request = AuthorizationRequest.Builder(
            config, clientId, ResponseTypeValues.CODE, redirectUri(clientId),
        )
            .setScopes(SCOPES)
            .setPrompt("consent")
            .setAdditionalParameters(mapOf("access_type" to "offline"))
            .build()
        return service.getAuthorizationRequestIntent(request)
    }

    suspend fun complete(
        service: AuthorizationService,
        data: Intent,
    ): TokenStore.StoredAccount {
        val ex = AuthorizationException.fromIntent(data)
        if (ex != null) throw ReAuthRequired(ex.errorDescription ?: ex.error ?: "consent failed")
        val response = AuthorizationResponse.fromIntent(data)
            ?: throw ReAuthRequired("consent returned nothing")
        val tokens = suspendCoroutine { cont ->
            service.performTokenRequest(response.createTokenExchangeRequest()) { token, error ->
                when {
                    error != null -> cont.resumeWithException(
                        ReAuthRequired(error.errorDescription ?: error.error ?: "token exchange failed"),
                    )
                    token?.refreshToken == null -> cont.resumeWithException(
                        ReAuthRequired("Google returned no refresh token"),
                    )
                    else -> cont.resume(token)
                }
            }
        }
        val refresh = checkNotNull(tokens.refreshToken)
        val access = tokens.accessToken
            ?: throw ReAuthRequired("Google returned no access token")
        val email = withContext(Dispatchers.IO) {
            GoogleApis(AccessTokens { access }).gmail.profile().emailAddress
        }
        return TokenStore.StoredAccount(email, refresh)
    }
}

/** Access token stays in memory; only the refresh token is stored. Android clients have no secret. */
class RefreshingTokens(
    private val clientId: String,
    private val refreshToken: String,
    private val http: OkHttpClient = OkHttpClient(),
) : AccessTokens {

    @Volatile private var accessToken: String? = null
    @Volatile private var expiresAt: Instant = Instant.EPOCH

    override suspend fun accessToken(): String = withContext(Dispatchers.IO) {
        synchronized(this@RefreshingTokens) {
            val cached = accessToken
            if (cached != null && Instant.now().isBefore(expiresAt.minusSeconds(60))) return@withContext cached
            val body = FormBody.Builder()
                .add("client_id", clientId)
                .add("refresh_token", refreshToken)
                .add("grant_type", "refresh_token")
                .build()
            val request = Request.Builder().url("https://oauth2.googleapis.com/token").post(body).build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (response.code == 400 || response.code == 401) {
                    throw ReAuthRequired("Google no longer accepts the saved sign-in")
                }
                if (!response.isSuccessful) throw IOException("token endpoint returned ${response.code}")
                val obj = JSONObject(text)
                val token = obj.optString("access_token").ifBlank {
                    throw ReAuthRequired("token endpoint omitted access_token")
                }
                val expiresIn = obj.optLong("expires_in", 3600L)
                accessToken = token
                expiresAt = Instant.now().plusSeconds(expiresIn)
                token
            }
        }
    }
}
