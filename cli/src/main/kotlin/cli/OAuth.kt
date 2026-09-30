package cli

import com.sun.net.httpserver.HttpServer
import google.AccessTokens
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A throwaway loopback flow for the Phase 1 harness. AppAuth-Android replaces it in Phase 2
 * (SPEC.md §07); nothing else in the tool knows how a token was obtained.
 *
 * PKCE is used even though a desktop client also sends a secret, because a client secret shipped
 * in an installed app is not a secret and the code exchange is what actually needs binding.
 */
object OAuth {

    val SCOPES = listOf(
        "https://www.googleapis.com/auth/gmail.readonly",
        "https://www.googleapis.com/auth/drive.file",
    )

    private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"

    private val json = Json { ignoreUnknownKeys = true }

    fun consent(client: OAuthClient, http: OkHttpClient, openBrowser: (String) -> Unit): TokenResponse {
        val verifier = randomVerifier()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val redirectUri = "http://127.0.0.1:${server.address.port}"
        val received = ArrayBlockingQueue<Result<String>>(1)

        server.createContext("/") { exchange ->
            val query = exchange.requestURI.query.orEmpty().split("&")
                .mapNotNull { it.split("=", limit = 2).takeIf { p -> p.size == 2 } }
                .associate { (k, v) -> k to java.net.URLDecoder.decode(v, Charsets.UTF_8) }
            val outcome = query["code"]?.let { Result.success(it) }
                ?: Result.failure(IllegalStateException(query["error"] ?: "no code in the redirect"))
            received.offer(outcome)

            val body = if (outcome.isSuccess) "Trip Ledger is authorised. You can close this tab."
            else "Authorisation failed: ${query["error"]}"
            val bytes = "<html><body><p>$body</p></body></html>".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        return try {
            openBrowser(authorizationUrl(client, redirectUri, verifier))
            // Generous because the URL is often handed to a person who is elsewhere; the
            // window has to outlast them walking away, not just a browser round trip.
            val code = received.poll(20, TimeUnit.MINUTES)?.getOrThrow()
                ?: error("timed out waiting for the consent redirect")
            exchangeCode(client, http, code, redirectUri, verifier)
        } finally {
            server.stop(0)
        }
    }

    fun authorizationUrl(client: OAuthClient, redirectUri: String, verifier: String): String {
        val parameters = mapOf(
            "client_id" to client.id,
            "redirect_uri" to redirectUri,
            "response_type" to "code",
            "scope" to SCOPES.joinToString(" "),
            "code_challenge" to challenge(verifier),
            "code_challenge_method" to "S256",
            // Without both of these Google returns no refresh token on a repeat consent, and the
            // tool would need a browser round trip on every run.
            "access_type" to "offline",
            "prompt" to "consent",
        )
        return AUTH_ENDPOINT + "?" + parameters.entries.joinToString("&") { (k, v) ->
            "$k=${URLEncoder.encode(v, Charsets.UTF_8)}"
        }
    }

    private fun exchangeCode(
        client: OAuthClient,
        http: OkHttpClient,
        code: String,
        redirectUri: String,
        verifier: String,
    ): TokenResponse = post(http, FormBody.Builder()
        .add("client_id", client.id)
        .add("client_secret", client.secret)
        .add("code", code)
        .add("code_verifier", verifier)
        .add("grant_type", "authorization_code")
        .add("redirect_uri", redirectUri)
        .build())

    fun refresh(client: OAuthClient, http: OkHttpClient, refreshToken: String): TokenResponse =
        post(http, FormBody.Builder()
            .add("client_id", client.id)
            .add("client_secret", client.secret)
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
            .build())

    private fun post(http: OkHttpClient, form: FormBody): TokenResponse {
        val request = Request.Builder().url(TOKEN_ENDPOINT).post(form).build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ReAuthRequired("token endpoint returned ${response.code}: $body")
            return json.decodeFromString<TokenResponse>(body)
        }
    }

    fun challenge(verifier: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

    private fun randomVerifier(): String {
        val bytes = ByteArray(64).also(SecureRandom()::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}

/**
 * Re-consent is a routine path, not an error state: Google revokes a refresh token after six
 * months of non-use and on a password change, and a travel app can plausibly go six months
 * untouched between trips (SPEC.md S1).
 */
class ReAuthRequired(message: String) : IllegalStateException(message)

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long = 3600,
    val scope: String = "",
)

/** Refreshes on demand and keeps the access token only in memory; only the refresh token is stored. */
class RefreshingTokens(
    private val client: OAuthClient,
    private val http: OkHttpClient,
    private val refreshToken: String,
) : AccessTokens {

    private var accessToken: String? = null
    private var expiresAt: Instant = Instant.EPOCH

    @Synchronized
    private fun current(): String {
        if (accessToken == null || Instant.now().isAfter(expiresAt.minusSeconds(60))) {
            val response = OAuth.refresh(client, http, refreshToken)
            accessToken = response.accessToken
            expiresAt = Instant.now().plusSeconds(response.expiresIn)
        }
        return accessToken!!
    }

    override suspend fun accessToken(): String = current()
}
