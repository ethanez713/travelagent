package extract.rules

import extract.MimeDocument
import extract.TextDates
import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType
import ledger.WallTime

/**
 * IHG heads the stay with a `Dates` label and states the two days beneath it, day first:
 *
 * ```
 * Dates
 * 13 Apr 2026
 * -
 * 17 Apr 2026
 * ```
 */
object IhgRule : VendorRule {

    override val provider = "IHG"

    private val CONFIRMATION = Regex("""Confirmation\s*#\s*(\d{6,12})\b""", RegexOption.IGNORE_CASE)

    /** Stay-services mail quotes the confirmation. */
    private val INFORMATIONAL = Regex("""digital checkout|receipt|welcome|survey""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) =
        document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument) =
        document.fromDomainEndsWith("ihg.com") && CONFIRMATION.containsMatchIn(document.plainText())

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val header = lines.indexOfFirst { it.equals("Dates", ignoreCase = true) }
        if (header < 0) return emptyList()

        val days = lines.drop(header + 1).take(6).mapNotNull(TextDates::dayFirstDate).take(2)
        if (days.isEmpty()) return emptyList()

        return listOf(
            ParsedReservation(
                type = ReservationType.LODGING,
                bookingStatus = if (cancelled(document.subject)) BookingStatus.CANCELLED else BookingStatus.CONFIRMED,
                title = document.subject?.take(80) ?: "IHG stay",
                provider = provider,
                confirmation = CONFIRMATION.find(text)?.groupValues?.get(1),
                start = WallTime.date(days[0]),
                end = days.getOrNull(1)?.let(WallTime::date),
                parseConfidence = ParseConfidence.REVIEW,
            )
        )
    }
}
