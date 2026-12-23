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
 * Capital One Travel books flights and mails its own confirmation from its own domain. Each
 * direction is a headed block of one-value lines:
 *
 * ```
 * Outbound to Buenos Aires
 * Basic Economy
 * March 5, 2026
 * 5h 10m
 * Nonstop
 * United - UA3603
 * Chicago, Ill.
 * MDW
 * 5:40 p.m.
 * 5h 10m
 * Buenos Aires
 * EZE
 * 10:50 p.m.
 * Return to Chicago, Ill.
 * …
 * ```
 *
 * The agency states two references and the airline's own is taken, because that is the one the
 * airline's confirmation also carries — keying on the agency's would leave the same flight as
 * two rows when both mails arrive.
 */
object CapitalOneTravelRule : VendorRule {

    override val provider = "Capital One Travel"

    private val DIRECTION = Regex("""^(?:Outbound|Return)\s+to\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val SERVICE = Regex("""^(.+?)\s+-\s+([A-Z][A-Z0-9]|[0-9][A-Z])\s?(\d{1,4})$""")
    private val AIRPORT = Regex("""^([A-Z]{3})$""")
    private val CLOCK_LINE = Regex("""^\d{1,2}:\d{2}\s*[ap]\.?\s*m\.?$""", RegexOption.IGNORE_CASE)
    private val AGENCY_CODE = Regex("""Capital One Travel confirmation code\s*:\s*([A-Z0-9-]{4,})""",
        RegexOption.IGNORE_CASE)

    /** Claimed on its subject too, so a booking whose blocks stop matching is reported as broken. */
    private val BOOKING = Regex("""View your flight details""", RegexOption.IGNORE_CASE)

    /** Post-booking notices repeat the reference. */
    private val INFORMATIONAL = Regex("""receipt|price drop|reminder""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) =
        document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument): Boolean {
        if (!document.fromDomainEndsWith("capitalonebooking.com", "capitalonetravel.com")) return false
        return document.subjectMatches(BOOKING) || document.plainText().lines().any(DIRECTION::matches)
    }

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val status = document.subjectStatus()
        val reference = airlineReference(lines) ?: AGENCY_CODE.find(text)?.groupValues?.get(1)

        return lines.mapIndexedNotNull { index, line ->
            if (!DIRECTION.matches(line)) return@mapIndexedNotNull null
            val block = lines.subList(index + 1, minOf(index + 16, lines.size))

            val date = block.firstNotNullOfOrNull(TextDates::date) ?: return@mapIndexedNotNull null
            val service = block.firstNotNullOfOrNull(SERVICE::find) ?: return@mapIndexedNotNull null
            val codes = block.mapNotNull { AIRPORT.find(it)?.groupValues?.get(1) }.take(2)
            val times = block.filter(CLOCK_LINE::matches).mapNotNull(TextDates::time).take(2)
            if (times.isEmpty()) return@mapIndexedNotNull null

            val (airline, carrier, number) = service.destructured
            ParsedReservation(
                type = ReservationType.FLIGHT,
                bookingStatus = status,
                title = listOfNotNull(
                    "$carrier $number",
                    codes.takeIf { it.size == 2 }?.joinToString("→"),
                ).joinToString(" "),
                provider = airline.trim().ifEmpty { provider },
                carrierCode = carrier,
                serviceNumber = number,
                confirmation = reference,
                start = WallTime(LocalDateTime.of(date, times[0]), Precision.DATETIME, null),
                end = times.getOrNull(1)?.let { clock ->
                    WallTime(
                        TextDates.arrival(date.atTime(times[0]), clock, codes.getOrNull(0), codes.getOrNull(1)),
                        Precision.DATETIME,
                    )
                },
                fromName = codes.getOrNull(0),
                toName = codes.getOrNull(1),
                parseConfidence = ParseConfidence.REVIEW,
            )
        }.distinct()
    }

    /** The block under `Your confirmation codes` states the airline's reference first. */
    private fun airlineReference(lines: List<String>): String? {
        val header = lines.indexOfFirst { it.equals("Your confirmation codes", ignoreCase = true) }
        if (header < 0) return null
        return lines.drop(header + 1).take(3)
            .firstOrNull { Regex("""^[A-Z0-9]{5,7}$""").matches(it) }
    }
}
