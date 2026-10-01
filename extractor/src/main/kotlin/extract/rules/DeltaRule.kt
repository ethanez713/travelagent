package extract.rules

import extract.MimeDocument
import extract.TextDates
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
 * Delta's flight receipt prints each leg twice, and neither copy is complete:
 *
 * ```
 * Sat, 28NOVDEPARTARRIVE          ← the itinerary: number, times, Delta's city names, no year
 * DELTA 7461*
 * Delta Main Basic (E)
 * WORCESTER
 * 03:18PM
 * NYC-LAGUARDIA
 * 04:34PM
 * …
 * Sat 28 Nov 2026PAE-LGA          ← the baggage table: the year and the airport codes
 * ```
 *
 * The itinerary gives the flight and its times; the baggage line with the same day and month
 * gives the year and the codes. City names like `NYC-LAGUARDIA` resolve to no place, so a leg
 * keeps them only when no baggage line matches.
 */
object DeltaRule : VendorRule {

    override val provider = "Delta"

    private val CONFIRMATION = Regex("""Confirmation Number\s*:?\s*\n?\s*([A-Z0-9]{6})\b""")
    private val ITINERARY_DAY = Regex("""^[A-Z][a-z]{2},\s*(\d{1,2})([A-Z]{3})""")
    private val FLIGHT = Regex("""^DELTA\s+(\d{1,5})\*?$""")
    private val CLOCK = Regex("""^\d{1,2}:\d{2}\s*[AP]M$""", RegexOption.IGNORE_CASE)
    private val BAGGAGE_LEG = Regex("""\b[A-Z][a-z]{2}\s+(\d{1,2})\s+([A-Z][a-z]{2})\s+(\d{4})\s*([A-Z]{3})-([A-Z]{3})\b""")

    override fun claims(document: MimeDocument) =
        document.fromDomainEndsWith("delta.com") &&
            document.plainText().lines().any { FLIGHT.matches(it.trim()) }

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = document.plainText()
        val confirmation = CONFIRMATION.find(text)?.groupValues?.get(1)
        val status = if (cancelled(document.subject)) BookingStatus.CANCELLED else BookingStatus.CONFIRMED
        val routes = BAGGAGE_LEG.findAll(text).map { match ->
            val (day, month, year, from, to) = match.destructured
            val date = TextDates.monthNumber(month)?.let { runCatching { LocalDate.of(year.toInt(), it, day.toInt()) }.getOrNull() }
            Route(date, from, to)
        }.distinct().toMutableList()

        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val legs = mutableListOf<ParsedReservation>()
        var dayMonth: Pair<Int, Int>? = null

        lines.forEachIndexed { index, line ->
            ITINERARY_DAY.find(line)?.let { match ->
                val month = TextDates.monthNumber(match.groupValues[2]) ?: return@let
                dayMonth = match.groupValues[1].toInt() to month
            }
            val number = FLIGHT.find(line)?.groupValues?.get(1) ?: return@forEachIndexed
            val (day, month) = dayMonth ?: return@forEachIndexed
            val times = (index + 1 until minOf(lines.size, index + 9))
                .filter { CLOCK.matches(lines[it]) }
                .take(2)
            if (times.size < 2) return@forEachIndexed
            val departs = TextDates.time(lines[times[0]]) ?: return@forEachIndexed
            val arrives = TextDates.time(lines[times[1]]) ?: return@forEachIndexed

            val route = routes.firstOrNull { it.date?.dayOfMonth == day && it.date.monthValue == month }
                ?.also { routes.remove(it) }
            val on = route?.date ?: inferYear(document, day, month) ?: return@forEachIndexed
            val from = route?.from ?: lines[times[0] - 1]
            val to = route?.to ?: lines[times[1] - 1]
            legs += ParsedReservation(
                type = ReservationType.FLIGHT,
                bookingStatus = status,
                title = "DL $number $from→$to",
                provider = provider,
                carrierCode = "DL",
                serviceNumber = number,
                confirmation = confirmation,
                start = WallTime(LocalDateTime.of(on, departs), Precision.DATETIME, null),
                end = WallTime(arrival(on, departs, arrives), Precision.DATETIME, null),
                fromName = from,
                toName = to,
                parseConfidence = ParseConfidence.REVIEW,
            )
        }
        return legs.distinct()
    }

    private data class Route(val date: LocalDate?, val from: String, val to: String)

    /** The first such date on or after the receipt was sent: a receipt is for travel ahead. */
    private fun inferYear(document: MimeDocument, day: Int, month: Int): LocalDate? {
        val sent = document.date?.atZone(java.time.ZoneOffset.UTC)?.toLocalDate() ?: return null
        val thisYear = runCatching { LocalDate.of(sent.year, month, day) }.getOrNull() ?: return null
        return if (thisYear < sent.minusDays(1)) thisYear.plusYears(1) else thisYear
    }

    /** An arrival clock earlier than the departure lands the next day. */
    private fun arrival(on: LocalDate, departs: LocalTime, arrives: LocalTime): LocalDateTime =
        LocalDateTime.of(if (arrives < departs) on.plusDays(1) else on, arrives)
}
