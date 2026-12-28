package ledger

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How the app writes dates: `Sat 20 Mar`. The year is added only where a day and month alone could
 * be read as another year's, which needs to know [today].
 */
fun LocalDate.dayText(today: LocalDate): String = format(DAY) + yearSuffix(this, this, today)

/** `Fri 15 to Mon 18 Jan`, `Sat 30 Jan to Sun 7 Feb`; without [weekdays], `30 Jan to 7 Feb`. */
fun spanText(first: LocalDate, last: LocalDate, today: LocalDate, weekdays: Boolean = true): String {
    val full = if (weekdays) DAY else DAY_OF_MONTH
    if (first == last) return first.format(full) + yearSuffix(first, last, today)
    val year = yearSuffix(first, last, today)
    val opening = when {
        year.isNotEmpty() && first.year != last.year -> first.format(full) + " ${first.year}"
        first.year == last.year && first.month == last.month -> first.format(if (weekdays) WEEKDAY_NUMBER else NUMBER)
        else -> first.format(full)
    }
    return "$opening to ${last.format(full)}$year"
}

private fun yearSuffix(first: LocalDate, last: LocalDate, today: LocalDate): String =
    if (needsYear(first, today) || needsYear(last, today)) " ${last.year}" else ""

/** Under a year in all, so no day and month falls inside it twice. */
private fun needsYear(date: LocalDate, today: LocalDate): Boolean =
    date < today.minusMonths(1) || date > today.plusMonths(10)

fun TripView.spanText(today: LocalDate): String {
    val from = start
    val to = end
    return when {
        from != null && to != null -> spanText(from, to, today)
        from != null -> "from ${from.dayText(today)}"
        to != null -> "until ${to.dayText(today)}"
        else -> "no dates"
    }
}

fun LocalDate.weekday(): String = format(WEEKDAY)

val WallTime.clock: String? get() = if (precision == Precision.DATETIME) value.format(CLOCK) else null

/** `Fri 15 Jan, 07:40`, or the day alone when no time is known. */
fun WallTime.text(today: LocalDate): String = listOfNotNull(date.dayText(today), clock).joinToString(", ")

fun WallTime.textWithZone(today: LocalDate): String = listOfNotNull(text(today), zoneAbbreviation()).joinToString(" ")

fun LocalDateTime.clockText(): String = format(CLOCK)

/**
 * The abbreviation at this wall time (`EST`, not the zone's generic `ET`). A phone has none for most zones
 * outside the US and writes `GMT+01:00`, which is said as `GMT+1`.
 * Null when the id is absent or not a real zone.
 */
fun WallTime.zoneAbbreviation(): String? {
    val id = timezone?.takeIf { it.isNotBlank() } ?: return null
    val zone = runCatching { ZoneId.of(id) }.getOrNull() ?: return null
    return shortOffset(value.atZone(zone).format(ZONE))
}

internal fun shortOffset(zone: String): String = zone.replace(":00", "").replace(Regex("([+-])0(?=\\d)"), "$1").replace(Regex("[+-]0$"), "")

/** When a booking happens: a leg by its departure, anything longer than a day by both ends. */
fun Reservation.whenText(today: LocalDate): String {
    val booking = effective()
    val from = booking.parsed.start
    val to = booking.parsed.end
    return when {
        from == null && to == null -> "no date"
        from != null && to != null && from.date < to.date && !booking.type.isLeg -> spanText(from.date, to.date, today)
        else -> (from ?: to)!!.text(today)
    }
}

/** `3 nights, 15 to 17 Jan`; past the second range the rest are counted. */
fun nightsText(nights: List<LocalDate>): String = nightsLine(nights, separator = ", ", range = ::shortSpan)

/** `15 to 17 Jan`, `30 Jan to 2 Feb`, `Sat 20 Mar`. */
private fun shortSpan(first: LocalDate, last: LocalDate): String = when {
    first == last -> first.format(DAY)
    first.month == last.month && first.year == last.year -> "${first.dayOfMonth} to ${last.format(DAY_OF_MONTH)}"
    else -> "${first.format(DAY_OF_MONTH)} to ${last.format(DAY_OF_MONTH)}"
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val WEEKDAY_NUMBER: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)
private val DAY_OF_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val NUMBER: DateTimeFormatter = DateTimeFormatter.ofPattern("d", Locale.ENGLISH)
private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val ZONE: DateTimeFormatter = DateTimeFormatter.ofPattern("z", Locale.US)
