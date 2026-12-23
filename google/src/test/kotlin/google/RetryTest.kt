package google

import kotlinx.coroutines.runBlocking
import ledger.MailQuery
import ledger.MessageGone
import ledger.MessageRef
import ledger.ReAuthRequired
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import java.io.IOException
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RetryTest {

    private val quota403 = """{"error":{"code":403,"message":
        "Quota exceeded for quota metric 'Total Query Cost' and limit 'Units per minute per user'"}}"""
    private val scopes403 = """{"error":{"code":403,"message":
        "Request had insufficient authentication scopes."}}"""

    private fun source(server: TestServer) =
        GmailApiSource(server.api<GmailApi>(), minFetchIntervalMillis = 0)

    private fun rawBody() =
        """{"id":"m1","raw":"${Base64.getUrlEncoder().encodeToString("From: a@b.test\r\n\r\nx".toByteArray())}"}"""

    @Test
    fun `a quota refusal is retried rather than losing the message`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(quota403, code = 403)
            server.enqueue(quota403, code = 403)
            server.enqueue(rawBody())

            val raw = source(server).fetchRaw(MessageRef("me", "m1"))

            assertTrue(raw.isNotEmpty())
            assertEquals(3, server.server.requestCount)
        }
    }

    @Test
    fun `backoff grows between attempts so a minute-wide window can clear`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(quota403, code = 403)
            server.enqueue(quota403, code = 403)
            server.enqueue(rawBody())

            source(server).fetchRaw(MessageRef("me", "m1"))

            assertEquals(listOf(1_000L, 2_000L), server.sleeps)
        }
    }

    @Test
    fun `a permission refusal is not retried, because retrying it is a loop`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(scopes403, code = 403)

            assertFailsWith<GoogleApiException> { source(server).cursor("me") }
            assertEquals(1, server.server.requestCount)
            assertTrue(server.sleeps.isEmpty())
        }
    }

    @Test
    fun `retries are bounded and the failure still surfaces`() = runBlocking {
        TestServer().use { server ->
            repeat(4) { server.enqueue(quota403, code = 403) }

            val failure = assertFailsWith<GoogleApiException> {
                source(server).fetchRaw(MessageRef("me", "m1"))
            }

            assertEquals(403, failure.status)
            assertEquals(4, server.server.requestCount)
        }
    }

    @Test
    fun `a rate-limit 429 and a server error are both retried`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"error":{"code":429,"message":"rateLimitExceeded"}}""", code = 429)
            server.enqueue("""{"error":{"code":503,"message":"backendError"}}""", code = 503)
            server.enqueue("""{"messages":[{"id":"a"}]}""")

            val refs = source(server).search(MailQuery("me", "q", maxResults = 5))

            assertEquals(listOf("a"), refs.map { it.messageId })
            assertEquals(3, server.server.requestCount)
        }
    }

    @Test
    fun `fetches are paced apart so the quota window is not burned through`() = runBlocking {
        TestServer().use { server ->
            repeat(3) { server.enqueue(rawBody()) }
            val slept = mutableListOf<Long>()
            var clock = 0L
            val paced = GmailApiSource(
                server.api<GmailApi>(),
                minFetchIntervalMillis = 333,
                sleep = { slept += it; clock += it },
                now = { clock },
            )

            repeat(3) { paced.fetchRaw(MessageRef("me", "m$it")) }

            assertEquals(listOf(333L, 333L), slept, "the first fetch waits for nothing")
        }
    }
}

class ConnectionTest {

    private val ref = MessageRef("me", "m1")

    private fun TestServer.drop() =
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))

    @Test
    fun `a dropped connection is tried again for a read`() = runBlocking {
        TestServer().use { server ->
            server.drop()
            server.enqueue("""{"id":"m1","raw":"eA"}""")
            assertEquals("x", String(GmailApiSource(server.api<GmailApi>(), 0).fetchRaw(ref)))
        }
    }

    @Test
    fun `nothing that creates is sent twice, because the first may have arrived`() = runBlocking {
        TestServer().use { server ->
            server.drop()
            assertFailsWith<IOException> { server.api<DriveApi>().createFile(DriveFile(name = "Trip Ledger")) }
            assertEquals(1, server.server.requestCount)
        }
    }

    @Test
    fun `the wait Google asks for is the wait it gets`() = runBlocking {
        TestServer().use { server ->
            server.server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "45"))
            server.enqueue("""{"id":"m1","raw":"eA"}""")
            GmailApiSource(server.api<GmailApi>(), 0).fetchRaw(ref)
            assertEquals(listOf(45_000L), server.sleeps)
        }
    }

    @Test
    fun `needing consent again is reported at once, and any other token failure as a failed call`() = runBlocking {
        TestServer().use { server ->
            suspend fun profileWith(tokens: AccessTokens) = GoogleHttp
                .retrofit(server.server.url("/").toString(), GoogleHttp.client(tokens) { }).create(GmailApi::class.java)
                .profile()
            var asked = 0
            assertFailsWith<ReAuthRequired> { profileWith { asked++; throw ReAuthRequired("revoked") } }
            assertEquals(1, asked)
            assertFailsWith<IOException> { profileWith { error("not JSON") } }
            assertEquals(0, server.server.requestCount)
        }
    }

    @Test
    fun `a message deleted since it was listed is gone, and spam is marked as set aside`() = runBlocking {
        TestServer().use { server ->
            val source = GmailApiSource(server.api<GmailApi>(), 0)
            server.enqueue("""{"error":{"code":404,"message":"Not found"}}""", 404)
            assertFailsWith<MessageGone> { source.fetch(ref) }
            server.enqueue("""{"id":"m1","raw":"eA","labelIds":["SPAM"]}""")
            assertTrue(source.fetch(ref).isSetAside)
        }
    }
}

class QuotaReportingTest {

    @Test
    fun `a refusal reports its message, not the whole error object`() = runBlocking {
        val body = """{"error":{"code":403,
            "message":"Quota exceeded for quota metric 'Total Query Cost' and limit 'Units per minute per user'",
            "errors":[{"domain":"usageLimits","reason":"rateLimitExceeded"}],
            "details":[{"@type":"type.googleapis.com/google.rpc.Help","links":[
              {"description":"Request a higher quota limit.","url":"https://cloud.google.com/docs/quotas"}]}]}}"""
        TestServer().use { server ->
            repeat(8) { server.enqueue(body, code = 403) }
            val failure = assertFailsWith<GoogleApiException> {
                GmailApiSource(server.api<GmailApi>(), minFetchIntervalMillis = 0)
                    .fetchRaw(ledger.MessageRef("me", "m1"))
            }
            assertTrue(failure.message!!.contains("Quota exceeded"), failure.message!!)
            assertFalse(failure.message!!.contains("cloud.google.com/docs/quotas"),
                "the help links are not what a reader needs")
            assertTrue(failure.message!!.length < 260, "length ${failure.message!!.length}")
        }
    }

    @Test
    fun `the backoff adds up to the width of the window it is waiting on`() {
        val total = (1..6).sumOf { GoogleHttp.backoffMillis(it) }
        assertTrue(total >= 60_000, "waited only ${total / 1000}s before giving up on a 60s window")
    }
}
