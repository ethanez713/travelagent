package scan

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RawCorpusTest {

    @Test
    fun `a scan writes the bytes it fetched, so the next test needs no network`(@TempDir dir: Path) {
        val corpus = RawCorpus(dir)
        val summary = runBlocking {
            Scanner(FakeMail.ofFixtures("united-flight-jsonld.eml", "marketing-no-markup.eml"), corpus = corpus)
                .scan("me@example.com", "q", maxMessages = 100)
        }

        assertEquals(2, corpus.written)
        assertEquals(summary.fetched, corpus.written, "every message fetched is a message saved")

        val saved = dir.resolve("me_example_com").resolve("united-flight-jsonld.eml.eml")
        assertTrue(Files.exists(saved))
        assertEquals(
            FakeMail.fixture("united-flight-jsonld.eml").size,
            Files.readAllBytes(saved).size,
            "raw MIME, byte for byte — a re-encoded copy is a different test subject",
        )
    }

    @Test
    fun `whole emails land with owner-only permissions`(@TempDir dir: Path) {
        val corpus = RawCorpus(dir)
        corpus.save("me@example.com", "m1", "raw".toByteArray())

        val folder = dir.resolve("me_example_com")
        assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(folder))
        assertEquals(
            PosixFilePermissions.fromString("rw-------"),
            Files.getPosixFilePermissions(folder.resolve("m1.eml")),
        )
    }
}
