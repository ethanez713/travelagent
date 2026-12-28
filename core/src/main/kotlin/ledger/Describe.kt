package ledger

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * One line naming a booking for a person — carrier or provider, number, route, date. Never a
 * confirmation code, natural key or message id: these lines land on shared screens and in chat
 * transcripts.
 */
fun Reservation.oneLine(): String {
    val date = effective().parsed.let { it.start ?: it.end }?.date?.toString()
    return listOfNotNull(whoAndRoute().takeIf { it.isNotEmpty() }, date)
        .joinToString(" ")
        .ifBlank { effective().parsed.type.wire }
}

/** [oneLine] without its date, for a row that shows the date in a column of its own. */
fun Reservation.headline(): String {
    val parsed = effective().parsed
    return whoAndRoute().ifBlank { parsed.title.ifBlank { parsed.type.wire } }
}

private fun Reservation.whoAndRoute(): String {
    val parsed = effective().parsed
    val who = listOfNotNull(
        parsed.carrierCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.provider?.trim()?.takeIf { it.isNotEmpty() },
        parsed.serviceNumber?.trim()?.takeIf { it.isNotEmpty() },
    ).joinToString(" ")
    val from = shortPlace(parsed.fromName)
    val to = shortPlace(parsed.toName)
    val route = if (from != null && to != null) "$from→$to" else from ?: to
    if (who.isEmpty() && parsed.parseConfidence == ParseConfidence.MANUAL && parsed.title.isNotBlank()) {
        // You named it. A route of two codes still helps beside `WN 3581`; one of two city names
        // only repeats what a title like `Bus to Portland` already says.
        val codes = route?.takeIf { from.isCode() && to.isCode() }
        return listOfNotNull(parsed.title.trim(), codes).joinToString(" ")
    }
    if (route != null && who.isNotEmpty() && route.startsWithName(who)) return route
    return listOfNotNull(who.takeIf { it.isNotEmpty() }, route).joinToString(" ")
}

/** Why a booking no longer counts toward its trip; null while it does. */
val Reservation.standing: String?
    get() = when {
        supersededBy != null -> "replaced"
        effective().bookingStatus == BookingStatus.CANCELLED -> "cancelled"
        else -> null
    }

val ChecklistItem.label: String
    get() = when (this) {
        ChecklistItem.GETTING_THERE -> "getting there"
        ChecklistItem.GETTING_BACK -> "getting back"
        ChecklistItem.BEDS -> "a bed every night"
        ChecklistItem.CONNECTIONS -> "connections"
        ChecklistItem.GETTING_AROUND -> "getting around"
    }

private fun String?.isCode(): Boolean = this != null && length == 3 && all { it.isUpperCase() }

private fun String.startsWithName(name: String): Boolean =
    equals(name, ignoreCase = true) || startsWith("$name ", ignoreCase = true) || startsWith("$name,", ignoreCase = true)

/** `Tokyo Narita (NRT)` → `NRT`; `New York, NY - Moynihan Train Hall` → `New York, NY`. */
internal fun shortPlace(name: String?): String? {
    val text = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    CODE.find(text)?.groupValues?.get(1)?.let { return it.uppercase(Locale.ROOT) }
    if (text.length == 3 && text.all { it.isLetter() }) return text.uppercase(Locale.ROOT)
    return text.substringBefore(" - ").trim()
}

private val CODE = Regex("""\(([A-Za-z]{3})\)""")

/** A stored name opens with its month (`2026-11 Pacific Northwest`); beside a date line that is noise. */
val Trip.displayName: String
    get() = MONTH_PREFIX.replaceFirst(name, "").ifBlank { name }

/** What is absent, in as few words as say it. */
val ItemResult.brief: String
    get() = if (nights.isEmpty()) detail else nightsText(nights)

/** The same note as the sheet prints it, in the sheet's own dates. */
internal val ItemResult.sheetBrief: String
    get() = if (nights.isEmpty()) detail else sheetNightRanges(nights)

internal fun sheetNightRanges(nights: List<LocalDate>): String = nightsLine(nights, separator = " · ", range = ::dayRange)

/** Consecutive nights collapse, and two ranges are named. */
internal fun nightsLine(nights: List<LocalDate>, separator: String, range: (LocalDate, LocalDate) -> String): String {
    val runs = nightRuns(nights)
    val named = runs.take(NAMED_RUNS).joinToString(", ") { (first, last) -> range(first, last) }
    val more = if (runs.size > NAMED_RUNS) ", +${runs.size - NAMED_RUNS} more" else ""
    val count = if (nights.size == 1) "1 night" else "${nights.size} nights"
    return "$count$separator$named$more"
}

internal fun nightRuns(nights: List<LocalDate>): List<Pair<LocalDate, LocalDate>> {
    val runs = mutableListOf<Pair<LocalDate, LocalDate>>()
    for (night in nights.sorted()) {
        val last = runs.lastOrNull()
        if (last != null && last.second.plusDays(1) == night) runs[runs.size - 1] = last.first to night
        else runs += night to night
    }
    return runs
}

