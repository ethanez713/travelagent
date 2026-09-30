package google

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ledger.MessageOrigin
import ledger.ParsedReservation
import ledger.ProviderDirectory
import ledger.PlacesTab
import ledger.ProvidersTab
import ledger.Precision
import ledger.Reservation
import ledger.ReservationType
import ledger.ReservationsTab
import ledger.BookingStatus
import ledger.WallTime
import okhttp3.mockwebserver.RecordedRequest
import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerSheetTest {

    private fun ledger(server: TestServer) =
        LedgerSheet(server.api<SheetsApi>(), server.api<DriveApi>())

    private fun flight(number: String) = Reservation.of(
        ParsedReservation(
            type = ReservationType.FLIGHT,
            bookingStatus = BookingStatus.CONFIRMED,
            title = "UA $number",
            carrierCode = "UA",
            serviceNumber = number,
            confirmation = "ABC123",
            start = WallTime(LocalDateTime.parse("2026-11-03T11:20"), Precision.DATETIME),
        ),
        MessageOrigin("me@example.com", "m$number", Instant.parse("2026-09-01T00:00:00Z")),
    )

    private fun RecordedRequest.json(): JsonObject =
        Json.parseToJsonElement(body.readUtf8()).jsonObject

    @Test
    fun `open by id GETs that spreadsheet and never POSTs a new one`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                """{"spreadsheetId":"sheet1","spreadsheetUrl":"https://docs.example/sheet1",
                    "sheets":[{"properties":{"sheetId":0,"title":"Trips"}},
                              {"properties":{"sheetId":1,"title":"Reservations"},
                               "conditionalFormats":[{"ranges":[]}]},
                              {"properties":{"sheetId":2,"title":"Providers"}},
                              {"properties":{"sheetId":3,"title":"Places"}}]}""",
            )
            server.enqueue("""{"id":"sheet1","parents":["folder1"]}""")

            val handle = ledger(server).open("sheet1")

            assertEquals("sheet1", handle.spreadsheetId)
            assertEquals("folder1", handle.folderId)
            assertFalse(handle.created)
            val sheetGet = server.server.takeRequest()
            val fileGet = server.server.takeRequest()
            assertEquals("GET", sheetGet.method)
            assertTrue(sheetGet.path!!.startsWith("/v4/spreadsheets/sheet1"), sheetGet.path)
            assertFalse(sheetGet.path!!.contains(":batch"), sheetGet.path)
            assertEquals("GET", fileGet.method)
            assertTrue(fileGet.path!!.startsWith("/drive/v3/files/sheet1"), fileGet.path)
            assertEquals(2, server.server.requestCount)
        }
    }

    @Test
    fun `an existing ledger is opened rather than duplicated`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"files":[{"id":"folder1","name":"Trip Ledger"}]}""")
            server.enqueue("""{"files":[{"id":"sheet1","name":"Ledger"}]}""")
            server.enqueue("""{"spreadsheetId":"sheet1","spreadsheetUrl":"https://docs.example/sheet1",
                "sheets":[{"properties":{"sheetId":0,"title":"Trips"}},
                          {"properties":{"sheetId":1,"title":"Reservations"},
                           "conditionalFormats":[{"ranges":[]}]},
                          {"properties":{"sheetId":2,"title":"Providers"}},
                          {"properties":{"sheetId":3,"title":"Places"}}]}""")

            val handle = ledger(server).openOrCreate()

            assertEquals("sheet1", handle.spreadsheetId)
            assertEquals("folder1", handle.folderId)
            assertFalse(handle.created)
            assertEquals(3, server.server.requestCount, "an up-to-date ledger is read and left alone")
        }
    }

    @Test
    fun `creating a ledger formats the date columns as plain text before any value is written`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"files":[]}""")
            server.enqueue("""{"id":"folder1","name":"Trip Ledger"}""")
            server.enqueue("""{"files":[]}""")
            server.enqueue("""{"spreadsheetId":"sheet1","spreadsheetUrl":"https://docs.example/sheet1",
                "sheets":[{"properties":{"sheetId":0,"title":"Trips"}},
                          {"properties":{"sheetId":1,"title":"Reservations"}},
                          {"properties":{"sheetId":2,"title":"Providers"}},
                          {"properties":{"sheetId":3,"title":"Places"}}]}""")
            server.enqueue("""{}""")
            server.enqueue("""{"totalUpdatedCells":28}""")
            server.enqueue("""{"id":"sheet1","parents":["root"]}""")
            server.enqueue("""{"id":"sheet1","parents":["folder1"]}""")

            val handle = ledger(server).openOrCreate()
            assertTrue(handle.created)

            repeat(4) { server.server.takeRequest() }
            val formatting = server.server.takeRequest().json()["requests"]!!.jsonArray
            val headerWrite = server.server.takeRequest().json()

            val textColumns = formatting.mapNotNull { request ->
                request.jsonObject["repeatCell"]?.jsonObject
                    ?.takeIf { it["fields"]?.jsonPrimitive?.content == "userEnteredFormat.numberFormat" }
            }
            assertEquals(
                ReservationsTab.plainTextColumns.size + PlacesTab.plainTextColumns.size + 2,
                textColumns.size,
                "every date-shaped column must be TEXT before the first write",
            )
            assertEquals("RAW", headerWrite["valueInputOption"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun `the ledger is moved out of My Drive into its own folder`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"files":[]}""")
            server.enqueue("""{"id":"folder1"}""")
            server.enqueue("""{"files":[]}""")
            server.enqueue("""{"spreadsheetId":"sheet1","sheets":[
                {"properties":{"sheetId":0,"title":"Trips"}},
                {"properties":{"sheetId":1,"title":"Reservations"}},
                {"properties":{"sheetId":2,"title":"Providers"}},
                {"properties":{"sheetId":3,"title":"Places"}}]}""")
            server.enqueue("""{}""")
            server.enqueue("""{"totalUpdatedCells":28}""")
            server.enqueue("""{"id":"sheet1","parents":["root"]}""")
            server.enqueue("""{"id":"sheet1","parents":["folder1"]}""")

            ledger(server).openOrCreate()

            repeat(7) { server.server.takeRequest() }
            val move = server.server.takeRequest()
            assertTrue(move.path!!.contains("addParents=folder1"), move.path!!)
            assertTrue(move.path!!.contains("removeParents=root"), move.path!!)
        }
    }

    @Test
    fun `untriaged rows are shaded by confidence, as one rule set rather than per row`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"files":[]}""")
            server.enqueue("""{"id":"folder1","name":"Trip Ledger"}""")
            server.enqueue("""{"files":[]}""")
            server.enqueue("""{"spreadsheetId":"sheet1","spreadsheetUrl":"https://docs.example/sheet1",
                "sheets":[{"properties":{"sheetId":0,"title":"Trips"}},
                          {"properties":{"sheetId":1,"title":"Reservations"}},
                          {"properties":{"sheetId":2,"title":"Providers"}},
                          {"properties":{"sheetId":3,"title":"Places"}}]}""")
            server.enqueue("""{}""")
            server.enqueue("""{"totalUpdatedCells":28}""")
            server.enqueue("""{"id":"sheet1","parents":["root"]}""")
            server.enqueue("""{"id":"sheet1","parents":["folder1"]}""")

            ledger(server).openOrCreate()

            repeat(4) { server.server.takeRequest() }
            val rules = server.server.takeRequest().json()["requests"]!!.jsonArray
                .mapNotNull { it.jsonObject["addConditionalFormatRule"]?.jsonObject }

            assertEquals(3, rules.size, "one rule per parse_confidence worth shading")

            val formulas = rules.map { rule ->
                rule["rule"]!!.jsonObject["booleanRule"]!!.jsonObject["condition"]!!
                    .jsonObject["values"]!!.jsonArray.single()
                    .jsonObject["userEnteredValue"]!!.jsonPrimitive.content
            }
            val triage = "$" + A1.column(ReservationsTab.headers.indexOf(ReservationsTab.TRIAGE_STATE)) + "2"
            val confidence = "$" + A1.column(ReservationsTab.headers.indexOf(ReservationsTab.PARSE_CONFIDENCE)) + "2"
            assertEquals(
                listOf("confirmed", "review", "unparsed").map {
                    """=AND($triage="untriaged",$confidence="$it")"""
                },
                formulas,
                "a row you have ruled on stops being shaded, whatever it was parsed from",
            )

            rules.forEach { rule ->
                val range = rule["rule"]!!.jsonObject["ranges"]!!.jsonArray.single().jsonObject
                assertEquals(1, range["startRowIndex"]!!.jsonPrimitive.content.toInt(), "never the header")
                assertFalse("endRowIndex" in range, "a rule set once has to cover rows not written yet")
            }
        }
    }

    @Test
    fun `a ledger created before the reference tabs existed gains them on open`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"files":[{"id":"folder1","name":"Trip Ledger"}]}""")
            server.enqueue("""{"files":[{"id":"sheet1","name":"Ledger"}]}""")
            server.enqueue("""{"spreadsheetId":"sheet1","spreadsheetUrl":"https://docs.example/sheet1",
                "sheets":[{"properties":{"sheetId":0,"title":"Trips"}},
                          {"properties":{"sheetId":1,"title":"Reservations"}}]}""")
            server.enqueue("""{}""")
            server.enqueue("""{"spreadsheetId":"sheet1","sheets":[
                {"properties":{"sheetId":0,"title":"Trips"}},
                {"properties":{"sheetId":1,"title":"Reservations"}},
                {"properties":{"sheetId":9,"title":"Providers"}},
                {"properties":{"sheetId":10,"title":"Places"}}]}""")
            server.enqueue("""{}""")
            server.enqueue("""{"totalUpdatedCells":55}""")
            server.enqueue("""{}""")

            ledger(server).openOrCreate()

            repeat(3) { server.server.takeRequest() }
            val added = server.server.takeRequest().json()["requests"]!!.jsonArray
            assertEquals(
                listOf("Providers", "Places"),
                added.map {
                    it.jsonObject["addSheet"]!!.jsonObject["properties"]!!
                        .jsonObject["title"]!!.jsonPrimitive.content
                },
            )

            repeat(2) { server.server.takeRequest() }
            val written = server.server.takeRequest().json()["data"]!!.jsonArray
            val seed = written.first().jsonObject["values"]!!.jsonArray
            assertEquals(ProvidersTab.headers, (seed[0] as JsonArray).map { it.jsonPrimitive.content })
            assertEquals(ProviderDirectory.BUILT_IN.size + 1, seed.size)
            assertEquals(
                1,
                written.last().jsonObject["values"]!!.jsonArray.size,
                "Places ships its 9,000 airports as an asset, so the tab starts as headers alone",
            )

            val shading = server.server.takeRequest().json()["requests"]!!.jsonArray
            assertEquals(
                3,
                shading.count { "addConditionalFormatRule" in it.jsonObject },
                "shading that only ever reached new ledgers would never reach the one there is",
            )
        }
    }

    @Test
    fun `shading already on the tab is left alone rather than stacked again`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"files":[{"id":"folder1","name":"Trip Ledger"}]}""")
            server.enqueue("""{"files":[{"id":"sheet1","name":"Ledger"}]}""")
            server.enqueue("""{"spreadsheetId":"sheet1","sheets":[
                {"properties":{"sheetId":0,"title":"Trips"}},
                {"properties":{"sheetId":1,"title":"Reservations"},"conditionalFormats":[{"ranges":[]}]},
                {"properties":{"sheetId":2,"title":"Providers"}},
                {"properties":{"sheetId":3,"title":"Places"}}]}""")

            ledger(server).openOrCreate()

            assertEquals(3, server.server.requestCount, "a rule you deleted on purpose stays deleted")
        }
    }

    @Test
    fun `a shrinking reservation set blanks the rows it no longer fills`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"totalUpdatedCells":46}""")
            val handle = LedgerHandle("sheet1", "url", "folder1", created = false)

            ledger(server).writeReservations(handle, listOf(flight("881")), previousRowCount = 3)

            val written = server.server.takeRequest().json()
            val rows = written["data"]!!.jsonArray.single().jsonObject["values"]!!.jsonArray
            assertEquals(4, rows.size, "header row, the reservation, and two blanked tail rows")
            assertEquals(ReservationsTab.headers, (rows[0] as JsonArray).map { it.jsonPrimitive.content })
            assertEquals("UA 881", (rows[1] as JsonArray)[ReservationsTab.headers.indexOf("title")].jsonPrimitive.content)
            assertTrue((rows[3] as JsonArray).all { it.jsonPrimitive.content.isEmpty() })
        }
    }

    @Test
    fun `values are written RAW so Sheets stores exactly what is sent`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"totalUpdatedCells":23}""")
            val handle = LedgerHandle("sheet1", "url", "folder1", created = false)

            ledger(server).writeReservations(handle, listOf(flight("881")), previousRowCount = 0)

            val written = server.server.takeRequest().json()
            assertEquals("RAW", written["valueInputOption"]!!.jsonPrimitive.content)
            val lastColumn = A1.column(ReservationsTab.headers.size - 1)
            assertEquals(
                "Reservations!A1:${lastColumn}2",
                written["data"]!!.jsonArray.single().jsonObject["range"]!!.jsonPrimitive.content,
            )
        }
    }

    @Test
    fun `a checkbox comes back as a boolean and still reads as TRUE`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                """{"valueRanges":[{"range":"Trips!A1:E","values":[
                    ["name","start_date","end_date","travel_handled","notes"],
                    ["2026-11 Tokyo","2026-11-03","2026-11-14",true,""]]}]}"""
            )
            val handle = LedgerHandle("sheet1", "url", "folder1", created = false)

            val trips = ledger(server).readTrips(handle)

            assertEquals(1, trips.size)
            assertTrue(trips.single().travelHandled)
        }
    }
}
