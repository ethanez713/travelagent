package scan

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class RescanTest {

    @Test
    fun `a rescan reads the named messages and ignores what an earlier scan ingested`(
        @TempDir directory: Path,
    ) {
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        val processed = ProcessedMessages(directory.resolve("processed.txt"))
        processed.record(listOf(ProcessedMessages.key("me@example.com", "united-flight-jsonld.eml")))

        val summary = runBlocking {
            Scanner(mail, processed = processed)
                .rescan("me@example.com", listOf("united-flight-jsonld.eml"), maxMessages = 100)
        }

        assertEquals(2, summary.reservations.size, "a rescan re-reads by id, not by what is unseen")
        assertEquals(0, summary.alreadySeen)
    }
}
