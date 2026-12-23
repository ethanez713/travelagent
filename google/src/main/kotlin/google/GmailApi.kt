package google

import kotlin.jvm.JvmSuppressWildcards
import kotlinx.serialization.Serializable
import ledger.CursorExpired
import ledger.MailChanges
import ledger.MailQuery
import ledger.MailSource
import ledger.MessageGone
import ledger.MessageRef
import ledger.RawMail
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.Base64

@Serializable
data class GmailMessageId(val id: String, val threadId: String? = null)

@Serializable
data class GmailMessageList(
    val messages: List<GmailMessageId> = emptyList(),
    val nextPageToken: String? = null,
    val resultSizeEstimate: Int = 0,
)

@Serializable
data class GmailMessage(
    val id: String,
    val threadId: String? = null,
    val labelIds: List<String> = emptyList(),
    val internalDate: String? = null,
    val historyId: String? = null,
    val raw: String? = null,
)

@Serializable
data class GmailLabel(val id: String, val name: String = "")

@Serializable
data class GmailLabelList(val labels: List<GmailLabel> = emptyList())

@Serializable
data class GmailProfile(
    val emailAddress: String,
    val historyId: String? = null,
    val messagesTotal: Int = 0,
)

interface GmailApi {
    @GET("gmail/v1/users/me/profile")
    suspend fun profile(): GmailProfile

    @GET("gmail/v1/users/me/messages")
    suspend fun listMessages(
        @Query("q") query: String,
        @Query("maxResults") maxResults: Int = 500,
        @Query("pageToken") pageToken: String? = null,
    ): GmailMessageList

    @GET("gmail/v1/users/me/messages/{id}")
    suspend fun getMessage(
        @Path("id") id: String,
        @Query("format") format: String = "raw",
    ): GmailMessage

    @GET("gmail/v1/users/me/labels")
    suspend fun listLabels(): GmailLabelList

    /**
     * `historyTypes` is repeated (`historyTypes=messageAdded&historyTypes=labelAdded`).
     * One comma-joined value is a different query and does not ask for both.
     */
    @GET("gmail/v1/users/me/history")
    suspend fun listHistory(
        @Query("startHistoryId") startHistoryId: String,
        @Query("historyTypes") historyTypes: List<@JvmSuppressWildcards String> = listOf("messageAdded", "labelAdded"),
        @Query("pageToken") pageToken: String? = null,
        @Query("maxResults") maxResults: Int = 500,
    ): GmailHistoryList

    companion object {
        const val BASE_URL = "https://gmail.googleapis.com/"
    }
}

@Serializable
data class GmailHistoryList(
    val history: List<GmailHistory> = emptyList(),
    val nextPageToken: String? = null,
    val historyId: String? = null,
)

@Serializable
data class GmailHistory(
    val id: String? = null,
    val messagesAdded: List<GmailHistoryAdded> = emptyList(),
    val labelsAdded: List<GmailLabelChange> = emptyList(),
)

@Serializable
data class GmailLabelChange(
    val message: GmailMessageId? = null,
    val labelIds: List<String> = emptyList(),
)

@Serializable
data class GmailHistoryAdded(
    val message: GmailMessageId? = null,
)

/**
 * The Gmail half of `MailSource`.
 *
 * Enumeration is cheap and fetching is not — `messages.list` costs 5 quota units for up to 500
 * ids while `messages.get` costs 20 per message — so the query does the filtering server-side
 * and the caller decides how many survivors to fetch.
 */
class GmailApiSource(
    private val api: GmailApi,
    /**
     * Google documents 6,000 quota units a minute and five `messages.get` a second. Measured
     * against a real mailbox, refusals began at roughly 3,900 units in a sliding minute while
     * fetching 4.47 a second, so the practical ceiling is below the documented one. Pacing
     * under the observed breaking point is cheaper than the retries it avoids. Three a second
     * still met refusals on a 628-message sweep, so it is two.
     */
    private val minFetchIntervalMillis: Long = 500,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val now: () -> Long = System::currentTimeMillis,
) : MailSource {

    private var lastFetchAt: Long? = null

    override suspend fun search(query: MailQuery): List<MessageRef> {
        val refs = mutableListOf<MessageRef>()
        var pageToken: String? = null
        do {
            val page = api.listMessages(query.query, pageSize(query, refs.size), pageToken)
            page.messages.forEach { refs += MessageRef(query.accountId, it.id) }
            pageToken = page.nextPageToken
        } while (pageToken != null && refs.size < query.maxResults)
        return refs.take(query.maxResults)
    }

    override suspend fun fetch(ref: MessageRef): RawMail {
        pace()
        val message = try {
            api.getMessage(ref.messageId, format = "raw")
        } catch (failure: GoogleApiException) {
            if (failure.status == 404) throw MessageGone(ref.messageId)
            throw failure
        }
        val labels = message.labelIds.toSet()
        return RawMail(
            bytes = Base64.getUrlDecoder().decode(message.raw.orEmpty().filterNot(Char::isWhitespace)),
            labelIds = labels,
            isSetAside = labels.any { it in SET_ASIDE },
        )
    }

    override suspend fun fetchRaw(ref: MessageRef): ByteArray = fetch(ref).bytes

    override suspend fun cursor(accountId: String): String? = api.profile().historyId

    override suspend fun labelId(name: String): String? =
        api.listLabels().labels.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id

    override suspend fun changesSince(accountId: String, cursor: String, labelId: String?): MailChanges {
        val added = linkedSetOf<String>()
        val labeled = linkedSetOf<String>()
        var pageToken: String? = null
        var newCursor = cursor
        try {
            do {
                val page = api.listHistory(startHistoryId = cursor, pageToken = pageToken)
                page.history.forEach { record ->
                    record.messagesAdded.mapNotNull { it.message?.id }.forEach { added += it }
                    if (labelId != null) {
                        // The record's labelIds are the ones just added. The nested message
                        // lists every label it carries, and matching those would re-fetch it
                        // on every later label change.
                        record.labelsAdded
                            .filter { labelId in it.labelIds }
                            .mapNotNull { it.message?.id }
                            .forEach { id ->
                                labeled += id
                                added += id
                            }
                    }
                }
                newCursor = page.historyId ?: newCursor
                pageToken = page.nextPageToken
            } while (pageToken != null)
        } catch (failure: GoogleApiException) {
            if (failure.status == 404) throw CursorExpired(accountId, cursor)
            throw failure
        }
        return MailChanges(
            added = added.map { MessageRef(accountId, it, labeled = it in labeled) },
            newCursor = newCursor,
        )
    }

    private fun pageSize(query: MailQuery, fetched: Int) =
        (query.maxResults - fetched).coerceIn(1, 500)

    private companion object {
        /** The candidate query leaves spam and trash out; history lists them like any other mail. */
        val SET_ASIDE = setOf("SPAM", "TRASH", "DRAFT")
    }

    private fun pace() {
        lastFetchAt?.let { last ->
            val wait = minFetchIntervalMillis - (now() - last)
            if (wait > 0) sleep(wait)
        }
        lastFetchAt = now()
    }
}
