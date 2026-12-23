package extract

import org.apache.james.mime4j.dom.BinaryBody
import org.apache.james.mime4j.dom.Entity
import org.apache.james.mime4j.dom.Message
import org.apache.james.mime4j.dom.Multipart
import org.apache.james.mime4j.dom.TextBody
import org.apache.james.mime4j.message.DefaultMessageBuilder
import org.apache.james.mime4j.stream.MimeConfig
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A message flattened into the parts an extractor actually looks at. */
data class MimeDocument(
    val subject: String?,
    val from: String?,
    /** With the sender's own offset, because prose dates in the message are in that zone. */
    val sentAt: OffsetDateTime?,
    val htmlParts: List<String>,
    val textParts: List<String>,
    /** `text/calendar` bodies and `.ics` attachments, decoded — the input to L2. */
    val calendarParts: List<String>,
    /** Media types only: no layer reads an attachment, and one PDF can be megabytes. */
    val attachmentTypes: List<String>,
    /** Whole messages carried as `message/rfc822` parts — what a forward attaches. */
    val embedded: List<MimeDocument> = emptyList(),
) {
    val date: Instant? get() = sentAt?.toInstant()

    internal val htmlDocuments: List<Document> by lazy { htmlParts.map { Jsoup.parse(it) } }

    private val htmlTexts: List<String> by lazy { htmlDocuments.map(::linearise) }

    private val readableText: String by lazy {
        val body = textParts.firstOrNull { it.isNotBlank() } ?: htmlTexts.firstOrNull().orEmpty()
        normaliseSpaces(body).replace("\r\n", "\n").lines().joinToString("\n") { it.trim() }
            .replace(BLANK_LINES, "\n\n")
    }

    /**
     * The message linearised to text, preferring what the sender wrote as plain text and
     * falling back to the HTML with its tags turned into line breaks. Vendor rules read this,
     * so block boundaries have to survive: an Amtrak itinerary and a Southwest one are both a
     * sequence of short lines whose order is the only thing relating a value to its label.
     */
    fun plainText(): String = readableText

    /** This message and every one attached to it, at any depth. */
    fun messages(): List<MimeDocument> = listOf(this) + embedded.flatMap { it.messages() }

    /** The same message read from its HTML alone, or null when that is no second reading. */
    internal fun htmlOnly(): MimeDocument? =
        if (htmlParts.isEmpty() || textParts.all(String::isBlank)) null else copy(textParts = emptyList())

    private fun linearise(html: Document): String {
        val out = StringBuilder()
        NodeTraversor.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                when (node) {
                    is TextNode -> out.append(node.wholeText)
                    is Element -> out.append(if (node.normalName() == "br") '\n' else ' ')
                }
            }

            override fun tail(node: Node, depth: Int) {
                if (node is Element) out.append(if (node.normalName() in BLOCKS) '\n' else ' ')
            }
        }, html)
        // Vendor patterns are written with a hyphen, whichever dash the template uses.
        return out.toString().replace('–', '-').replace('—', '-')
    }

    /**
     * HTML mail is full of non-breaking and zero-width spaces, and they are above U+0020 so
     * `trim()` leaves them in place. A line that reads as `5286` then fails `^\\d+$` is the
     * result, and it fails invisibly — every vendor rule would meet this eventually.
     */
    private fun normaliseSpaces(text: String) = text
        .replace('\u00a0', ' ').replace('\u2007', ' ').replace('\u202f', ' ')
        .replace(ZERO_WIDTH, "")
        .replace(SPACE_RUN, " ")

    /** Body text the candidate scorer reads. Bounded, because the signals are all near the top. */
    fun searchableText(limit: Int = 20_000): String =
        (textParts + calendarParts + htmlTexts.map { it.replace(WHITESPACE, " ") })
            .joinToString("\n").take(limit)

    /**
     * Whether a schema.org node declaring a reservation *type* is actually present.
     *
     * Testing for the word "Reservation" beside some markup is not the same thing and was
     * wrong in both directions: a hotel's "use digital checkout for your reservation" carries
     * `PromotionCard` and `DiscountOffer` and nothing bookable, and it read as markup this
     * extractor had failed on.
     */
    fun looksMarkedUp(): Boolean = StructuredMarkup.hasReservationNodes(this)

    val senderDomain: String? get() = from?.substringAfterLast('@', "")?.trim('>', ' ')?.lowercase()
        ?.takeIf { it.isNotEmpty() }

    companion object {
        private val BLOCKS = setOf("p", "div", "td", "tr", "table", "li", "h1", "h2", "h3", "h4", "h5", "h6")
        private val ZERO_WIDTH = Regex("[\\u200B-\\u200D\\uFEFF\\u2060]")
        private val SPACE_RUN = Regex("[ \\t]{2,}")
        private val WHITESPACE = Regex("\\s+")
        private val BLANK_LINES = Regex("\n{3,}")

        /**
         * The message as everything downstream should see it: **a forward is unwrapped here**,
         * so `from`, `subject` and `sentAt` are the original vendor's and not the forwarder's.
         * Doing it at the boundary is what keeps it from having to be remembered at each of the
         * sender-keyed mechanisms it would otherwise break.
         *
         * Parsing is permissive on purpose: real bulk mail from booking systems violates the
         * MIME grammar routinely, and a strict parser turns a recoverable message into nothing.
         */
        fun parse(raw: ByteArray): MimeDocument {
            val builder = DefaultMessageBuilder().apply { setMimeEntityConfig(MimeConfig.PERMISSIVE) }
            return of(ByteArrayInputStream(raw).use(builder::parseMessage))
        }

        private fun of(message: Message): MimeDocument {
            val parts = Parts().apply { collect(message) }
            return Forwarded.unwrap(
                MimeDocument(
                    subject = message.subject,
                    from = message.from?.firstOrNull()?.address,
                    sentAt = sentAt(message),
                    htmlParts = parts.html,
                    textParts = parts.text,
                    calendarParts = parts.calendars,
                    attachmentTypes = parts.attachmentTypes,
                    embedded = parts.embedded,
                )
            )
        }

        /** mime4j reads more date shapes than the formatter does, but drops the offset. */
        private fun sentAt(message: Message): OffsetDateTime? {
            val header = message.header?.getField("Date")?.body?.substringBefore('(')?.trim().orEmpty()
            return runCatching { OffsetDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
                ?: message.date?.toInstant()?.atOffset(ZoneOffset.UTC)
        }
    }

    private class Parts {
        val html = mutableListOf<String>()
        val text = mutableListOf<String>()
        val calendars = mutableListOf<String>()
        val attachmentTypes = mutableListOf<String>()
        val embedded = mutableListOf<MimeDocument>()

        fun collect(entity: Entity) {
            when (val body = entity.body) {
                // Before `Multipart`, because a `message/rfc822` body is a whole Message and
                // flattening its parts into this one loses the sender every rule keys on.
                is Message -> embedded += of(body)
                is Multipart -> body.bodyParts.forEach(::collect)
                is TextBody -> {
                    val attached = entity.dispositionType.equals("attachment", ignoreCase = true)
                    when {
                        isCalendar(entity) -> calendars += decode(entity, body)
                        attached -> attachmentTypes += entity.mimeType.lowercase()
                        entity.mimeType.equals("text/html", ignoreCase = true) -> html += decode(entity, body)
                        entity.mimeType.equals("text/plain", ignoreCase = true) -> text += decode(entity, body)
                    }
                }
                is BinaryBody -> {
                    attachmentTypes += entity.mimeType.lowercase()
                    if (isCalendar(entity)) {
                        calendars += body.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
                    }
                }
            }
        }

        /** mime4j reports `us-ascii` for a part that declares nothing, which bulk mail often does. */
        private fun decode(entity: Entity, body: TextBody): String {
            val declared = entity.charset
            if (declared != null && !declared.equals("us-ascii", ignoreCase = true)) {
                return body.reader.use { it.readText() }
            }
            val bytes = body.inputStream.use { it.readBytes() }
            return try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            } catch (notUtf8: CharacterCodingException) {
                bytes.toString(WINDOWS_1252)
            }
        }

        /**
         * Senders label an .ics as text/calendar, application/ics or octet-stream with only the
         * filename to go on, so all three routes are taken.
         */
        private fun isCalendar(entity: Entity): Boolean =
            entity.mimeType?.lowercase() in CALENDAR_TYPES ||
                entity.filename?.endsWith(".ics", ignoreCase = true) == true

        private companion object {
            val CALENDAR_TYPES = setOf("text/calendar", "application/ics", "application/calendar")
            val WINDOWS_1252: Charset = Charset.forName("windows-1252")
        }
    }
}

private val CANCELLATION = Regex(
    """\bcancell?ed\b|(?<!free )\bcancellation\b(?!\s+(?:policy|policies|protection|insurance|fees?|options?))""",
    RegexOption.IGNORE_CASE,
)

internal val MimeDocument.subjectCancels: Boolean
    get() = subject?.let(CANCELLATION::containsMatchIn) == true
