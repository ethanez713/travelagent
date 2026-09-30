package scan

import ledger.CursorExpired
import ledger.MailChanges
import ledger.MailQuery
import ledger.MailSource
import ledger.MessageRef

class FakeMail(private val messages: Map<String, ByteArray>) : MailSource {

    val failing = mutableSetOf<String>()
    var changes: MailChanges? = null
    var expireCursor = false
    var searchCount = 0
    var lastChangesCursor: String? = null
    var cursorValue: String? = "history-1"

    override suspend fun search(query: MailQuery): List<MessageRef> {
        searchCount++
        return messages.keys.take(query.maxResults).map { MessageRef(query.accountId, it) }
    }

    override suspend fun fetchRaw(ref: MessageRef): ByteArray {
        if (ref.messageId in failing) throw java.io.IOException("network went away")
        return messages.getValue(ref.messageId)
    }

    override suspend fun cursor(accountId: String) = cursorValue

    override suspend fun changesSince(accountId: String, cursor: String): MailChanges? {
        lastChangesCursor = cursor
        if (expireCursor) throw CursorExpired(accountId, cursor)
        return changes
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
