package scan

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScanLogTest {

    private fun scanInto(directory: Path, vararg fixtures: String): List<String> {
        val path = directory.resolve("scan-log.jsonl")
        runBlocking {
            Scanner(FakeMail.ofFixtures(*fixtures), log = ScanLog(path))
                .scan("me@example.com", "q", maxMessages = 100)
        }
        return path.readLines()
    }

    @Test
    fun `one line is written per message, whatever the outcome`(@TempDir directory: Path) {
        val lines = scanInto(directory, "united-flight-jsonld.eml", "marketing-no-markup.eml")
        assertEquals(2, lines.size)

        val outcomes = lines.map { Json.parseToJsonElement(it).jsonObject["outcome"]!!.jsonPrimitive.content }
        assertEquals(setOf("parsed", "unreadable"), outcomes.toSet())
    }

    @Test
    fun `a parsed line carries the shape that ranks the next L5 rule`(@TempDir directory: Path) {
        val line = scanInto(directory, "marriott-lodging-microdata.eml").single()
        val event = Json.parseToJsonElement(line).jsonObject

        assertEquals("e.marriott.com", event["senderDomain"]!!.jsonPrimitive.content)
        assertEquals("L1", event["layer"]!!.jsonPrimitive.content)
        assertEquals("lodging", event["types"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("confirmed", event["confidence"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun `attachment media types are recorded, so a rescuable message is distinguishable`(@TempDir directory: Path) {
        val line = scanInto(directory, "flight-with-pdf-attachment.eml").single()
        val event = Json.parseToJsonElement(line).jsonObject

        assertEquals(
            listOf("application/pdf", "application/vnd.apple.pkpass"),
            event["attachmentTypes"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `no subject, confirmation or address reaches the log`(@TempDir directory: Path) {
        val line = scanInto(directory, "united-flight-jsonld.eml").single()
        assertFalse(line.contains("ABC123"), line)
        assertFalse(line.contains("itinerary confirmation"), line)
        assertFalse(line.contains("Jane"), line)
    }

    @Test
    fun `a fetch failure is logged as failed rather than vanishing`(@TempDir directory: Path) {
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml")
        mail.failing += "united-flight-jsonld.eml"
        val path = directory.resolve("scan-log.jsonl")
        runBlocking {
            Scanner(mail, log = ScanLog(path)).scan("me@example.com", "q", 10)
        }

        val event = Json.parseToJsonElement(path.readLines().single()).jsonObject
        assertEquals("failed", event["outcome"]!!.jsonPrimitive.content)
        assertEquals("IOException", event["error"]!!.jsonPrimitive.content)
    }

    @Test
    fun `the log rotates rather than growing without bound`(@TempDir directory: Path) {
        val path = directory.resolve("scan-log.jsonl")
        val log = ScanLog(path, maxBytes = 200)
        repeat(20) { log.record(ScanEvent.now("me@example.com", "m$it", "vendor.example", ScanEvent.PARSED)) }

        assertTrue(Files.exists(path.resolveSibling("scan-log.jsonl.1")))
        assertTrue(Files.size(path) <= 400)
    }
}
