package google

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Supplies a bearer token. Who obtains it — a loopback flow, AppAuth — is not this module's business. */
fun interface AccessTokens {
    suspend fun accessToken(): String
}

class GoogleApiException(val status: Int, val url: String, val detail: String) :
    IOException("HTTP $status from $url: ${summarise(detail)}") {

    /**
     * A quota 403 and a permission 403 are the same status and nothing but the body separates
     * them. Retrying the first is correct and retrying the second is a loop, so the distinction
     * is made here rather than at each call site.
     */
    val isRetryable: Boolean
        get() = status == 429 || status >= 500 || (status == 403 && QUOTA.containsMatchIn(detail))

    private companion object {
        val QUOTA = Regex("""quota|rate ?limit""", RegexOption.IGNORE_CASE)

        /**
         * Google answers a refused call with the whole error object — help links, quota
         * metadata, the lot. One of those is forty lines, and four of them buried a scan
         * report. The message is the part a reader needs.
         */
        fun summarise(detail: String): String =
            Regex(""""message"\s*:\s*"([^"]{0,180})"""").find(detail)?.groupValues?.get(1)
                ?: detail.lineSequence().firstOrNull { it.isNotBlank() }?.take(180).orEmpty()
    }
}

object GoogleHttp {

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    @OptIn(ExperimentalSerializationApi::class)
    fun retrofit(baseUrl: String, client: OkHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    fun client(
        tokens: AccessTokens,
        maxAttempts: Int = 7,
        sleep: (Long) -> Unit = Thread::sleep,
    ): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        // Outermost, so a retry re-runs the whole chain and picks up a fresh bearer token.
        .addInterceptor(retryOnTransientFailure(maxAttempts, sleep))
        .addInterceptor(bearerToken(tokens))
        .addInterceptor(reportErrorBodies())
        .build()

    /**
     * Gmail's per-user ceiling is 6,000 quota units a minute and `messages.get` costs 20, so a
     * twelve-month sweep reaches the limit and is refused with a 403. Without a retry those
     * messages are simply lost from the scan — measured at 20 of 227 on a real mailbox.
     */
    private fun retryOnTransientFailure(maxAttempts: Int, sleep: (Long) -> Unit) = Interceptor { chain ->
        var attempt = 1
        while (true) {
            try {
                return@Interceptor chain.proceed(chain.request())
            } catch (failure: GoogleApiException) {
                if (!failure.isRetryable || attempt >= maxAttempts) throw failure
                sleep(backoffMillis(attempt))
                attempt++
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    /**
     * A quota window is a minute wide, so the waiting has to add up to a minute before giving
     * up. Five attempts backing off 1, 2, 4 and 8 seconds wait fifteen seconds in total and
     * then report failure inside the same window that refused the first call.
     */
    internal fun backoffMillis(attempt: Int): Long = (1_000L shl (attempt - 1)).coerceAtMost(30_000L)

    private fun bearerToken(tokens: AccessTokens) = Interceptor { chain ->
        val token = kotlinx.coroutines.runBlocking { tokens.accessToken() }
        chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $token").build())
    }

    /**
     * Google reports what is wrong in the response body, and Retrofit's own exception carries
     * only the status line. Surfacing the body is the difference between a debuggable failure
     * and "HTTP 403".
     */
    private fun reportErrorBodies() = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful) {
            val detail = response.peekBody(8 * 1024).string().ifBlank { response.message }
            throw GoogleApiException(response.code, chain.request().url.encodedPath, detail)
        }
        response
    }
}
