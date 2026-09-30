package extract

import org.apache.james.mime4j.dom.BinaryBody
import org.apache.james.mime4j.dom.Entity
import org.apache.james.mime4j.dom.Message
import org.apache.james.mime4j.dom.Multipart
import org.apache.james.mime4j.dom.TextBody
import org.apache.james.mime4j.message.DefaultMessageBuilder
import org.apache.james.mime4j.stream.MimeConfig
import java.io.ByteArrayInputStream
import java.time.Instant

data class MimeAttachment(
    val filename: String?,
    val mimeType: String,
    val bytes: ByteArray,
)

/** A message flattened into the parts an extractor actually looks at. */
data class MimeDocument(
    val subject: String?,
    val from: String?,
    val date: Instant?,
    val htmlParts: List<String>,
    val textParts: List<String>,
    /** `text/calendar` bodies and `.ics` attachments, decoded — the input to L2. */
    val calendarParts: List<String>,
    val attachments: List<MimeAttachment>,
    /** Whole messages carried as `message/rfc822` parts — what a forward attaches (§06). */
    val embedded: List<MimeDocument> = emptyList(),
) {
    /**
     * The message linearised to text, preferring what the sender wrote as plain text and
     * falling back to the HTML with its tags turned into line breaks. Vendor rules read this,
     * so block boundaries have to survive: an Amtrak itinerary and a Southwest one are both a
     * sequence of short lines whose order is the only thing relating a value to its label.
     */
    fun plainText(): String {
        val body = textParts.firstOrNull { it.isNotBlank() }
            ?: htmlParts.firstOrNull()?.let(::linearise)
            ?: return ""
        return normaliseSpaces(body).replace("\r\n", "\n").lines().joinToString("\n") { it.trim() }
            .replace(Regex("\n{3,}"), "\n\n")
    }

    private fun linearise(html: String) = html
        .replace(Regex("(?is)<(script|style)\\b.*?</\\1>"), " ")
        .replace(Regex("(?i)<br\\s*/?>|</(p|div|td|tr|table|h\\d|li)>"), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .let(::unescapeEntities)

    /**
     * HTML mail is full of non-breaking and zero-width spaces, and they are above U+0020 so
     * `trim()` leaves them in place. A line that reads as `5286` then fails `^\\d+$` is the
     * result, and it fails invisibly — every vendor rule would meet this eventually.
     */
    private fun normaliseSpaces(text: String) = text
        .replace('\u00a0', ' ').replace('\u2007', ' ').replace('\u202f', ' ')
        .replace(Regex("[\\u200B-\\u200D\\uFEFF\\u2060]"), "")

    private fun unescapeEntities(text: String) = text
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&zwnj;", "").replace("&ndash;", "-").replace("&mdash;", "-")

    /** Body text the candidate scorer reads. Bounded, because the signals are all near the top. */
    fun searchableText(limit: Int = 20_000): String =
        (textParts + calendarParts + htmlParts.map { stripTags(it) })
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

    private fun stripTags(html: String) = html
        .replace(Regex("(?is)<(script|style)\\b.*?</\\1>"), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("\\s+"), " ")

    val senderDomain: String? get() = from?.substringAfterLast('@', "")?.trim('>', ' ')?.lowercase()
        ?.takeIf { it.isNotEmpty() }

    companion object {
        /**
         * The message as everything downstream should see it: **a forward is unwrapped here**,
         * so `from`, `subject` and `date` are the original vendor's and not the forwarder's.
         * Doing it at the boundary is what keeps it from having to be remembered at each of the
         * sender-keyed mechanisms it would otherwise break (DATA-MODEL.md §6).
         *
         * Parsing is permissive on purpose: real bulk mail from booking systems violates the
         * MIME grammar routinely, and a strict parser turns a recoverable message into nothing.
         */
        fun parse(raw: ByteArray): MimeDocument {
            val builder = DefaultMessageBuilder().apply { setMimeEntityConfig(MimeConfig.PERMISSIVE) }
            return Forwarded.unwrap(of(ByteArrayInputStream(raw).use(builder::parseMessage)))
        }

        private fun of(message: Message): MimeDocument {
            val html = mutableListOf<String>()
            val text = mutableListOf<String>()
            val calendars = mutableListOf<String>()
            val attachments = mutableListOf<MimeAttachment>()
            val embedded = mutableListOf<MimeDocument>()
            collect(message, html, text, calendars, attachments, embedded)

            return MimeDocument(
                subject = message.subject,
                from = message.from?.firstOrNull()?.address,
                date = message.date?.toInstant(),
                htmlParts = html,
                textParts = text,
                calendarParts = calendars,
                attachments = attachments,
                embedded = embedded,
            )
        }

        private fun collect(
            entity: Entity,
            html: MutableList<String>,
            text: MutableList<String>,
            calendars: MutableList<String>,
            attachments: MutableList<MimeAttachment>,
            embedded: MutableList<MimeDocument>,
        ) {
            when (val body = entity.body) {
                // Before `Multipart`, because a `message/rfc822` body is a whole Message and
                // flattening its parts into this one loses the sender every rule keys on.
                is Message -> embedded += of(body)
                is Multipart -> body.bodyParts.forEach {
                    collect(it, html, text, calendars, attachments, embedded)
                }
                is TextBody -> {
                    val content = body.reader.use { it.readText() }
                    when {
                        entity.mimeType.equals("text/html", ignoreCase = true) -> html += content
                        isCalendar(entity.mimeType, entity.filename) -> calendars += content
                        else -> text += content
                    }
                }
                is BinaryBody -> {
                    val bytes = body.inputStream.use { it.readBytes() }
                    attachments += MimeAttachment(entity.filename, entity.mimeType.lowercase(), bytes)
                    // Senders label an .ics as text/calendar, application/ics or octet-stream
                    // with only the filename to go on, so all three routes are taken.
                    if (isCalendar(entity.mimeType, entity.filename)) {
                        calendars += String(bytes, Charsets.UTF_8)
                    }
                }
            }
        }

        private fun isCalendar(mimeType: String?, filename: String?): Boolean {
            val type = mimeType?.lowercase().orEmpty()
            return type == "text/calendar" || type == "application/ics" || type == "application/calendar" ||
                filename?.endsWith(".ics", ignoreCase = true) == true
        }
    }
}
