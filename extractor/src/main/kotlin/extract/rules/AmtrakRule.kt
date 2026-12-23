package extract.rules

import extract.MimeDocument
import extract.TextDates
import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.Precision
import ledger.ReservationType
import ledger.WallTime
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Amtrak states each leg on one line in a fixed shape:
 *
 * `TRAIN 453: New York, NY - Moynihan Train Hall at Penn Sta. to Chicago, IL - Union Station
 * (One-Way) Depart 6:15 PM, Tuesday, January 6, 2026`
 *
 * A round trip repeats the line, so every match is a leg. The reservation number is stated once
 * and shared by them, which is correct — it is one booking — and the leg's own train number and
 * date are what keep the dedup keys apart.
 */
object AmtrakRule : VendorRule {

    override val provider = "Amtrak"

    private val RESERVATION = Regex("""(?i:Reservation\s+Number)\s*[-–:]?\s*([A-Z0-9]{5,8})\b""")

    /** Read with line breaks flattened, because a forward wraps the line; the guard keeps it to one leg. */
    private val LEG = Regex(
        """TRAIN (\d{1,4})\s*: ((?:(?!TRAIN \d).)+?) to ((?:(?!TRAIN \d).)+?)\s*\((?:One-Way|Round-Trip)\)\s*""" +
            """Depart\s+(\d{1,2}:\d{2}\s*[AaPp][Mm])\s*,\s*[A-Za-z]+\s*,\s*([A-Za-z]+\s+\d{1,2},?\s+\d{4})""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The boarding notice is one line and carries no date at all:
     * `Reservation # 4A2F1C for Train 453 to CHI - Your train will depart from Track 12.`
     */
    private val BOARDING = Regex(
        """(?i:Reservation)\s*#\s*([A-Z0-9]{5,8})\s+(?i:for\s+Train)\s+(\d{1,4})\s+(?i:to)\s+([A-Z]{3})\b""",
    )

    private val LINE_BREAKS = Regex("""\s+""")

    /** Amtrak's home zone. The notice's own header is stamped in whatever zone its mailer runs in. */
    private val EASTERN = ZoneId.of("America/New_York")

    /** A delay alert and a service notice all quote the reservation number. */
    private val INFORMATIONAL = Regex("""delay|trip alert|important information|terms|your code|reward trip""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) =
        document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument): Boolean {
        if (!document.fromDomainEndsWith("amtrak.com")) return false
        val text = document.plainText()
        return RESERVATION.containsMatchIn(text) || BOARDING.containsMatchIn(text)
    }

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        val confirmation = RESERVATION.find(text)?.groupValues?.get(1)
        val status = document.subjectStatus()

        val legs = fromReceipt(text, confirmation, status)
        return legs.ifEmpty { fromBoardingNotice(document, text, status) }
    }

    /**
     * A boarding notice names the reservation, the train and where it is going, and nothing
     * else — no date anywhere in the message. The date evidence is the message itself: a
     * boarding notice is sent as the train is about to leave, so its own timestamp is the day
     * of travel. That is an inference and the row says so by landing `review` with `date`
     * precision.
     */
    private fun fromBoardingNotice(
        document: MimeDocument,
        text: String,
        status: BookingStatus,
    ): List<ParsedReservation> {
        val match = BOARDING.find(text) ?: return emptyList()
        val sentOn = document.date?.atZone(EASTERN)?.toLocalDate() ?: return emptyList()
        val (reference, number, destination) = match.destructured

        return listOf(
            ParsedReservation(
                type = ReservationType.RAIL,
                bookingStatus = status,
                title = "Amtrak $number to $destination",
                provider = provider,
                serviceNumber = number,
                confirmation = reference,
                start = WallTime.date(sentOn),
                toName = destination,
                parseConfidence = ParseConfidence.REVIEW,
            )
        )
    }

    private fun fromReceipt(
        text: String,
        confirmation: String?,
        status: BookingStatus,
    ): List<ParsedReservation> {
        return LEG.findAll(text.replace(LINE_BREAKS, " ")).mapNotNull { match ->
            val (number, from, to, clock, day) = match.destructured
            val date = TextDates.date(day) ?: return@mapNotNull null
            val time = TextDates.time(clock) ?: return@mapNotNull null

            ParsedReservation(
                type = ReservationType.RAIL,
                bookingStatus = status,
                title = "Amtrak $number ${station(from)}→${station(to)}",
                provider = provider,
                serviceNumber = number,
                confirmation = confirmation,
                start = WallTime(LocalDateTime.of(date, time), Precision.DATETIME, timezone = null),
                fromName = from.trim(),
                toName = to.trim(),
                // A hand-written rule is a reading of prose, not a value the vendor declared in
                // a machine format, so it never claims the confidence L1 earns.
                parseConfidence = ParseConfidence.REVIEW,
            )
        }.distinct().toList()
    }

    /** `New York, NY - Moynihan Train Hall at Penn Sta.` reads as `New York, NY` in a title. */
    private fun station(full: String) = full.trim().substringBefore(" - ").trim()
}
