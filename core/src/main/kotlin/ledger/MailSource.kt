package ledger

import java.time.Instant

data class MailQuery(
    val accountId: String,
    /** Gmail search syntax; the same string works against IMAP's `X-GM-RAW` (SPEC.md S1). */
    val query: String,
    val maxResults: Int = 500,
)

data class MessageRef(
    val accountId: String,
    val messageId: String,
    val receivedAt: Instant? = null,
)

/** Messages added since a stored cursor, and the cursor to store if this page is ingested. */
data class MailChanges(
    val added: List<MessageRef>,
    val newCursor: String,
)

/** A `historyId` older than Gmail retains (~a week, sometimes hours). Catch-up is a search. */
class CursorExpired(val accountId: String, val cursor: String) :
    IllegalStateException("history cursor expired for $accountId")

/**
 * The seam that makes assumption A1 a configuration detail rather than a rewrite (SPEC.md S1):
 * if a refresh token turns out to expire at day seven, an IMAP implementation drops in here.
 */
interface MailSource {
    suspend fun search(query: MailQuery): List<MessageRef>
    suspend fun fetchRaw(ref: MessageRef): ByteArray
    suspend fun cursor(accountId: String): String?
    /**
     * Messages added since [cursor]. `null` means this source has no incremental API (a corpus
     * replay) and the caller should `search`. A cursor Gmail will no longer honour throws
     * [CursorExpired] instead.
     */
    suspend fun changesSince(accountId: String, cursor: String): MailChanges? = null
}
