package google

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class TestServer : AutoCloseable {
    val server = MockWebServer()
    val sleeps = mutableListOf<Long>()
    private val client = GoogleHttp.client({ "test-token" }, maxAttempts = 4) { sleeps += it }

    fun enqueue(json: String, code: Int = 200) {
        server.enqueue(
            MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json")
                .setBody(json)
        )
    }

    inline fun <reified T> api(): T =
        GoogleHttp.retrofit(server.url("/").toString(), clientForTests()).create(T::class.java)

    fun clientForTests() = client

    override fun close() = server.shutdown()
}
