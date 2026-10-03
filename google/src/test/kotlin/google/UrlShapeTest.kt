package google

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Google's REST surface uses custom-method URLs like `…/values:batchGet`. The colon is legal in
 * a path segment but is exactly the character an HTTP client is liable to percent-encode, and a
 * `%3A` here is a 404 that only appears against the live API.
 */
class UrlShapeTest {

    @Test
    fun `custom-method colons survive into the request line`() = runBlocking {
        TestServer().use { server ->
            val sheets = server.api<SheetsApi>()

            server.enqueue("""{"valueRanges":[]}""")
            sheets.batchGetValues("sheet1", listOf("Trips!A1:E", "Reservations!A1:W"))
            val read = server.server.takeRequest().path!!
            assertEquals(
                "/v4/spreadsheets/sheet1/values:batchGet" +
                    "?ranges=Trips%21A1%3AE&ranges=Reservations%21A1%3AW" +
                    "&valueRenderOption=UNFORMATTED_VALUE&dateTimeRenderOption=FORMATTED_STRING",
                read,
            )

            server.enqueue("""{}""")
            sheets.batchUpdate("sheet1", buildJsonObject { })
            assertEquals("/v4/spreadsheets/sheet1:batchUpdate", server.server.takeRequest().path)

            server.enqueue("""{"totalUpdatedCells":0}""")
            sheets.batchUpdateValues("sheet1", BatchUpdateValuesRequest("RAW", emptyList()))
            assertEquals("/v4/spreadsheets/sheet1/values:batchUpdate", server.server.takeRequest().path)
        }
    }

    @Test
    fun `Gmail and Drive paths sit under their own hosts' prefixes`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"emailAddress":"me@example.com"}""")
            server.api<GmailApi>().profile()
            assertEquals("/gmail/v1/users/me/profile", server.server.takeRequest().path)

            server.enqueue("""{"files":[]}""")
            server.api<DriveApi>().listFiles("name = 'Ledger'")
            val drive = server.server.takeRequest().path!!
            assertEquals("/drive/v3/files", drive.substringBefore('?'))
        }
    }

    @Test
    fun `historyTypes is repeated rather than comma-joined`() = runBlocking {
        TestServer().use { server ->
            server.enqueue("""{"historyId":"2"}""")
            server.api<GmailApi>().listHistory(startHistoryId = "1")

            val path = server.server.takeRequest().path!!
            val types = path.substringAfter('?').split('&').filter { it.startsWith("historyTypes=") }
            assertEquals(listOf("historyTypes=messageAdded", "historyTypes=labelAdded"), types)
            assertFalse(path.contains(","), path)
            assertFalse(path.contains("%2C"), path)
        }
    }
}
