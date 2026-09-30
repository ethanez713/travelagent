package extract

import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Forwarding is the named path for a companion's bookings (SPEC.md S8), and it breaks every
 * sender-keyed mechanism at once: the envelope sender becomes the forwarder, so `Providers`
 * misses, `Ignored Senders` misses, and the structural query scores the wrong headers. So the
 * chain runs against the innermost message with its original sender restored, before anything
 * else looks at it (DATA-MODEL.md §6).
 */
object Forwarded {

    /**
     * `From:` inside a Gmail-style forward block. The block's own marker is matched first so a
     * quoted `From:` in ordinary correspondence cannot rewrite the sender of a real message.
     */
    private val MARKER = Regex(
        """-{2,}\s*(?:Forwarded message|Original Message)\s*-{2,}|Begin forwarded message:""",
        RegexOption.IGNORE_CASE)

    private val FROM = Regex("""^\s*From:\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val SUBJECT = Regex("""^\s*Subject:\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val DATE = Regex("""^\s*(?:Date|Sent):\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val ADDRESS = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")

    fun unwrap(document: MimeDocument): MimeDocument {
        document.embedded.lastOrNull()?.let { return unwrap(it) }
        return inlineHeaders(document)?.let { headers ->
            document.copy(
                from = headers.from ?: document.from,
                subject = headers.subject ?: document.subject,
                date = headers.date ?: document.date,
            )
        } ?: document
    }

    private data class Headers(val from: String?, val subject: String?, val date: Instant?)

    private fun inlineHeaders(document: MimeDocument): Headers? {
        val text = document.plainText()
        val marker = MARKER.find(text) ?: return null
        // Only the block: the forwarder's own note above it can quote anything.
        val block = text.substring(marker.range.last + 1).take(BLOCK_CHARS)

        val from = FROM.find(block)?.groupValues?.get(1)?.let { ADDRESS.find(it)?.value }
        val subject = SUBJECT.find(block)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        val date = DATE.find(block)?.groupValues?.get(1)?.let(::instant)
        return if (from == null && subject == null) null else Headers(from, subject, date)
    }

    /** Gmail writes RFC 5322 in the block; anything else it writes is not worth guessing at. */
    private fun instant(value: String): Instant? = try {
        ZonedDateTime.parse(value.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
    } catch (ignored: DateTimeParseException) {
        null
    }

    /** The header block sits directly under the marker; a long quoted thread below it does not. */
    private const val BLOCK_CHARS = 600
}
