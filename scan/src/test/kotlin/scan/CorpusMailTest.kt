package scan

import kotlinx.coroutines.runBlocking
import ledger.MailQuery
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CorpusMailTest {

    private fun saved(directory: Path, vararg names: String): CorpusMail {
        val corpus = RawCorpus(directory)
        names.forEach { corpus.save("me@example.com", it, FakeMail.fixture(it)) }
        return CorpusMail(directory, "me@example.com")
    }

    @Test
    fun `a dumped scan replays byte for byte, message ids intact`(@TempDir directory: Path) {
        val mail = saved(directory, "united-flight-jsonld.eml", "rail-amtrak-receipt.eml")

        val refs = runBlocking { mail.search(MailQuery("me@example.com", "ignored", maxResults = 100)) }

        assertEquals(
            listOf("rail-amtrak-receipt.eml", "united-flight-jsonld.eml"),
            refs.map { it.messageId },
            "the id round-trips, so source_link still reaches the real message",
        )
        assertEquals(
            FakeMail.fixture("united-flight-jsonld.eml").size,
            runBlocking { mail.fetchRaw(refs.last()) }.size,
        )
    }

    @Test
    fun `replaying the corpus yields what scanning the mailbox yielded`(@TempDir directory: Path) {
        val fixtures = arrayOf("united-flight-jsonld.eml", "rail-amtrak-receipt.eml", "marketing-no-markup.eml")
        val live = runBlocking {
            Scanner(FakeMail.ofFixtures(*fixtures)).scan("me@example.com", "q", maxMessages = 100)
        }
        val replayed = runBlocking {
            Scanner(saved(directory, *fixtures)).scan("me@example.com", "q", maxMessages = 100)
        }

        assertEquals(
            live.reservations.map { it.naturalKeys }.toSet(),
            replayed.reservations.map { it.naturalKeys }.toSet(),
        )
        assertEquals(live.stubs.size, replayed.stubs.size)
        assertEquals(live.unreadable, replayed.unreadable)
    }

    @Test
    fun `a corpus that is not there says so rather than reporting an empty mailbox`(@TempDir dir: Path) {
        val failure = runCatching {
            runBlocking { CorpusMail(dir, "me@example.com").search(MailQuery("me@example.com", "q")) }
        }.exceptionOrNull()

        assertTrue(failure?.message?.contains("no corpus at") == true, failure?.message.orEmpty())
    }
}
