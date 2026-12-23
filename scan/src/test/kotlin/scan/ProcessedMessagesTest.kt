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
        ProcessedMessages(path).record(listOf(ProcessedMessages.key("me@x.test", "m1")))

        val reopened = ProcessedMessages(path)
        assertTrue(ProcessedMessages.key("me@x.test", "m1") in reopened)
        assertFalse(ProcessedMessages.key("me@x.test", "m2") in reopened)
    }

    @Test
    fun `the same message recorded twice is stored once`(@TempDir dir: Path) {
        val path = dir.resolve("processed.txt")
        val store = ProcessedMessages(path)
        repeat(3) { store.record(listOf(ProcessedMessages.key("me@x.test", "m1"))) }
        assertEquals(1, ProcessedMessages(path).size)
    }

    @Test
    fun `the same message id in two accounts is two entries`(@TempDir dir: Path) {
        val path = dir.resolve("processed.txt")
        val store = ProcessedMessages(path)
        store.record(listOf(ProcessedMessages.key("a@x.test", "m1")))
        store.record(listOf(ProcessedMessages.key("b@x.test", "m1")))
        assertEquals(2, ProcessedMessages(path).size)
    }

    private fun scanner(mail: FakeMail, path: Path) = Scanner(mail, processed = ProcessedMessages(path))

    @Test
    fun `a second scan fetches nothing and says so`(@TempDir dir: Path) = runBlocking {
        val path = dir.resolve("processed.txt")
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml", "jr-train-jsonld.eml")

        val first = scanner(mail, path).run { scan("me@x.test", "q", maxMessages = 10).also(::commit) }
        val second = scanner(mail, path).scan("me@x.test", "q", maxMessages = 10)

        assertEquals(2, first.fetched)
        assertEquals(0, second.fetched)
        assertEquals(2, second.alreadySeen)
    }

    @Test
    fun `mail whose bookings were never saved is read again`(@TempDir dir: Path) = runBlocking {
        val path = dir.resolve("processed.txt")
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")

        scanner(mail, path).scan("me@x.test", "q", maxMessages = 10)

        assertEquals(2, scanner(mail, path).scan("me@x.test", "q", maxMessages = 10).reservations.size)
    }

    @Test
    fun `the cap counts new mail, so mail beyond it is reached`(@TempDir dir: Path) = runBlocking {
        val path = dir.resolve("processed.txt")
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml", "jr-train-jsonld.eml")

        repeat(2) { scanner(mail, path).run { scan("me@x.test", "q", maxMessages = 1).also(::commit) } }

        assertEquals(listOf("united-flight-jsonld.eml", "jr-train-jsonld.eml"), mail.fetched)
    }
}
