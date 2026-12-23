package scan

import kotlinx.coroutines.runBlocking
import ledger.MailChanges
import ledger.MessageRef
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IncrementalScanTest {

    private fun scan(
        mail: FakeMail,
        sync: SyncState,
        processed: ProcessedMessages? = null,
        incremental: Boolean = true,
        maxMessages: Int = 100,
    ) = runBlocking {
        Scanner(mail, processed = processed, sync = sync, historyLimit = 2).run {
            scan("me@example.com", "q", maxMessages, incremental).also(::commit)
        }
    }

    @Test
    fun `a stored cursor reads history and does not search`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        mail.changes = MailChanges(
            listOf(MessageRef("me@example.com", "united-flight-jsonld.eml")),
            newCursor = "history-2",
        )
        val sync = SyncState(directory.resolve("sync.json"))
        sync.record("me@example.com", "history-1")

        val summary = scan(mail, sync)

        assertEquals(ScanSummary.Source.HISTORY, summary.source)
        assertEquals(0, mail.searchCount)
        assertEquals("history-1", mail.lastChangesCursor)
        assertEquals("history-2", sync.historyId("me@example.com"))
        assertEquals(2, summary.reservations.size)
    }

    @Test
    fun `an expired cursor falls back to search and stores a fresh one`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        mail.expireCursor = true
        mail.cursorValue = "history-9"
        val sync = SyncState(directory.resolve("sync.json"))
        sync.record("me@example.com", "stale")

        val summary = scan(mail, sync)

        assertEquals(ScanSummary.Source.CANDIDATE_QUERY, summary.source)
        assertEquals(1, mail.searchCount)
        assertEquals("history-9", sync.historyId("me@example.com"))
        assertEquals(2, summary.reservations.size)
    }

    @Test
    fun `a source with no history never writes a cursor`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        mail.cursorValue = null
        val sync = SyncState(directory.resolve("sync.json"))

        scan(mail, sync)

        assertEquals(1, mail.searchCount)
        assertNull(sync.historyId("me@example.com"))
    }

    @Test
    fun `a search that returns a cursor makes the next scan incremental`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        val sync = SyncState(directory.resolve("sync.json"))

        val first = scan(mail, sync)
        assertEquals(ScanSummary.Source.CANDIDATE_QUERY, first.source)
        assertEquals("history-1", sync.historyId("me@example.com"))

        mail.changes = MailChanges(emptyList(), newCursor = "history-2")
        val second = scan(mail, sync)

        assertEquals(ScanSummary.Source.HISTORY, second.source)
        assertEquals(1, mail.searchCount)
        assertEquals("history-2", sync.historyId("me@example.com"))
    }

    private fun news(vararg ids: String) =
        MailChanges(ids.map { MessageRef("me@example.com", it) }, newCursor = "history-2")

    private val two = arrayOf("united-flight-jsonld.eml", "jr-train-jsonld.eml")

    @Test
    fun `the cursor waits until everything before it has been read`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures(*two)
        mail.changes = news(*two)
        val sync = SyncState(directory.resolve("sync.json")).apply { record("me@example.com", "history-1") }
        val processed = ProcessedMessages(directory.resolve("processed.txt"))

        assertEquals(1, scan(mail, sync, processed, maxMessages = 1).remaining)
        assertEquals("history-1", sync.historyId("me@example.com"))

        assertEquals(0, scan(mail, sync, processed, maxMessages = 1).remaining)
        assertEquals("history-2", sync.historyId("me@example.com"))
        assertEquals(two.toList(), mail.fetched)
    }

    @Test
    fun `a message that could not be fetched holds the cursor and is tried again`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures(*two)
        mail.changes = news(*two)
        mail.failing += two[0]
        val sync = SyncState(directory.resolve("sync.json")).apply { record("me@example.com", "history-1") }
        val processed = ProcessedMessages(directory.resolve("processed.txt"))

        assertEquals(1, scan(mail, sync, processed).unfetched)
        assertEquals("history-1", sync.historyId("me@example.com"))

        mail.failing.clear()
        assertEquals(2, scan(mail, sync, processed).reservations.size)
        assertEquals("history-2", sync.historyId("me@example.com"))
    }

    @Test
    fun `a message deleted since it was listed is settled, not retried`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures(*two)
        mail.changes = news(*two)
        mail.deleted += two[0]
        val sync = SyncState(directory.resolve("sync.json")).apply { record("me@example.com", "history-1") }

        assertTrue(scan(mail, sync).failures.isEmpty())
        assertEquals("history-2", sync.historyId("me@example.com"))
    }

    @Test
    fun `more news than is worth reading one by one is left to the query`(@TempDir directory: Path) {
        val three = two + "marriott-lodging-microdata.eml"
        val mail = FakeMail.ofFixtures(*three)
        mail.changes = news(*three)
        val sync = SyncState(directory.resolve("sync.json")).apply { record("me@example.com", "history-1") }

        assertEquals(ScanSummary.Source.CANDIDATE_QUERY, scan(mail, sync).source)
    }

    @Test
    fun `an unreadable cursor file is a first sync`(@TempDir directory: Path) {
        val path = directory.resolve("sync.json")
        Files.write(path, "{\"me@".toByteArray())
        val sync = SyncState(path)
        assertNull(sync.historyId("me@example.com"))
        sync.record("me@example.com", "history-1")
        assertEquals("history-1", SyncState(path).historyId("me@example.com"))
    }
}
