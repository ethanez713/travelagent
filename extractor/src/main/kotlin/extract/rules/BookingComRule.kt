package extract.rules

import extract.MimeDocument
import extract.TextDates
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType
import ledger.WallTime

/**
 * Booking.com states the stay on two labelled lines, with the weekday between the label and the
 * date and a bracketed time window after it:
 *
 * ```
 * Check-in Saturday, September 12, 2026 (3:00 PM - 11:00 PM)
 * Check-out Tuesday, September 15, 2026 (until 11:00 AM)
 * ```
 *
 * Agencies book through Booking.com and forward its mail unchanged, so this rule also covers
 * stays reserved elsewhere — a Capital One Travel confirmation arrives in exactly this shape.
 */
object BookingComRule : VendorRule {

    override val provider = "Booking.com"

    /**
     * The reference sits directly above a four-digit PIN, so the length floor is load-bearing:
     * without it the rule reads the PIN and every stay keys on a number that is not its own.
     */
    private val CONFIRMATION = Regex("""Confirmation(?:\s+Number)?\s*:\s*(\d{6,12})\b""", RegexOption.IGNORE_CASE)

    private val CHECK_IN = Regex("""Check-?in\b[^\n]*""", RegexOption.IGNORE_CASE)
    private val CHECK_OUT = Regex("""Check-?out\b[^\n]*""", RegexOption.IGNORE_CASE)
    private const val EXPECTING = " is expecting you on"
    private val LEADING_IMAGE = Regex("""^\[[^\]]*]\s*""")
    private val CITY = Regex("""Your booking in\s+(.+?)\s+is confirmed""", RegexOption.IGNORE_CASE)

    /** Host messages and payment notices quote the reference and state no stay. */
    private val INFORMATIONAL = Regex("""message from|special request|payment|charging your card|verification code""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) =
        document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument): Boolean {
        if (!document.fromDomainEndsWith("booking.com")) return false
        val text = document.plainText()
        return CONFIRMATION.containsMatchIn(text) && CHECK_IN.containsMatchIn(text)
    }

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        // "Online check-in opens soon" carries the label and no date.
        val checkIn = CHECK_IN.findAll(text).firstNotNullOfOrNull { TextDates.date(it.value) } ?: return emptyList()
        val checkOut = CHECK_OUT.findAll(text).firstNotNullOfOrNull { TextDates.date(it.value) }

        val property = text.lineSequence().firstOrNull { it.contains(EXPECTING, ignoreCase = true) }
            ?.let { line -> LEADING_IMAGE.replace(line, "") }
            ?.let { line -> line.substring(0, line.indexOf(EXPECTING, ignoreCase = true).coerceAtLeast(0)).trim() }
            ?.takeIf { it.isNotEmpty() }
        val city = CITY.find(text)?.groupValues?.get(1)?.trim()

        return listOf(
            ParsedReservation(
                type = ReservationType.LODGING,
                bookingStatus = document.subjectStatus(),
                title = property ?: city?.let { "Stay in $it" } ?: "Booking.com stay",
                provider = provider,
                confirmation = CONFIRMATION.find(text)?.groupValues?.get(1),
                // A check-in is a date; the bracketed window beside it is the property's
                // reception hours, not a time the guest committed to.
                start = WallTime.date(checkIn),
                end = checkOut?.let(WallTime::date),
                fromName = listOfNotNull(property, city).distinct().joinToString(", ").takeIf { it.isNotEmpty() },
                parseConfidence = ParseConfidence.REVIEW,
            )
        )
    }
}
