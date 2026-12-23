package extract.rules

import extract.MimeDocument
import extract.TextDates
import ledger.DateText
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType
import ledger.WallTime
import java.time.LocalDate

/**
 * Expedia's car confirmation states `Pick-up <Day>, <Mon> <d>, <h>:<mm><am/pm>` and a matching
 * `Drop-off`, with the airport code after the country in each address block and the booking under `Itinerary #`.
 * The stamp carries no year, so it is taken from the message's own date and rolled forward when the
 * travel month has already passed — a confirmation is sent before the trip, never long after it.
 */
object ExpediaRule : VendorRule {

    override val provider = "Expedia"

    private val DROP_OFF = Regex("""Drop.?off""", RegexOption.IGNORE_CASE)
    private val PICK_UP = Regex("""Pick.?up""", RegexOption.IGNORE_CASE)
    private val MONTH_DAY = Regex("""([A-Za-z]{3,9})\s+(\d{1,2})\b""")
    private val AIRPORT_CODE = Regex(""",\s?([A-Z]{3})\b""")
    private val ITINERARY = Regex("""Itinerary\s*#\s*(\d{6,})""", RegexOption.IGNORE_CASE)
    private val CONFIRMS = Regex("""car rental confirmation""", RegexOption.IGNORE_CASE)

    override fun claims(document: MimeDocument) =
        document.fromDomainEndsWith("expedia.com") && document.subjectMatches(CONFIRMS)

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText().replace(Regex("""\s+"""), " ")
        val dropAt = DROP_OFF.find(text)?.range?.first ?: return emptyList()
        val pickAt = PICK_UP.find(text)?.range?.first?.takeIf { it < dropAt } ?: return emptyList()
        val pickupText = text.substring(pickAt, dropAt)
        val dropoffText = text.substring(dropAt)
        val sent = document.sentAt?.toLocalDate() ?: return emptyList()

        val start = stamp(pickupText, sent) ?: return emptyList()
        return listOf(
            ParsedReservation(
                type = ReservationType.CAR,
                bookingStatus = document.subjectStatus(),
                title = document.subject?.take(80) ?: "Expedia car rental",
                provider = provider,
                confirmation = ITINERARY.find(text)?.groupValues?.get(1),
                start = start,
                end = stamp(dropoffText, sent),
                fromName = airport(pickupText),
                toName = airport(dropoffText) ?: airport(pickupText),
                parseConfidence = ParseConfidence.REVIEW,
            )
        )
    }

    private fun stamp(region: String, sent: LocalDate): WallTime? {
        val md = MONTH_DAY.findAll(region).firstOrNull { TextDates.monthNumber(it.groupValues[1]) != null } ?: return null
        val month = TextDates.monthNumber(md.groupValues[1]) ?: return null
        val day = md.groupValues[2].toIntOrNull() ?: return null
        val date = DateText.nextOccurrence(month, day, from = sent.minusDays(30)) ?: return null
        val time = TextDates.time(region.substring(md.range.last + 1).take(20))
        return time?.let { WallTime.dateTime(date.atTime(it)) } ?: WallTime.date(date)
    }

    /** The code follows the street, city and country, and `USA` has the shape of one. */
    private fun airport(region: String) = AIRPORT_CODE.findAll(region.take(BLOCK_CHARS))
        .map { it.groupValues[1] }.firstOrNull { it != "USA" }

    /** One address block. Past it lies the footer, where `Expedia, INC` has the shape of a code too. */
    private const val BLOCK_CHARS = 200
}
