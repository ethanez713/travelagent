package google

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable data class SheetProperties(
    val sheetId: Int? = null,
    val title: String? = null,
)

@Serializable data class Sheet(val properties: SheetProperties? = null)

@Serializable data class Spreadsheet(val sheets: List<Sheet> = emptyList())

@Serializable data class ValueRange(val range: String, val values: List<List<String>>)

@Serializable data class BatchUpdateValuesRequest(
    val valueInputOption: String,
    val data: List<ValueRange>,
)

@Serializable data class BatchUpdateValuesResponse(val totalUpdatedCells: Int = 0)

@Serializable data class ClearValuesRequest(val ranges: List<String>)

@Serializable data class ClearValuesResponse(val clearedRanges: List<String> = emptyList())

interface SheetsApi {
    @GET("v4/spreadsheets/{id}")
    suspend fun get(
        @Path("id") spreadsheetId: String,
        @Query("fields") fields: String = "sheets.properties(sheetId,title)",
    ): Spreadsheet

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
    }
}
