package scan

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A rule written today has to reach mail read yesterday, and the scan log is the only record of
 * which messages that is.
 */
class RescanTest {

    private fun logAt(directory: Path) = ScanLog(directory.resolve("scan-log.jsonl"))

    private fun scan(mail: FakeMail, log: ScanLog, account: String = "me@example.com") = runBlocking {
        Scanner(mail, log = log).scan(account, "q", maxMessages = 100)
    }

    @Test
    fun `the log names what could not be read, and nothing that parsed`(@TempDir directory: Path) {
        val log = logAt(directory)
        scan(FakeMail.ofFixtures("united-flight-jsonld.eml", "marketing-no-markup.eml"), log)

        assertEquals(listOf("marketing-no-markup.eml"), log.unreadable("me@example.com"))
    }

    @Test
    fun `a fetch that failed is worth retrying`(@TempDir directory: Path) {
        val log = logAt(directory)
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        mail.failing += "united-flight-jsonld.eml"

        scan(mail, log)

        assertEquals(listOf("united-flight-jsonld.eml"), log.unreadable("me@example.com"))
    }

    @Test
    fun `a message read on a later pass stops coming back`(@TempDir directory: Path) {
        val log = logAt(directory)
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        mail.failing += "united-flight-jsonld.eml"
        scan(mail, log)

        mail.failing.clear()
        runBlocking { Scanner(mail, log = log).rescan("me@example.com", log.unreadable("me@example.com"), 100) }

        assertTrue(log.unreadable("me@example.com").isEmpty())
    }

    @Test
    fun `a rescan reads the named messages and ignores what an earlier scan ingested`(
        @TempDir directory: Path,
    ) {
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        val processed = ProcessedMessages(directory.resolve("processed.txt"))
        processed.record(ProcessedMessages.key("me@example.com", "united-flight-jsonld.eml"))

        val summary = runBlocking {
            Scanner(mail, processed = processed)
                .rescan("me@example.com", listOf("united-flight-jsonld.eml"), maxMessages = 100)
        }

        assertEquals(2, summary.reservations.size, "a rescan re-reads by id, not by what is unseen")
        assertEquals(0, summary.alreadySeen)
    }

    @Test
    fun `another mailbox's message ids are not rescanned against this one`(@TempDir directory: Path) {
        val log = logAt(directory)
        scan(FakeMail.ofFixtures("marketing-no-markup.eml"), log, account = "other@example.com")

        assertTrue(log.unreadable("me@example.com").isEmpty())
        assertEquals(listOf("marketing-no-markup.eml"), log.unreadable("other@example.com"))
    }

    @Test
    fun `lines written before the log carried an account are still rescannable`(@TempDir directory: Path) {
        val path = directory.resolve("scan-log.jsonl")
        Files.createDirectories(directory)
        Files.writeString(path, """{"at":"2026-01-01T00:00:00Z","messageId":"old1","outcome":"unreadable"}""" + "\n")

        assertEquals(listOf("old1"), ScanLog(path).unreadable("me@example.com"))
    }
}
