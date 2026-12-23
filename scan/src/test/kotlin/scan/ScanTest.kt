package scan

import kotlinx.coroutines.runBlocking
import ledger.CandidateQuery
import ledger.CandidateScorer
import ledger.CandidateSignals
import ledger.MailChanges
import ledger.MessageRef
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScanTest {

    @Test
    fun `a labelled message scoring zero is still fetched`() {
        val verdict = CandidateScorer.score(
            CandidateSignals(senderDomain = "personal.example", subject = "Hello there"),
        )
        assertEquals(0, verdict.score)
        assertFalse(verdict.isCandidate)

        val mail = FakeMail(mapOf("note" to note("Hello there")))
        mail.tripLedgerLabelId = "Label_9"

        val unlabeled = scan(mail)
        assertEquals(1, unlabeled.fetched)
        assertTrue(unlabeled.stubs.isEmpty(), "the scorer reads this as not travel")
        assertTrue(unlabeled.flagged.isEmpty())

        mail.messageLabels["note"] = setOf("Label_other")
        assertTrue(scan(mail).stubs.isEmpty(), "a different label is not Trip Ledger")

        mail.messageLabels["note"] = setOf("Label_9")
        val labeled = scan(mail)
        assertEquals(1, labeled.fetched)
        assertEquals("note", labeled.stubs.single().origin?.messageId)
        assertEquals(setOf("me@example.com|note"), labeled.flagged)
        assertTrue(labeled.reservations.isEmpty())
    }

    @Test
    fun `a labelAdded history record brings in a message older than the cursor`(@TempDir dir: Path) {
        val mail = FakeMail(mapOf("old-note" to note("Hello there", date = "Tue, 01 Sep 2020 12:00:00 +0000")))
        mail.tripLedgerLabelId = "Label_9"
        mail.messageLabels["old-note"] = setOf("Label_9")
        mail.labelAdded["old-note"] = setOf("Label_9")
        mail.changes = MailChanges(emptyList(), newCursor = "history-2")
        val processed = ProcessedMessages(dir.resolve("processed.txt"))
        processed.record(listOf(ProcessedMessages.key("me@example.com", "old-note")))
        val sync = SyncState(dir.resolve("sync.json"))
        sync.record("me@example.com", "history-1")

        val summary = runBlocking {
            Scanner(mail, processed = processed, sync = sync)
                .scan("me@example.com", CandidateQuery.forWindow(12), maxMessages = 100)
        }

        assertEquals(0, mail.searchCount)
        assertEquals("Label_9", mail.lastLabelId)
        assertEquals(ScanSummary.Source.HISTORY, summary.source)
        assertEquals(1, summary.fetched)
        val stub = summary.stubs.single()
        assertEquals("old-note", stub.origin?.messageId)
        assertEquals("2020-09-01T12:00:00Z", stub.origin?.receivedAt?.toString())
        assertEquals(setOf("me@example.com|old-note"), summary.flagged)
    }

    @Test
    fun `a labelAdded message is fetched ahead of the page cap`(@TempDir dir: Path) {
        val mail = FakeMail(mapOf(
            "fresh" to note("Your flight reservation confirmation", from = "JetBlue <receipts@jetblue.com>"),
            "old-note" to note("Hello there"),
        ))
        mail.tripLedgerLabelId = "Label_9"
        mail.messageLabels["old-note"] = setOf("Label_9")
        mail.labelAdded["old-note"] = setOf("Label_9")
        mail.changes = MailChanges(
            listOf(MessageRef("me@example.com", "fresh")),
            newCursor = "history-2",
        )
        val sync = SyncState(dir.resolve("sync.json"))
        sync.record("me@example.com", "history-1")

        val summary = runBlocking {
            Scanner(mail, sync = sync)
                .scan("me@example.com", CandidateQuery.forWindow(12), maxMessages = 1)
        }

        assertEquals(listOf("old-note"), mail.fetched)
        assertEquals(1, summary.remaining)
        assertEquals(setOf("me@example.com|old-note"), summary.flagged)
    }

    @Test
    fun `a missing Trip Ledger label changes nothing about the scan`(@TempDir dir: Path) {
        val mail = FakeMail(mapOf("old-note" to note("Hello there")))
        mail.labelAdded["old-note"] = setOf("Label_9")
        mail.changes = MailChanges(emptyList(), newCursor = "history-2")
        val sync = SyncState(dir.resolve("sync.json"))
        sync.record("me@example.com", "history-1")

        val summary = runBlocking {
            Scanner(mail, sync = sync)
                .scan("me@example.com", CandidateQuery.forWindow(12), maxMessages = 100)
        }

        assertEquals(0, summary.fetched)
        assertEquals(0, mail.searchCount)
        assertEquals(null, mail.lastLabelId)
        assertTrue(summary.flagged.isEmpty())
        assertTrue(summary.stubs.isEmpty())
    }

    @Test
    fun `the raw file exists only for the flagged stub`(@TempDir dir: Path) {
        val hello = note("Hello there")
        val mail = FakeMail(mapOf(
            "note" to hello,
            "parsed" to FakeMail.fixture("united-flight-jsonld.eml"),
            "candidate" to note("Your flight reservation confirmation", from = "JetBlue <receipts@jetblue.com>"),
        ))
        mail.tripLedgerLabelId = "Label_9"
        mail.messageLabels["note"] = setOf("Label_9")
        mail.messageLabels["parsed"] = setOf("Label_9")
        val flagged = RawCorpus(dir.resolve("flagged"))

        val summary = scan(Scanner(mail, flaggedCorpus = flagged))

        assertTrue(summary.reservations.isNotEmpty(), "a labelled message that parses is a booking")
        assertFalse(summary.flagged.any { it.endsWith("|parsed") })
        assertTrue(summary.stubs.any { it.origin?.messageId == "candidate" })
        assertEquals(setOf("me@example.com|note"), summary.flagged)
        assertEquals(1, flagged.written)

        val folder = dir.resolve("flagged").resolve("me_example_com")
        val raw = folder.resolve("note.eml")
        assertTrue(Files.exists(raw))
        assertTrue(hello.contentEquals(Files.readAllBytes(raw)))
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(raw))
        assertFalse(Files.exists(folder.resolve("parsed.eml")))
        assertFalse(Files.exists(folder.resolve("candidate.eml")))
    }

    private fun scan(mail: FakeMail) = scan(Scanner(mail))

    private fun scan(scanner: Scanner) = runBlocking {
        scanner.scan("me@example.com", CandidateQuery.forWindow(12), maxMessages = 10, incremental = false)
    }

    private fun note(
        subject: String,
        from: String = "Notes <notes@personal.example>",
        date: String = "Tue, 01 Sep 2026 12:00:00 +0000",
    ): ByteArray = """
        From: $from
        To: me@example.com
        Subject: $subject
        Date: $date
        MIME-Version: 1.0
        Content-Type: text/plain; charset=utf-8

        Nothing to extract.
        """.trimIndent().replace("\n", "\r\n").toByteArray()

    @Test
    fun `a sweep reads mail you labelled, even mail an earlier scan passed over`(@TempDir dir: Path) {
        val mail = FakeMail(mapOf("old-note" to note("Hello there")))
        mail.tripLedgerLabelId = "Label_9"
        mail.messageLabels["old-note"] = setOf("Label_9")
        val processed = ProcessedMessages(dir.resolve("processed.txt"))
        processed.record(listOf(ProcessedMessages.key("me@example.com", "old-note")))

        val summary = scan(Scanner(mail, processed = processed))

        assertEquals(setOf("me@example.com|old-note"), summary.flagged)
    }

    @Test
    fun `spam and drafts are passed over unless you labelled them, and stay unread`() {
        val mail = FakeMail(mapOf("spam" to FakeMail.fixture("united-flight-jsonld.eml")))
        mail.setAside += "spam"
        val passed = scan(mail)
        assertTrue(passed.reservations.isEmpty())
        assertTrue(passed.commit.processed.isEmpty(), "mail rescued from spam is read later")

        mail.tripLedgerLabelId = "Label_9"
        mail.messageLabels["spam"] = setOf("Label_9")
        assertEquals(2, scan(mail).reservations.size)
    }
}
