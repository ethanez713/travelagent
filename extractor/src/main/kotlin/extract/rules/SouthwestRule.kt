package extract.rules

import extract.MimeDocument
import extract.TextDates
import extract.subjectCancels
import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.Precision
import ledger.ReservationType
import ledger.WallTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Southwest lays a leg out as a column of one-value lines rather than a sentence:
 *
 * ```
 * Monday, 08/23/2026
 * FLIGHT
 * WN
 * 5286
 * DEPARTS
 * PDX 10:55 AM
 * ARRIVES
 * ORD 12:25 PM
 * ```
 *
 * Nothing but adjacency relates a value to its label, and the real mail puts a blank line and
 * irregular spacing between every one of them, so no single expression spanning the block
 * matches. Scanning labelled lines in order is immune to the whitespace.
 */
object SouthwestRule : VendorRule {

    override val provider = "Southwest"

    private val CONFIRMATION = Regex("""Confirmation\s*#\s*([A-Z0-9]{5,8})\b""")
    private val TRAVEL_DAY = Regex("""^[A-Za-z]+day,\s*(\d{1,2}/\d{1,2}/\d{4})$""")
    private val CARRIER = Regex("""^[A-Z]{2}$""")
    /** Southwest prints the flight number with a leading hash: `#5286`. */
    private val SERVICE_NUMBER = Regex("""^#?(\d{1,5})$""")
    private val PLACE_AND_TIME = Regex("""^([A-Z]{3})\s+(\d{1,2}:\d{2}\s*[AP]M)$""", RegexOption.IGNORE_CASE)

    /** A seat change quotes the confirmation and carries no itinerary. */
    private val INFORMATIONAL = Regex("""seat assignment|travel funds|flight credit|qualifies for""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) =
        document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument) =
        document.fromDomainEndsWith("southwest.com") && CONFIRMATION.containsMatchIn(document.plainText())

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        val confirmation = CONFIRMATION.find(text)?.groupValues?.get(1)
        val status = when {
            document.subjectCancels -> BookingStatus.CANCELLED
            text.contains("You have canceled your reservation", ignoreCase = true) -> BookingStatus.CANCELLED
            else -> BookingStatus.CONFIRMED
        }

        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val legs = mutableListOf<ParsedReservation>()

        var day: LocalDate? = null
        var carrier: String? = null
        var number: String? = null
        var departure: Pair<String, LocalTime>? = null

        lines.forEachIndexed { index, line ->
            TRAVEL_DAY.find(line)?.let { day = TextDates.slashDate(it.groupValues[1]) }

            // A live itinerary reads FLIGHT / WN / #5286; a cancelled one drops the carrier
            // line entirely, so the two lines after the label are searched rather than fixed.
            if (line.equals("FLIGHT", ignoreCase = true)) {
                val following = listOfNotNull(lines.getOrNull(index + 1), lines.getOrNull(index + 2))
                carrier = following.firstOrNull(CARRIER::matches)
                number = following.firstNotNullOfOrNull { SERVICE_NUMBER.find(it)?.groupValues?.get(1) }
            }

            if (line.equals("DEPARTS", ignoreCase = true)) {
                departure = lines.getOrNull(index + 1)?.let(::placeAndTime)
            }

            if (line.equals("ARRIVES", ignoreCase = true)) {
                val arrival = lines.getOrNull(index + 1)?.let(::placeAndTime)
                val from = departure
                val on = day
                if (from != null && arrival != null && on != null && number != null) {
                    legs += ParsedReservation(
                        type = ReservationType.FLIGHT,
                        bookingStatus = status,
                        title = "${carrier ?: "WN"} $number ${from.first}→${arrival.first}",
                        provider = provider,
                        carrierCode = carrier ?: "WN",
                        serviceNumber = number,
                        confirmation = confirmation,
                        start = WallTime(LocalDateTime.of(on, from.second), Precision.DATETIME, null),
                        end = WallTime(
                            TextDates.arrival(on.atTime(from.second), arrival.second, from.first, arrival.first),
                            Precision.DATETIME,
                        ),
                        fromName = from.first,
                        toName = arrival.first,
                        parseConfidence = ParseConfidence.REVIEW,
                    )
                }
                departure = null
            }
        }
        return legs.distinct()
    }

    private fun placeAndTime(line: String): Pair<String, LocalTime>? {
        val match = PLACE_AND_TIME.find(line) ?: return null
        val time = TextDates.time(match.groupValues[2]) ?: return null
        return match.groupValues[1].uppercase() to time
    }
}
