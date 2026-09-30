package extract.rules

import extract.MimeDocument
import extract.TextDates
import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType

/**
 * Airbnb heads the two stay dates with a shared label and puts the values underneath:
 *
 * ```
 * Check-in Checkout
 * August 9, 2026 August 12, 2026
 * ```
 *
 * There is no booking reference anywhere in the message, so these rows key on the fallback —
 * type, provider, start and place — which is exactly the case §03's fallback key exists for.
 */
object AirbnbRule : VendorRule {

    override val provider = "Airbnb"

    private val HEADER = Regex("""Check-?in\s+Check-?out""", RegexOption.IGNORE_CASE)
    private val PROPERTY = Regex("""RESERVATION\s+FOR\s+(.+?)(?:,\s*[A-Z]{3}\s+\d|\s*$)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    /** A reminder repeats the header without restating the dates. */
    private val INFORMATIONAL = Regex("""reminder|review|message from|payout""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) =
        document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument) =
        document.fromDomainEndsWith("airbnb.com") && HEADER.containsMatchIn(document.plainText())

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        val header = HEADER.find(text) ?: return emptyList()

        // The two dates are the first two stated after the shared header, in that order.
        val after = text.substring(header.range.last + 1).take(400)
        val dates = TextDates.MONTH_DAY_YEAR.findAll(after).take(2).mapNotNull {
            TextDates.date(it.value)
        }.toList()
        if (dates.size < 2) return emptyList()

        val property = PROPERTY.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

        return listOf(
            ParsedReservation(
                type = ReservationType.LODGING,
                bookingStatus = if (cancelled(document.subject)) BookingStatus.CANCELLED else BookingStatus.CONFIRMED,
                title = property ?: "Airbnb stay",
                provider = provider,
                start = ledger.WallTime.date(dates[0]),
                end = ledger.WallTime.date(dates[1]),
                fromName = property,
                parseConfidence = ParseConfidence.REVIEW,
            )
        )
    }
}
