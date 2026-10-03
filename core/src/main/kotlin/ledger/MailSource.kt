package ledger

import java.time.Instant

data class MailQuery(
    val accountId: String,
    /** Gmail search syntax; the same string works against IMAP's `X-GM-RAW`. */
    val query: String,
    val maxResults: Int = 500,
)

data class MessageRef(
    val accountId: String,
    val messageId: String,
    val receivedAt: Instant? = null,
    /**
     * This id arrived because the Trip Ledger label was added to it. A message an earlier
     * scan already scored and dropped is otherwise skipped, and the label cannot be cleared
     * from here, so the flag would do nothing.
     */
    val labeled: Boolean = false,
)

/** One fetched message. [labelIds] is empty when the source has no label metadata. */
class RawMail(
    val bytes: ByteArray,
    val labelIds: Set<String> = emptySet(),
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
 * The seam that makes assumption A1 a configuration detail rather than a rewrite:
 * if a refresh token turns out to expire at day seven, an IMAP implementation drops in here.
 */
interface MailSource {
    suspend fun search(query: MailQuery): List<MessageRef>
    suspend fun fetchRaw(ref: MessageRef): ByteArray

    /** [fetchRaw] plus the label ids on the message, when the source has them. */
    suspend fun fetch(ref: MessageRef): RawMail = RawMail(fetchRaw(ref))

    suspend fun cursor(accountId: String): String?

    /**
     * Id of the label named [name], or null when this source has no labels or the mailbox has
     * none by that name. A missing label is not an error.
     */
    suspend fun labelId(name: String): String? = null

    /**
     * Messages added since [cursor], plus any message [labelId] was applied to — labelling an
     * older message does not add the message, it only adds the label. A null return means this
     * source has no incremental API (a corpus replay) and the caller should `search`. A cursor
     * Gmail will no longer honour throws [CursorExpired] instead.
     */
    suspend fun changesSince(accountId: String, cursor: String, labelId: String? = null): MailChanges? = null
}
