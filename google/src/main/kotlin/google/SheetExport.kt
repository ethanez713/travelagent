package google

import java.time.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ledger.Ledger
import ledger.PlaceDirectory
import ledger.SheetPage
import ledger.SheetPages

/**
 * Rewrites the app's spreadsheet from the ledger. The sheet is never read back, and one you
 * trashed or deleted is replaced by a new one.
 */
class SheetExport(private val drive: DriveApi, private val sheets: SheetsApi) {

    suspend fun export(
        ledger: Ledger,
        today: LocalDate,
        places: PlaceDirectory,
        onSheetCreated: suspend (String) -> Unit,
    ) {
        val stored = ledger.settings.exportSheetId
        val opened = stored?.let { open(it) }
        val id = stored?.takeIf { opened != null } ?: create().also { onSheetCreated(it) }
        val spreadsheet = opened ?: sheets.get(id)
        val pages = SheetPages.of(ledger, today, places)
        replaceTabs(id, spreadsheet, pages.map { it.title })
        write(id, pages)
    }

    /** Drive is asked first because Sheets goes on opening a file that is in the trash. */
    private suspend fun open(id: String): Spreadsheet? = try {
        if (drive.getFile(id).trashed == true) null else sheets.get(id)
    } catch (failure: GoogleApiException) {
        if (failure.status == 404) null else throw failure
    }

    private suspend fun create(): String {
        val file = drive.createFile(
            DriveFile(name = SPREADSHEET_NAME, mimeType = DriveApi.SPREADSHEET_MIME_TYPE),
        )
        return file.id ?: error("Drive created a spreadsheet without an id")
    }

    private suspend fun replaceTabs(spreadsheetId: String, spreadsheet: Spreadsheet, titles: List<String>) {
        val remaining = spreadsheet.sheets.mapNotNull { sheet ->
            val id = sheet.properties?.sheetId ?: return@mapNotNull null
            Tab(sheet.properties.title, id)
        }.toMutableList()
        val renames = mutableListOf<JsonObject>()
        val adds = mutableListOf<JsonObject>()
        for (title in titles) {
            val exact = remaining.indexOfFirst { it.title == title }
            if (exact >= 0) {
                remaining.removeAt(exact)
                continue
            }
            val folded = remaining.indexOfFirst { it.title?.equals(title, ignoreCase = true) == true }
            if (folded >= 0) renames += rename(remaining.removeAt(folded).id, title)
            else adds += addSheet(title)
        }
        val requests = renames + adds + remaining.map { deleteSheet(it.id) }
        if (requests.isEmpty()) return
        sheets.batchUpdate(spreadsheetId, buildJsonObject { put("requests", JsonArray(requests)) })
    }

    private suspend fun write(spreadsheetId: String, pages: List<SheetPage>) {
        sheets.batchClearValues(spreadsheetId, ClearValuesRequest(pages.map { quoted(it.title) }))
        // RAW stores a leading "=" as text, which is what keeps a name from becoming a formula.
        sheets.batchUpdateValues(
            spreadsheetId,
            BatchUpdateValuesRequest(
                valueInputOption = "RAW",
                data = pages.map { page -> ValueRange("${quoted(page.title)}!A1", page.rows) },
            ),
        )
    }

    private fun quoted(title: String) = "'" + title.replace("'", "''") + "'"

    private fun addSheet(title: String) = buildJsonObject {
        put("addSheet", buildJsonObject {
            put("properties", buildJsonObject { put("title", title) })
        })
    }

    private fun rename(sheetId: Int, title: String) = buildJsonObject {
        put("updateSheetProperties", buildJsonObject {
            put("properties", buildJsonObject {
                put("sheetId", sheetId)
                put("title", title)
            })
            put("fields", "title")
        })
    }

    private fun deleteSheet(sheetId: Int) = buildJsonObject {
        put("deleteSheet", buildJsonObject { put("sheetId", sheetId) })
    }

    private data class Tab(val title: String?, val id: Int)

    private companion object {
        const val SPREADSHEET_NAME = "Trip Ledger"
    }
}
