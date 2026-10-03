package google

import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable data class DriveFile(
    val id: String? = null,
    val name: String? = null,
    val mimeType: String? = null,
    val parents: List<String>? = null,
    val modifiedTime: String? = null,
    val trashed: Boolean? = null,
)

@Serializable data class DriveFileList(val files: List<DriveFile> = emptyList())

/**
 * `drive.file` sees only files this client created, which is exactly the set being looked for —
 * the app creates the folder, the ledger and every uploaded ticket.
 */
interface DriveApi {
    @GET("drive/v3/files")
    suspend fun listFiles(
        @Query("q") query: String,
        @Query("fields") fields: String = "files(id,name,mimeType,parents,modifiedTime)",
        @Query("spaces") spaces: String = "drive",
    ): DriveFileList

    @GET("drive/v3/files/{id}")
    suspend fun getFile(
        @Path("id") fileId: String,
        @Query("fields") fields: String = "id,name,parents,modifiedTime",
    ): DriveFile

    @POST("drive/v3/files")
    suspend fun createFile(
        @Body file: DriveFile,
        @Query("fields") fields: String = "id,name,parents",
    ): DriveFile

    @PATCH("drive/v3/files/{id}")
    suspend fun moveFile(
        @Path("id") fileId: String,
        @Query("addParents") addParents: String,
        @Query("removeParents") removeParents: String,
        @Body body: DriveFile = DriveFile(),
        @Query("fields") fields: String = "id,parents",
    ): DriveFile

    companion object {
        const val BASE_URL = "https://www.googleapis.com/"
        const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
        const val SPREADSHEET_MIME_TYPE = "application/vnd.google-apps.spreadsheet"
    }
}
