package google

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable data class GridProperties(
    val rowCount: Int? = null,
    val columnCount: Int? = null,
    val frozenRowCount: Int? = null,
    val frozenColumnCount: Int? = null,
)

@Serializable data class SheetProperties(
    val sheetId: Int? = null,
    val title: String? = null,
    val index: Int? = null,
    val gridProperties: GridProperties? = null,
)

@Serializable data class Sheet(
    val properties: SheetProperties? = null,
    /** Read only to tell "none set" from "already set"; the rules themselves are never parsed. */
    val conditionalFormats: List<JsonObject> = emptyList(),
)

@Serializable data class SpreadsheetProperties(val title: String? = null)

@Serializable data class Spreadsheet(
    val spreadsheetId: String? = null,
    val spreadsheetUrl: String? = null,
    val properties: SpreadsheetProperties? = null,
    val sheets: List<Sheet> = emptyList(),
) {
    fun sheetId(title: String): Int? =
        sheets.firstNotNullOfOrNull { it.properties?.takeIf { p -> p.title == title }?.sheetId }

    fun hasConditionalFormats(title: String): Boolean =
        sheets.any { it.properties?.title == title && it.conditionalFormats.isNotEmpty() }
}

/**
 * Cell values come back typed — a checkbox as a JSON boolean, a number as a number — so they are
 * read as primitives and flattened to text rather than declared `List<List<String>>`, which
 * would fail deserialization on the first checkbox.
 */
@Serializable data class ValueRange(
    val range: String? = null,
    val majorDimension: String = "ROWS",
    val values: List<List<JsonPrimitive>> = emptyList(),
) {
    val rows: List<List<String>> get() = values.map { row -> row.map { it.content } }

    companion object {
        fun of(range: String, rows: List<List<String>>) =
            ValueRange(range = range, values = rows.map { row -> row.map(::JsonPrimitive) })
    }
}

@Serializable data class BatchGetValuesResponse(val valueRanges: List<ValueRange> = emptyList())

@Serializable data class BatchUpdateValuesRequest(
    val valueInputOption: String,
    val data: List<ValueRange>,
)

@Serializable data class BatchUpdateValuesResponse(val totalUpdatedCells: Int = 0)

@Serializable data class ClearValuesRequest(val ranges: List<String>)

@Serializable data class ClearValuesResponse(val clearedRanges: List<String> = emptyList())

interface SheetsApi {
    @POST("v4/spreadsheets")
    suspend fun create(@Body spreadsheet: Spreadsheet): Spreadsheet

    @GET("v4/spreadsheets/{id}")
    suspend fun get(
        @Path("id") spreadsheetId: String,
        @Query("fields") fields: String =
            "spreadsheetId,spreadsheetUrl,properties.title,sheets.properties,sheets.conditionalFormats",
    ): Spreadsheet

    @GET("v4/spreadsheets/{id}/values:batchGet")
    suspend fun batchGetValues(
        @Path("id") spreadsheetId: String,
        @Query("ranges") ranges: List<String>,
        @Query("valueRenderOption") valueRenderOption: String = "UNFORMATTED_VALUE",
        @Query("dateTimeRenderOption") dateTimeRenderOption: String = "FORMATTED_STRING",
    ): BatchGetValuesResponse

    @POST("v4/spreadsheets/{id}/values:batchUpdate")
    suspend fun batchUpdateValues(
        @Path("id") spreadsheetId: String,
        @Body request: BatchUpdateValuesRequest,
    ): BatchUpdateValuesResponse

    @POST("v4/spreadsheets/{id}/values:batchClear")
    suspend fun batchClearValues(
        @Path("id") spreadsheetId: String,
        @Body request: ClearValuesRequest,
    ): ClearValuesResponse

    /** Structural and formatting requests, whose bodies are too varied to be worth modelling. */
    @POST("v4/spreadsheets/{id}:batchUpdate")
    suspend fun batchUpdate(
        @Path("id") spreadsheetId: String,
        @Body request: JsonObject,
    ): JsonObject

    companion object {
        const val BASE_URL = "https://sheets.googleapis.com/"
        const val RAW = "valueInputOption is RAW so Sheets stores exactly what is sent"
    }
}
