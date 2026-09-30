package scan

import kotlinx.coroutines.runBlocking
import ledger.MailChanges
import ledger.MessageRef
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IncrementalScanTest {

    private fun scan(
        mail: FakeMail,
        sync: SyncState,
        processed: ProcessedMessages? = null,
        incremental: Boolean = true,
    ) = runBlocking {
        Scanner(mail, processed = processed, sync = sync)
            .scan("me@example.com", "q", maxMessages = 100, incremental = incremental)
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

        assertTrue(summary.incremental)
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

        assertFalse(summary.incremental)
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
        assertFalse(first.incremental)
        assertEquals("history-1", sync.historyId("me@example.com"))

        mail.changes = MailChanges(emptyList(), newCursor = "history-2")
        val second = scan(mail, sync)

        assertTrue(second.incremental)
        assertEquals(1, mail.searchCount)
        assertEquals("history-2", sync.historyId("me@example.com"))
    }
}
