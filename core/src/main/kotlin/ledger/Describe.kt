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
    return listOfNotNull(who.takeIf { it.isNotEmpty() }, route).joinToString(" ")
}

val ChecklistItem.label: String
    get() = when (this) {
        ChecklistItem.GETTING_THERE -> "getting there"
        ChecklistItem.GETTING_BACK -> "getting back"
        ChecklistItem.BEDS -> "a bed every night"
        ChecklistItem.CONNECTIONS -> "connections"
        ChecklistItem.GETTING_AROUND -> "getting around"
    }

/** `Tokyo Narita (NRT)` → `NRT`; `New York, NY - Moynihan Train Hall` → `New York, NY`. */
private fun shortPlace(name: String?): String? {
    val text = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    CODE.find(text)?.groupValues?.get(1)?.let { return it.uppercase(Locale.ROOT) }
    if (text.length == 3 && text.all { it.isLetter() }) return text.uppercase(Locale.ROOT)
    return text.substringBefore(" - ").trim()
}

private val CODE = Regex("""\(([A-Za-z]{3})\)""")

/** A stored name opens with its month (`2026-11 Pacific Northwest`); beside a date line that is noise. */
val Trip.displayName: String
    get() = MONTH_PREFIX.replaceFirst(name, "").ifBlank { name }

/** The trailing text of a checklist row: what is absent, in as few words as say it. */
val ItemResult.brief: String
    get() = if (nights.isEmpty()) detail else nightRanges(nights)

/** `4 nights · 21–23 Nov, 27 Nov` — consecutive nights collapse, and two ranges are named. */
fun nightRanges(nights: List<LocalDate>): String {
    val sorted = nights.sorted()
    val runs = mutableListOf<Pair<LocalDate, LocalDate>>()
    for (night in sorted) {
        val last = runs.lastOrNull()
        if (last != null && last.second.plusDays(1) == night) runs[runs.size - 1] = last.first to night
        else runs += night to night
    }
    val named = runs.take(NAMED_RUNS).joinToString(", ") { (first, last) -> dayRange(first, last) }
    val more = if (runs.size > NAMED_RUNS) ", +${runs.size - NAMED_RUNS} more" else ""
    val count = if (sorted.size == 1) "1 night" else "${sorted.size} nights"
    return "$count · $named$more"
}

/** `21–23 Nov`, `21 Nov–2 Dec`, `27 Nov`. */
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

private const val NAMED_RUNS = 2
private val MONTH_PREFIX = Regex("""^\d{4}-\d{2} """)
private val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
