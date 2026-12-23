package scan

import ledger.CandidateQuery
import ledger.CursorExpired
import ledger.MailChanges
import ledger.MailQuery
import ledger.MailSource
import ledger.MessageGone
import ledger.MessageRef
import ledger.RawMail

class FakeMail(private val messages: Map<String, ByteArray>) : MailSource {

    val failing = mutableSetOf<String>()
    var changes: MailChanges? = null
    var expireCursor = false
    var searchCount = 0
    var lastChangesCursor: String? = null
    var lastLabelId: String? = null
    var cursorValue: String? = "history-1"

    /** Id of the Trip Ledger label, or null when that label is absent. */
    var tripLedgerLabelId: String? = null

    /** Message id to the label ids on its fetched message. */
    val messageLabels: MutableMap<String, Set<String>> = mutableMapOf()

    /** Message id to the label ids on its `labelsAdded` history record. */
    val labelAdded: MutableMap<String, Set<String>> = mutableMapOf()

    /** Message ids Gmail lists and then answers 404 for. */
    val deleted = mutableSetOf<String>()

    /** Message ids sitting in spam, trash or drafts. */
    val setAside = mutableSetOf<String>()

    var fetchFailure: Exception = java.io.IOException("network went away")
    val fetched = mutableListOf<String>()

    override suspend fun search(query: MailQuery): List<MessageRef> {
        if (query.query == CandidateQuery.FLAGGED_LABEL_QUERY) {
            return messageLabels.filterValues { tripLedgerLabelId in it }.keys.map { MessageRef(query.accountId, it) }
        }
        searchCount++
        return messages.keys.take(query.maxResults).map { MessageRef(query.accountId, it) }
    }

    override suspend fun fetch(ref: MessageRef): RawMail {
        fetched += ref.messageId
        if (ref.messageId in failing) throw fetchFailure
        if (ref.messageId in deleted) throw MessageGone(ref.messageId)
        return RawMail(
            messages.getValue(ref.messageId),
            messageLabels[ref.messageId].orEmpty(),
            isSetAside = ref.messageId in setAside,
        )
    }

    override suspend fun fetchRaw(ref: MessageRef): ByteArray = fetch(ref).bytes

    override suspend fun cursor(accountId: String) = cursorValue

    override suspend fun labelId(name: String): String? =
        if (name == CandidateQuery.FLAGGED_LABEL_NAME) tripLedgerLabelId else null

    override suspend fun changesSince(accountId: String, cursor: String, labelId: String?): MailChanges? {
        lastChangesCursor = cursor
        lastLabelId = labelId
        if (expireCursor) throw CursorExpired(accountId, cursor)
        val base = changes ?: return null
        if (labelId == null || labelAdded.isEmpty()) return base
        val labeledIds = labelAdded.filterValues { labelId in it }.keys
        val added = LinkedHashMap<String, MessageRef>()
        base.added.forEach { added[it.messageId] = it }
        labeledIds.forEach { id ->
            added[id] = (added[id] ?: MessageRef(accountId, id)).copy(labeled = true)
        }
        return base.copy(added = added.values.toList())
    }

    companion object {
        fun ofFixtures(vararg names: String) = FakeMail(names.associateWith(::fixture))

        fun fixture(name: String): ByteArray {
            val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("fixtures/$name")
                ?: FakeMail::class.java.getResourceAsStream("/fixtures/$name")
            return checkNotNull(stream) { "no fixture $name" }.use { it.readBytes() }
        }
    }
}
