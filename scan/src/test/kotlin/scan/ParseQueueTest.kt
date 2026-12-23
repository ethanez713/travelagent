package scan

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParseQueueTest {

    private fun scan(mail: FakeMail, queue: ParseQueue?) = runBlocking {
        Scanner(mail, queue = queue).scan("me@x.test", "q", maxMessages = 10)
    }

    @Test
    fun `a vendor whose format changed is reported and its message kept`(@TempDir dir: Path) {
        val queue = ParseQueue(dir)
        val summary = scan(FakeMail.ofFixtures("rail-amtrak-format-changed.eml"), queue)

        assertEquals(listOf("Amtrak"), summary.brokenDetectors)
        assertEquals(1, saved(dir))
    }

    @Test
    fun `a vendor with no rule is not a failure, because nothing recognised it`(@TempDir dir: Path) {
        val queue = ParseQueue(dir)
        val summary = scan(FakeMail.ofFixtures("marketing-no-markup.eml"), queue)

        assertTrue(summary.brokenDetectors.isEmpty(), "no rule claimed it, so nothing is broken")
        assertEquals(0, saved(dir))
    }

    @Test
    fun `a message that parses cleanly is never queued`(@TempDir dir: Path) {
        val queue = ParseQueue(dir)
        val summary = scan(FakeMail.ofFixtures("rail-amtrak-receipt.eml"), queue)

        assertTrue(summary.brokenDetectors.isEmpty())
        assertEquals(0, saved(dir))
        assertEquals(2, summary.reservations.size)
    }

    @Test
    fun `the same broken message is stored once, not once per scan`(@TempDir dir: Path) {
        val queue = ParseQueue(dir)
        repeat(3) { scan(FakeMail.ofFixtures("rail-amtrak-format-changed.eml"), queue) }
        assertEquals(1, saved(dir))
    }

    private fun saved(dir: Path) = Files.walk(dir).use { paths -> paths.filter { it.toString().endsWith(".eml") }.count().toInt() }
}
