package extract

import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Forwarding is the named path for a companion's bookings, and it breaks every
 * sender-keyed mechanism at once: the envelope sender becomes the forwarder, so `Providers`
 * misses, `Ignored Senders` misses, and the structural query scores the wrong headers. So a
 * forward has its original sender restored before anything else looks at it. A message forwarded
 * as an attachment needs no unwrapping: [MimeDocument.messages] lists it beside the one carrying it.
 */
object Forwarded {

    private val FORWARD_MARKER = Regex(
        """(?<!-)-{2,}+\s*Forwarded message\s*-{2,}|Begin forwarded message:""", RegexOption.IGNORE_CASE)

    /** Outlook writes this one above a forward and above every reply, so it needs corroborating. */
    private val ORIGINAL_MARKER = Regex("""(?<!-)-{2,}+\s*Original Message\s*-{2,}""", RegexOption.IGNORE_CASE)
    private val FORWARD_SUBJECT = Regex("""^\s*(?:fwd?|fw)\s*:""", RegexOption.IGNORE_CASE)

    private val FROM = Regex("""^\s*From:\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val SUBJECT = Regex("""^\s*Subject:\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val DATE = Regex("""^\s*(?:Date|Sent):\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val ADDRESS = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")

    /** Apple Mail quotes the whole forwarded message, header block included. */
    private val QUOTE_PREFIX = Regex("""^>+ ?""", RegexOption.MULTILINE)
    private val SECONDS = Regex("""(\d:\d{2}):\d{2}""")
    private val UTC_NAMED = Regex("""\b(?:GMT|UTC)\b""")

    fun unwrap(document: MimeDocument): MimeDocument {
        val headers = inlineHeaders(document) ?: return document
        return document.copy(
            from = headers.from ?: document.from,
            subject = headers.subject ?: document.subject,
            sentAt = headers.sentAt ?: document.sentAt,
            textParts = document.textParts.map { QUOTE_PREFIX.replace(it, "") },
        )
    }

    private data class Headers(val from: String?, val subject: String?, val sentAt: OffsetDateTime?)

    private fun inlineHeaders(document: MimeDocument): Headers? {
        val text = document.plainText()
        val marker = FORWARD_MARKER.find(text)
            ?: ORIGINAL_MARKER.find(text)?.takeIf { original ->
                document.subject?.let(FORWARD_SUBJECT::containsMatchIn) == true ||
                    text.substring(0, original.range.first).isBlank()
            }
            ?: return null
        // Only the block: the forwarder's own note above it can quote anything.
        val block = QUOTE_PREFIX.replace(text.substring(marker.range.last + 1).take(BLOCK_CHARS), "")

        val from = FROM.find(block)?.groupValues?.get(1)?.let { ADDRESS.find(it)?.value }
        val subject = SUBJECT.find(block)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        val forwarderOffset = document.sentAt?.offset ?: ZoneOffset.UTC
        val sentAt = DATE.find(block)?.groupValues?.get(1)?.let { sentAt(it, forwarderOffset) }
        return if (from == null && subject == null) null else Headers(from, subject, sentAt)
    }

    /**
     * RFC 5322, or the prose each client writes: `Mon, Aug 3, 2026 at 8:40 PM` from Gmail,
     * `Monday, August 3, 2026 8:40 PM` from Outlook. Prose is the forwarder's local time.
     */
    private fun sentAt(value: String, forwarderOffset: ZoneOffset): OffsetDateTime? {
        runCatching { OffsetDateTime.parse(value.trim(), DateTimeFormatter.RFC_1123_DATE_TIME) }
            .onSuccess { return it }
        val day = TextDates.date(value) ?: TextDates.dayFirstDate(value) ?: return null
        val clock = TextDates.time(SECONDS.replace(value, "$1")) ?: return null
        return day.atTime(clock).atOffset(if (UTC_NAMED.containsMatchIn(value)) ZoneOffset.UTC else forwarderOffset)
    }

    /** The header block sits directly under the marker; a long quoted thread below it does not. */
    private const val BLOCK_CHARS = 600
}
