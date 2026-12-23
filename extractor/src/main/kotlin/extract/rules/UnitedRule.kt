package extract.rules

import extract.MimeDocument
import extract.TextDates
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.Precision
import ledger.ReservationType
import ledger.WallTime
import java.time.LocalDateTime

/**
 * United's eTicket receipt states each leg as a labelled header followed by a fixed column:
 *
 * ```
 * Flight 1 of 2 UA1157
 * Class: United Economy (N)
 * Fri, Jul 3, 2026      <- departure date
 * Fri, Jul 3, 2026      <- arrival date
 * 4:13 PM               <- departure time
 * 8:25 PM               <- arrival time
 * Chicago, IL, US  (ORD)
 * Denver, CO, US  (DEN)
 * ```
 *
 * United also emits schema.org markup on some mail, which L1 reads first. This rule is for the
 * receipts that carry none.
 */
object UnitedRule : VendorRule {

    override val provider = "United"

    private val LEG = Regex("""^Flight\s+\d+\s+of\s+\d+\s+([A-Z]{2})\s?(\d{1,4})$""", RegexOption.IGNORE_CASE)
    private val CONFIRMATION = Regex("""(?i:Confirmation)\s*(?i:Number|Code)?\s*:?\s*([A-Z0-9]{6})\b""")
    private val AIRPORT = Regex("""\(([A-Z]{3})\)\s*$""")

    /** Claimed on its subject too, so a receipt whose legs stop matching is reported as broken. */
    private val RECEIPT = Regex("""eTicket Itinerary and Receipt""", RegexOption.IGNORE_CASE)

    private val INFORMATIONAL = Regex("""mileageplus|account information""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) =
        document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument) =
        document.fromDomainEndsWith("united.com") &&
            (document.subjectMatches(RECEIPT) || document.plainText().lines().any(LEG::matches))

    /** `eTicket Itinerary and Receipt for Confirmation AT73QE` */
    private val SUBJECT_CONFIRMATION = Regex("""Confirmation\s+([A-Z0-9]{6})\b""")

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        /*
         * Not every receipt states the reference where the body template does, and a leg with
         * no confirmation keys on carrier, number and date — which is a different row from the
         * same leg keyed with one. The subject carries it whenever the body does not, and one
         * booking appearing as two rows is the failure the key scheme exists to prevent.
         */
        val confirmation = CONFIRMATION.find(text)?.groupValues?.get(1)
            ?: SUBJECT_CONFIRMATION.find(document.subject.orEmpty())?.groupValues?.get(1)
        val status = document.subjectStatus()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

        return lines.mapIndexedNotNull { index, line ->
            val header = LEG.find(line) ?: return@mapIndexedNotNull null
            val block = lines.subList(index + 1, minOf(index + 12, lines.size))

            val dates = block.mapNotNull(TextDates::date).take(2)
            val times = block.mapNotNull { it.takeIf(::isBareClock)?.let(TextDates::time) }.take(2)
            val codes = block.mapNotNull { AIRPORT.find(it)?.groupValues?.get(1) }.take(2)
            if (dates.isEmpty() || times.isEmpty()) return@mapIndexedNotNull null

            val (carrier, number) = header.destructured
            ParsedReservation(
                type = ReservationType.FLIGHT,
                bookingStatus = status,
                title = listOfNotNull(
                    "$carrier $number",
                    codes.takeIf { it.size == 2 }?.joinToString("→"),
                ).joinToString(" "),
                provider = provider,
                carrierCode = carrier.uppercase(),
                serviceNumber = number,
                confirmation = confirmation,
                start = WallTime(LocalDateTime.of(dates[0], times[0]), Precision.DATETIME, null),
                end = dates.getOrNull(1)?.let { arrival ->
                    times.getOrNull(1)?.let { WallTime(LocalDateTime.of(arrival, it), Precision.DATETIME, null) }
                },
                fromName = codes.getOrNull(0),
                toName = codes.getOrNull(1),
                parseConfidence = ParseConfidence.REVIEW,
            )
        }.distinct()
    }

    /** A line that is only a clock, so a time inside prose is not mistaken for a departure. */
    private fun isBareClock(line: String) =
        Regex("""^\d{1,2}:\d{2}\s*[AP]M$""", RegexOption.IGNORE_CASE).matches(line)
}
