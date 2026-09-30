package extract

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.jsoup.nodes.Document

object JsonLd {

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
        allowTrailingComma = true
    }

    /**
     * Malformed blocks are skipped rather than failing the message: one vendor's broken script
     * tag must not cost the reservations another tag in the same email parsed cleanly.
     */
    fun blocksIn(document: Document): List<JsonElement> =
        document.select("script[type=application/ld+json]")
            .map { it.data() }
            .mapNotNull { runCatching { json.parseToJsonElement(it) }.getOrNull() }
}
