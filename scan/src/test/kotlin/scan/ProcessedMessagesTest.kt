package scan

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProcessedMessagesTest {

    @Test
    fun `a recorded message survives a restart, because that is the whole point`(@TempDir dir: Path) {
        val path = dir.resolve("processed.txt")
        ProcessedMessages(path).record(ProcessedMessages.key("me@x.test", "m1"))

        val reopened = ProcessedMessages(path)
        assertTrue(ProcessedMessages.key("me@x.test", "m1") in reopened)
        assertFalse(ProcessedMessages.key("me@x.test", "m2") in reopened)
    }

    @Test
    fun `the same message recorded twice is stored once`(@TempDir dir: Path) {
        val path = dir.resolve("processed.txt")
        val store = ProcessedMessages(path)
        repeat(3) { store.record(ProcessedMessages.key("me@x.test", "m1")) }
        assertEquals(1, ProcessedMessages(path).size)
    }

    @Test
    fun `the same message id in two accounts is two entries`(@TempDir dir: Path) {
        val path = dir.resolve("processed.txt")
        val store = ProcessedMessages(path)
        store.record(ProcessedMessages.key("a@x.test", "m1"))
        store.record(ProcessedMessages.key("b@x.test", "m1"))
        assertEquals(2, ProcessedMessages(path).size)
    }

    @Test
    fun `a second scan fetches nothing and says so`(@TempDir dir: Path) = runBlocking {
        val path = dir.resolve("processed.txt")
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml", "jr-train-jsonld.eml")

        val first = Scanner(mail, processed = ProcessedMessages(path))
            .scan("me@x.test", "q", maxMessages = 10)
        val second = Scanner(mail, processed = ProcessedMessages(path))
            .scan("me@x.test", "q", maxMessages = 10)

        assertEquals(2, first.fetched)
        assertEquals(0, second.fetched)
        assertEquals(2, second.alreadySeen)
        assertTrue(second.reservations.isEmpty(), "nothing re-ingested means nothing re-emitted")
    }

    @Test
    fun `an interrupted scan resumes where it stopped`(@TempDir dir: Path) = runBlocking {
        val path = dir.resolve("processed.txt")
        val mail = FakeMail.ofFixtures(
            "united-flight-jsonld.eml", "jr-train-jsonld.eml", "marriott-lodging-microdata.eml",
        )
        Scanner(mail, processed = ProcessedMessages(path)).scan("me@x.test", "q", maxMessages = 1)

        val rest = Scanner(mail, processed = ProcessedMessages(path)).scan("me@x.test", "q", maxMessages = 10)

        assertEquals(2, rest.fetched, "the message already taken is not taken again")
        assertEquals(1, rest.alreadySeen)
    }
}
