package google

import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable data class DriveFile(
    val id: String? = null,
    val name: String? = null,
    val mimeType: String? = null,
    val trashed: Boolean? = null,
)

/** The `drive.file` scope reaches only files this app created, which is its one spreadsheet. */
interface DriveApi {
    @GET("drive/v3/files/{id}")
    suspend fun getFile(
        @Path("id") fileId: String,
        @Query("fields") fields: String = "id,trashed",
    ): DriveFile

    @POST("drive/v3/files")
    suspend fun createFile(
        @Body file: DriveFile,
        @Query("fields") fields: String = "id",
    ): DriveFile

    companion object {
        const val BASE_URL = "https://www.googleapis.com/"
        const val SPREADSHEET_MIME_TYPE = "application/vnd.google-apps.spreadsheet"
    }
}
