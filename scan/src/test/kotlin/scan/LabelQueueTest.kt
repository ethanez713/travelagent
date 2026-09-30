package scan

import kotlinx.coroutines.runBlocking
import ledger.CandidateQuery
import ledger.ParseConfidence
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The label is the only manual path in V1 and the app cannot clear it: under `gmail.readonly`
 * a labelled message stays labelled, so everything that would otherwise quietly drop it has to
 * give way (SPEC.md §04).
 */
class LabelQueueTest {

    private fun scan(mail: FakeMail, processed: ProcessedMessages? = null, manualQueue: Boolean) =
        runBlocking {
            Scanner(mail, processed = processed)
                .scan("me@example.com", CandidateQuery.forLabel(), maxMessages = 100, manualQueue = manualQueue)
        }

    @Test
    fun `a labelled message the scorer would reject still becomes a row`() {
        val mail = FakeMail.ofFixtures("marketing-no-markup.eml")

        assertTrue(scan(mail, manualQueue = false).stubs.isEmpty(), "the scorer reads this as marketing")

        val labelled = scan(mail, manualQueue = true)
        assertEquals(1, labelled.stubs.size)
        assertEquals(ParseConfidence.UNPARSED, labelled.stubs.single().parsed.parseConfidence)
    }

    @Test
    fun `a labelled message an earlier scan already saw is read again`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures("marketing-no-markup.eml")
        val processed = ProcessedMessages(directory.resolve("processed.txt"))
        processed.record(ProcessedMessages.key("me@example.com", "marketing-no-markup.eml"))

        assertEquals(1, scan(mail, processed, manualQueue = false).alreadySeen)

        val labelled = scan(mail, processed, manualQueue = true)
        assertEquals(0, labelled.alreadySeen)
        assertEquals(1, labelled.fetched)
    }

    @Test
    fun `a labelled message that parses is a reservation, not a stub beside it`() {
        val labelled = scan(FakeMail.ofFixtures("united-flight-jsonld.eml"), manualQueue = true)

        assertEquals(2, labelled.reservations.size)
        assertTrue(labelled.stubs.isEmpty(), "a parsed message needs no placeholder")
    }
}
