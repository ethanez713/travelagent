package scan

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import ledger.ReAuthRequired
import org.junit.jupiter.api.io.TempDir

class ScanPassesTest {

    private val names = arrayOf("united-flight-jsonld.eml", "jr-train-jsonld.eml", "marriott-lodging-microdata.eml")
    private val mail = FakeMail.ofFixtures(*names)

    private fun scan(directory: Path, passSize: Int = 1, save: suspend (ScanSummary, Boolean) -> Unit = { _, _ -> }) =
        runBlocking {
            Scanner(
                mail,
                processed = ProcessedMessages(directory.resolve("processed.txt")),
                sync = SyncState(directory.resolve("sync.json")),
            ).scanInPasses("me@example.com", "q", passSize, save = save)
        }

    private fun cursor(directory: Path) = SyncState(directory.resolve("sync.json")).historyId("me@example.com")

    @Test
    fun `passes run until nothing is left, and only the last stores the cursor`(@TempDir directory: Path) {
        val seen = mutableListOf<Triple<Boolean, Int, String?>>()

        val totals = scan(directory) { pass, isFirst -> seen += Triple(isFirst, pass.remaining, pass.commit.cursor) }

        assertEquals(listOf(Triple(true, 2, null), Triple(false, 1, null), Triple(false, 0, "history-1")), seen)
        assertEquals(3, totals.fetched)
        assertEquals("history-1", cursor(directory))
    }

    @Test
    fun `an interruption costs the pass in progress and nothing before or after it`(@TempDir directory: Path) {
        assertFailsWith<CancellationException> {
            scan(directory) { _, isFirst -> if (!isFirst) throw CancellationException("stopped") }
        }
        assertNull(cursor(directory))
        mail.fetched.clear()

        scan(directory)

        assertEquals(names.drop(1), mail.fetched)
    }

    @Test
    fun `a message that fails is tried once a run, and the run still ends`(@TempDir directory: Path) {
        mail.failing += names[0]

        assertEquals(1, scan(directory).unfetched)

        assertEquals(names.toList(), mail.fetched)
        assertNull(cursor(directory))
    }

    @Test
    fun `a mailbox out of reach stops the scan rather than failing every message`(@TempDir directory: Path) {
        mail.failing += names
        assertFailsWith<java.io.IOException> { scan(directory, passSize = 10) }
    }

    @Test
    fun `needing consent again stops the scan at once`(@TempDir directory: Path) {
        mail.failing += names[0]
        mail.fetchFailure = ReAuthRequired("revoked")

        assertFailsWith<ReAuthRequired> { scan(directory, passSize = 10) }

        assertEquals(listOf(names[0]), mail.fetched)
    }
}
