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

    /** Some templates wrap the block in a comment or CDATA to hide it from old clients. */
    private val WRAPPING = Regex("""^\s*(?:<!--|<!\[CDATA\[)|(?:-->|]]>)\s*$""")
    private val NAMES_A_RESERVATION = Regex(""""\w*Reservation"""")

    /**
     * Malformed blocks are skipped rather than failing the message: one vendor's broken script
     * tag must not cost the reservations another tag in the same email parsed cleanly.
     */
    fun blocksIn(document: Document): List<JsonElement> = scriptsIn(document).mapNotNull(::parse)

    /** A block that names a reservation type and is not JSON, such as one a gateway cut short. */
    fun hasUnreadableReservation(document: Document): Boolean =
        scriptsIn(document).any { NAMES_A_RESERVATION.containsMatchIn(it) && parse(it) == null }

    private fun scriptsIn(document: Document): List<String> =
        document.select("script[type^=application/ld+json]").map { WRAPPING.replace(it.data(), "") }

    private fun parse(block: String): JsonElement? = runCatching { json.parseToJsonElement(block) }.getOrNull()
}
