package google

import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ledger.Ledger
import ledger.PlaceDirectory
import ledger.SheetPages
import ledger.Trip
import okhttp3.mockwebserver.RecordedRequest

class SheetExportTest {
    private val today = LocalDate.parse("2026-10-02")
    private val places = PlaceDirectory(emptyList())

    @Test
    fun `the first export creates a spreadsheet through Drive, clears it, and writes each header raw`() = runBlocking {
        val ledger = ledger("=1+1")
        TestServer().use { server ->
            server.enqueue("""{"id":"newSheet","name":"Trip Ledger"}""")
            server.enqueue(spreadsheet("newSheet", sheet(0, "Sheet1")))
            server.enqueue("{}")
            server.enqueue("""{"clearedRanges":[]}""")
            server.enqueue("""{"totalUpdatedCells":1}""")
            val created = mutableListOf<String>()

            SheetExport(server.api<DriveApi>(), server.api<SheetsApi>())
                .export(ledger, today, places) { created += it }

            val requests = server.requests()
            assertEquals(listOf("newSheet"), created)
            val create = requests.first()
            assertEquals("POST", create.method)
            assertTrue(create.path!!.startsWith("/drive/v3/files"))
            val body = GoogleHttp.json.parseToJsonElement(create.body.readUtf8()).jsonObject
            assertEquals("Trip Ledger", body["name"]!!.jsonPrimitive.content)
            assertEquals("application/vnd.google-apps.spreadsheet", body["mimeType"]!!.jsonPrimitive.content)
            assertEquals(setOf("name", "mimeType"), body.keys)
            assertTrue(requests.none { it.method == "POST" && it.path?.substringBefore('?') == "/v4/spreadsheets" })
            assertTrue(requests.none { it.path?.contains("trigger_onepick") == true })

            val structure = requests[2]
            assertTrue(structure.path!!.substringBefore('?').endsWith(":batchUpdate"))
            val (added, deleted) = tabs(structure)
            assertEquals(listOf("Trips", "=1+1", "Upcoming bookings"), added)
            assertEquals(listOf(0), deleted)
            assertAddsBeforeDeletes(structure)

            assertEquals(listOf("'Trips'", "'=1+1'", "'Upcoming bookings'"), clearRanges(requests[3]))
            val written = writtenRows(requests[4])
            assertEquals("RAW", valueInput(requests[4]))
            assertEquals(listOf("Trip", "Dates", "Checklist done", "Missing"), written.getValue("Trips").first())
            assertEquals(listOf("Item", "Status", "Detail"), written.getValue("=1+1").first())
            assertEquals(listOf("Booking", "When", "Trip"), written.getValue("Upcoming bookings").first())
            assertTrue(written.getValue("Trips").any { it.firstOrNull() == "=1+1" })
            assertTrue(written.values.flatten().flatten().none { it.startsWith("'") })
        }
    }

    @Test
    fun `a deleted spreadsheet is created again instead of failing`() =
        assertReplaced("""{"error":{"code":404,"message":"File not found."}}""", 404)

    @Test
    fun `a spreadsheet in the trash is replaced, though Sheets would still open it`() =
        assertReplaced("""{"id":"gone","trashed":true}""", 200)

    private fun assertReplaced(answer: String, code: Int) = runBlocking {
        val ledger = ledger("Tokyo").let { it.copy(settings = it.settings.copy(exportSheetId = "gone")) }
        TestServer().use { server ->
            server.enqueue(answer, code)
            server.enqueue("""{"id":"fresh"}""")
            server.enqueue(spreadsheet("fresh", sheet(0, "Sheet1")))
            server.enqueue("{}")
            server.enqueue("""{"clearedRanges":[]}""")
            server.enqueue("""{"totalUpdatedCells":1}""")
            val created = mutableListOf<String>()

            SheetExport(server.api<DriveApi>(), server.api<SheetsApi>())
                .export(ledger, today, places) { created += it }

            val requests = server.requests()
            assertEquals(listOf("fresh"), created)
            assertTrue(requests.first().path!!.startsWith("/drive/v3/files/gone"))
            assertEquals("POST", requests[1].method)
            assertTrue(requests[1].path!!.startsWith("/drive/v3/files"))
            assertTrue(requests.drop(2).all { it.path!!.contains("/fresh") || it.path!!.contains("fresh") })
            val written = writtenRows(requests.last())
            assertEquals(listOf("Trip", "Dates", "Checklist done", "Missing"), written.getValue("Trips").first())
            assertEquals(listOf("Item", "Status", "Detail"), written.getValue("Tokyo").first())
            assertEquals(listOf("Booking", "When", "Trip"), written.getValue("Upcoming bookings").first())
            assertEquals("RAW", valueInput(requests.last()))
        }
    }