/** `21–23 Nov`, `21 Nov–2 Dec`, `27 Nov`. The sheet's dates. */
fun dayRange(first: LocalDate, last: LocalDate): String = when {
    first == last -> first.format(DAY_MONTH)
    first.month == last.month && first.year == last.year -> "${first.dayOfMonth}–${last.format(DAY_MONTH)}"
    else -> "${first.format(DAY_MONTH)}–${last.format(DAY_MONTH)}"
}

/** How far off a trip is; null once it is over or while it has no start. */
fun countdown(start: LocalDate?, end: LocalDate?, today: LocalDate): String? {
    if (start == null) return null
    val until = ChronoUnit.DAYS.between(today, start)
    return when {
        until > 1 -> "in $until days"
        until == 1L -> "tomorrow"
        until == 0L -> "today"
        end != null && today <= end ->
            "day ${1 - until} of ${ChronoUnit.DAYS.between(start, end) + 1}"
        else -> null
    }
}

val ItemResult.title: String get() = (item?.label ?: detail).sentence()

/** What stands behind a finished item: its bookings, or the mark and its note. */
val ItemResult.because: String?
    get() = when (state) {
        ItemResult.State.DONE -> evidence.takeIf { it.isNotEmpty() }?.joinToString("; ") { it.headline() }
        ItemResult.State.NOT_NEEDED -> listOf("not needed", detail).filter { it.isNotBlank() }.joinToString(", ")
        ItemResult.State.HANDLED -> listOf("handled", detail).filter { it.isNotBlank() }.joinToString(", ")
        ItemResult.State.MISSING, ItemResult.State.UNKNOWN -> null
    }

/** What a partial mark already settled. */
fun settledLine(item: ChecklistItem, mark: Mark): String {
    val kind = if (mark.kind == Mark.Kind.NOT_NEEDED) "not needed" else "handled"
    val covered = when (item) {
        ChecklistItem.BEDS -> mark.covers.mapNotNull { text -> runCatching { LocalDate.parse(text) }.getOrNull() }
            .takeIf { it.isNotEmpty() }
            ?.let(::nightsText)
        ChecklistItem.CONNECTIONS -> mark.covers.takeIf { it.isNotEmpty() }?.joinToString("; ")
        else -> null
    }
    return listOfNotNull(kind, mark.note?.takeIf { it.isNotBlank() }, covered).joinToString(", ")
}

val ItemResult.State.word: String
    get() = when (this) {
        ItemResult.State.DONE -> "done"
        ItemResult.State.MISSING -> "missing"
        ItemResult.State.NOT_NEEDED -> "not needed"
        ItemResult.State.HANDLED -> "handled"
        ItemResult.State.UNKNOWN -> "unknown"
    }

fun bookings(count: Int): String = if (count == 1) "1 booking" else "$count bookings"

fun TripView.dateLine(withYear: Boolean = false): String {
    val from = start
    val to = end
    val year = if (withYear) (from ?: to)?.let { " ${it.year}" }.orEmpty() else ""
    return when {
        from != null && to != null -> dayRange(from, to) + year
        from != null -> "from ${from.format(DAY_MONTH)}$year"
        to != null -> "until ${to.format(DAY_MONTH)}$year"
        else -> "no dates yet"
    }
}

/** A live booking whose dates miss the trip even with a day of slack on each end. */
fun Reservation.outsideTrip(tripStart: LocalDate?, tripEnd: LocalDate?): Boolean {
    if (standing != null || tripStart == null || tripEnd == null) return false
    val span = effective().dateSpan ?: return false
    val first = tripStart.minusDays(1)
    val last = tripEnd.plusDays(1)
    return span.endInclusive < first || span.start > last
}

/** `21 Nov 08:00` for a timed leg, `21–24 Nov` for a stay; with [withYear], `21 Nov 2026 08:00` and `21–24 Nov 2026`. */
fun Reservation.whenLine(withYear: Boolean = false): String {
    val parsed = effective().parsed
    val from = parsed.start
    val to = parsed.end
    return when {
        from == null && to == null -> "no date"
        from != null && to != null && from.date != to.date -> stayRange(from.date, to.date, withYear)
        else -> (from ?: to)!!.let {
            if (it.precision == Precision.DATETIME) it.value.format(if (withYear) YEAR_DAY_TIME else DAY_TIME)
            else it.date.format(if (withYear) YEAR_DAY_MONTH else DAY_MONTH)
        }
    }
}

private fun stayRange(first: LocalDate, last: LocalDate, withYear: Boolean): String = when {
    !withYear -> dayRange(first, last)
    first.year == last.year -> "${dayRange(first, last)} ${last.year}"
    else -> "${first.format(YEAR_DAY_MONTH)}–${last.format(YEAR_DAY_MONTH)}"
}

private fun String.sentence(): String = replaceFirstChar { it.titlecase(Locale.ROOT) }

private const val NAMED_RUNS = 2
internal val MONTH_PREFIX = Regex("""^\d{4}-\d{2} """)
private val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val YEAR_DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val YEAR_DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH)
private val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
