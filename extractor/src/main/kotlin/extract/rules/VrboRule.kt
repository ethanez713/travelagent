package extract.rules

import extract.MimeDocument
import extract.TextDates
import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType
import ledger.WallTime

/** Vrbo labels each date on its own line: `Check-in: Jul 30, 2026` / `Check-out: Aug 2, 2026`. */
object VrboRule : VendorRule {

    override val provider = "Vrbo"

    private val CHECK_IN = Regex("""Check-?in\s*:\s*([A-Za-z]{3,9}\s+\d{1,2},?\s+\d{4})""", RegexOption.IGNORE_CASE)
    private val CHECK_OUT = Regex("""Check-?out\s*:\s*([A-Za-z]{3,9}\s+\d{1,2},?\s+\d{4})""", RegexOption.IGNORE_CASE)

    private val RESERVATION_ID = Regex("""Vrbo\s+reservation\s+ID\s*:?\s*([A-Z0-9-]{4,})""", RegexOption.IGNORE_CASE)

    /** Host and payment mail carries no stay. */
    private val INFORMATIONAL = Regex("""message from|payment|reminder""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) =
        document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument): Boolean {
        if (!document.fromDomainEndsWith("vrbo.com")) return false
        val text = document.plainText()
        return CHECK_IN.containsMatchIn(text) || labelledDates(text) != null
    }

    /**
     * A second layout states the labels on their own lines with the value beneath:
     * `Arrive` / `Jul 9, 2026` / `4:00 PM` / `Departure` / `Jul 19, 2026`.
     */
    private fun labelledDates(text: String): Pair<java.time.LocalDate, java.time.LocalDate?>? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        fun after(label: String) = lines.indexOfFirst { it.equals(label, ignoreCase = true) }
            .takeIf { it >= 0 }
            ?.let { lines.drop(it + 1).take(2).firstNotNullOfOrNull(TextDates::date) }
        val arrive = after("Arrive") ?: return null
        return arrive to after("Departure")
    }

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        val labelled = labelledDates(text)
        val checkIn = CHECK_IN.find(text)?.groupValues?.get(1)?.let(TextDates::date)
            ?: labelled?.first ?: return emptyList()
        val checkOut = CHECK_OUT.find(text)?.groupValues?.get(1)?.let(TextDates::date)
            ?: labelled?.second

        return listOf(
            ParsedReservation(
                type = ReservationType.LODGING,
                bookingStatus = if (cancelled(document.subject)) BookingStatus.CANCELLED else BookingStatus.CONFIRMED,
                title = document.subject?.take(80) ?: "Vrbo stay",
                provider = provider,
                confirmation = RESERVATION_ID.find(text)?.groupValues?.get(1),
                start = WallTime.date(checkIn),
                end = checkOut?.let(WallTime::date),
                parseConfidence = ParseConfidence.REVIEW,
            )
        )
    }
}
