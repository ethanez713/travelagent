package google

/**
 * The three endpoints behind one bearer token. Callers supply the token and never see Retrofit,
 * which is what keeps the transport swappable without touching a command.
 */
class GoogleApis(tokens: AccessTokens) {

    private val client = GoogleHttp.client(tokens)

    val gmail: GmailApi = create(GmailApi.BASE_URL)
    val sheets: SheetsApi = create(SheetsApi.BASE_URL)
    val drive: DriveApi = create(DriveApi.BASE_URL)

    private inline fun <reified T> create(baseUrl: String): T =
        GoogleHttp.retrofit(baseUrl, client).create(T::class.java)
}