    @Test
    fun `stale tabs are removed and missing tabs are added before the clear`() = runBlocking {
        val ledger = ledger("Tokyo").let { it.copy(settings = it.settings.copy(exportSheetId = "keep")) }
        TestServer().use { server ->
            server.enqueue("""{"id":"keep","trashed":false}""")
            server.enqueue(spreadsheet("keep", sheet(0, "Sheet1"), sheet(4, "Old trip"), sheet(7, "Trips")))
            server.enqueue("{}")
            server.enqueue("""{"clearedRanges":[]}""")
            server.enqueue("""{"totalUpdatedCells":1}""")
            val created = mutableListOf<String>()

            SheetExport(server.api<DriveApi>(), server.api<SheetsApi>())
                .export(ledger, today, places) { created += it }

            val requests = server.requests()
            assertTrue(created.isEmpty())
            assertTrue(requests.none { it.method == "POST" && it.path!!.startsWith("/drive/v3/files") })
            val structure = requests[2]
            val (added, deleted) = tabs(structure)
            assertEquals(listOf("Tokyo", "Upcoming bookings"), added)
            assertEquals(setOf(0, 4), deleted.toSet())
            assertTrue(7 !in deleted)
            assertAddsBeforeDeletes(structure)
            assertEquals(
                SheetPages.of(ledger, today, places).map { "'${it.title}'" },
                clearRanges(requests[3]),
            )
            val written = writtenRows(requests[4])
            assertEquals(listOf("Trip", "Dates", "Checklist done", "Missing"), written.getValue("Trips").first())
            assertEquals(listOf("Item", "Status", "Detail"), written.getValue("Tokyo").first())
            assertEquals(listOf("Booking", "When", "Trip"), written.getValue("Upcoming bookings").first())
        }
    }

    @Test
    fun `an export onto the same tabs still clears and rewrites them`() = runBlocking {
        val ledger = ledger("Tokyo").let { it.copy(settings = it.settings.copy(exportSheetId = "keep")) }
        TestServer().use { server ->
            server.enqueue("""{"id":"keep","trashed":false}""")
            server.enqueue(spreadsheet("keep", sheet(1, "Upcoming bookings"), sheet(2, "Tokyo"), sheet(3, "Trips")))
            server.enqueue("{}")
            server.enqueue("""{"clearedRanges":[]}""")
            server.enqueue("""{"totalUpdatedCells":1}""")

            SheetExport(server.api<DriveApi>(), server.api<SheetsApi>()).export(ledger, today, places) {}

            val requests = server.requests()
            assertEquals(4, requests.size)
            assertTrue(requests[2].path!!.contains("values:batchClear"))
            assertEquals(listOf("'Trips'", "'Tokyo'", "'Upcoming bookings'"), clearRanges(requests[2]))
            assertEquals("RAW", valueInput(requests[3]))
        }
    }

    private fun ledger(name: String) = Ledger(
        trips = listOf(Trip(name, LocalDate.parse("2026-11-21"), LocalDate.parse("2026-11-29"))),
    )

    private fun spreadsheet(id: String, vararg sheets: String) =
        """{"spreadsheetId":"$id","sheets":[${sheets.joinToString(",")}]}"""

    private fun sheet(id: Int, title: String) = """{"properties":{"sheetId":$id,"title":"$title"}}"""

    private fun TestServer.requests(): List<RecordedRequest> = buildList {
        while (true) add(server.takeRequest(0, TimeUnit.SECONDS) ?: break)
    }

    private fun text(request: RecordedRequest) = request.body.clone().readUtf8()

    private fun tabs(request: RecordedRequest): Pair<List<String>, List<Int>> {
        val requests = GoogleHttp.json.parseToJsonElement(text(request)).jsonObject["requests"]!!.jsonArray
        val added = mutableListOf<String>()
        val deleted = mutableListOf<Int>()
        for (entry in requests) {
            val obj = entry.jsonObject
            obj["addSheet"]?.jsonObject?.get("properties")?.jsonObject?.get("title")?.jsonPrimitive?.content?.let { added += it }
            obj["deleteSheet"]?.jsonObject?.get("sheetId")?.jsonPrimitive?.content?.toInt()?.let { deleted += it }
        }
        return added to deleted
    }

    private fun assertAddsBeforeDeletes(request: RecordedRequest) {
        val requests = GoogleHttp.json.parseToJsonElement(text(request)).jsonObject["requests"]!!.jsonArray
        val kinds = requests.map { entry ->
            val obj = entry.jsonObject
            when {
                "addSheet" in obj -> "add"
                "deleteSheet" in obj -> "delete"
                else -> "other"
            }
        }
        val firstDelete = kinds.indexOf("delete")
        if (firstDelete >= 0) assertTrue(kinds.lastIndexOf("add") < firstDelete)
    }

    private fun clearRanges(request: RecordedRequest): List<String> =
        GoogleHttp.json.parseToJsonElement(text(request)).jsonObject["ranges"]!!.jsonArray
            .map { it.jsonPrimitive.content }

    private fun valueInput(request: RecordedRequest): String =
        GoogleHttp.json.parseToJsonElement(text(request)).jsonObject["valueInputOption"]!!.jsonPrimitive.content

    private fun writtenRows(request: RecordedRequest): Map<String, List<List<String>>> {
        val data = GoogleHttp.json.parseToJsonElement(text(request)).jsonObject["data"]!!.jsonArray
        return data.associate { entry ->
            val obj = entry.jsonObject
            val range = obj["range"]!!.jsonPrimitive.content
            val title = range.substringAfter("'").substringBefore("'!")
            val rows = obj["values"]!!.jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.content } }
            title to rows
        }
    }
}
