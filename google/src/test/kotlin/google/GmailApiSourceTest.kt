package google

import kotlinx.coroutines.runBlocking
import ledger.CursorExpired
import ledger.MailQuery
import ledger.MessageRef
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GmailApiSourceTest {

    @Test
    fun `search follows page tokens`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"messages":[{"id":"a"},{"id":"b"}],"nextPageToken":"p2"}""")
            server.enqueue("""{"messages":[{"id":"c"}]}""")

            val refs = GmailApiSource(server.api<GmailApi>())
                .search(MailQuery("me@example.com", "subject:confirmation", maxResults = 10))

            assertEquals(listOf("a", "b", "c"), refs.map { it.messageId })
            assertEquals(2, server.server.requestCount)
        }
    }

    @Test
    fun `search stops at maxResults rather than draining the mailbox`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"messages":[{"id":"a"},{"id":"b"}],"nextPageToken":"p2"}""")

            val refs = GmailApiSource(server.api<GmailApi>())
                .search(MailQuery("me@example.com", "q", maxResults = 2))

            assertEquals(2, refs.size)
            assertEquals(1, server.server.requestCount)
        }
    }

    @Test
    fun `raw MIME arrives base64url encoded and comes back as bytes`() = runBlocking {
        val mime = "From: a@b.example\r\nSubject: Hi ~ ?\r\n\r\nbody"
        val encoded = Base64.getUrlEncoder().encodeToString(mime.toByteArray())

        TestServer().use { server ->
            server.enqueue("""{"id":"m1","raw":"$encoded"}""")

            val raw = GmailApiSource(server.api<GmailApi>())
                .fetchRaw(MessageRef("me@example.com", "m1"))

            assertEquals(mime, String(raw))
            assertTrue(server.server.takeRequest().path!!.contains("format=raw"))
        }
    }

    @Test
    fun `a Google error body reaches the exception instead of a bare status`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"error":{"code":403,"message":"Request had insufficient authentication scopes."}}""", code = 403)

            val failure = assertFailsWith<GoogleApiException> {
                GmailApiSource(server.api<GmailApi>()).cursor("me@example.com")
            }
            assertEquals(403, failure.status)
            assertTrue(failure.detail.contains("insufficient authentication scopes"), failure.detail)
        }
    }

    @Test
    fun `history pages concatenate newly added message ids`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                """{"history":[{"messagesAdded":[{"message":{"id":"a"}},{"message":{"id":"b"}}]}],
                    "nextPageToken":"p2","historyId":"10"}""",
            )
            server.enqueue(
                """{"history":[{"messagesAdded":[{"message":{"id":"c"}}]}],"historyId":"11"}""",
            )

            val changes = GmailApiSource(server.api<GmailApi>())
                .changesSince("me@example.com", "9")

            assertEquals(listOf("a", "b", "c"), changes.added.map { it.messageId })
            assertEquals("11", changes.newCursor)
            val first = server.server.takeRequest()
            assertTrue(first.path!!.contains("startHistoryId=9"), first.path)
            assertTrue(first.path!!.contains("historyTypes=messageAdded"), first.path)
        }
    }

    @Test
    fun `an empty history page is a successful no-op, not a missing cursor`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"historyId":"12"}""")

            val changes = GmailApiSource(server.api<GmailApi>())
                .changesSince("me@example.com", "12")

            assertEquals(emptyList(), changes.added)
            assertEquals("12", changes.newCursor)
        }
    }

    @Test
    fun `a 404 on history is a CursorExpired rather than a retried fetch`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"error":{"code":404,"message":"Requested entity was not found."}}""", code = 404)

            assertFailsWith<CursorExpired> {
                GmailApiSource(server.api<GmailApi>()).changesSince("me@example.com", "stale")
            }
            assertEquals(1, server.server.requestCount)
        }
    }
}
