package ledger

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val ItemResult.isOpen: Boolean
    get() = state == ItemResult.State.MISSING || state == ItemResult.State.UNKNOWN

/** One word for a checklist item, where its icon is beside it. */
val ChecklistItem.shortLabel: String
    get() = when (this) {
        ChecklistItem.GETTING_THERE -> "There"
        ChecklistItem.GETTING_BACK -> "Back"
        ChecklistItem.BEDS -> "Beds"
        ChecklistItem.CONNECTIONS -> "Links"
        ChecklistItem.GETTING_AROUND -> "Around"
    }

/** What an open item says beside its icon on a trip; null when another item already says it. */
fun TripView.openWords(result: ItemResult): String? {
    if (!result.isOpen) return null
    val unclear = result.state == ItemResult.State.UNKNOWN
    return when (result.item) {
        ChecklistItem.GETTING_THERE -> if (unclear) "out unclear" else "out"
        ChecklistItem.GETTING_BACK -> if (unclear) "back unclear" else "back"
        ChecklistItem.BEDS -> if (unclear) "beds unclear" else bedWords(result.nights)
        ChecklistItem.CONNECTIONS -> when {
            unclear -> "links unclear"
            // With no travel at all, getting there and back are already asked for.
            result.gaps.isEmpty() -> null
            else -> breaks(result.gaps.size)
        }
        ChecklistItem.GETTING_AROUND -> "no car"
        null -> null
    }
}

private fun TripView.bedWords(nights: List<LocalDate>): String {
    val single = nights.singleOrNull()
    val run = nightRuns(nights).singleOrNull()
    return when {
        single != null -> "no bed ${single.format(WEEKDAY_NUMBER)}"
        run == null || (nights.size == nightCount && item(ChecklistItem.GETTING_THERE)?.isOpen == true) ->
            "${nights.size} nights"
        else -> "no bed ${run.first.dayOfMonth} to ${run.second.dayOfMonth}"
    }
}

/** What a checklist row reads at its end: how much of the item is settled, or by what. */
fun TripView.cellText(result: ItemResult): String = when (result.state) {
    ItemResult.State.UNKNOWN -> "unclear"
    ItemResult.State.NOT_NEEDED -> "not needed"
    ItemResult.State.HANDLED -> "handled"
    ItemResult.State.DONE -> when (result.item) {
        ChecklistItem.BEDS -> if (nightCount == 0) "none" else "$nightCount of $nightCount"
        ChecklistItem.CONNECTIONS -> "OK"
        else -> result.evidence.firstNotNullOfOrNull { it.service } ?: "booked"
    }
    ItemResult.State.MISSING -> when (result.item) {
        ChecklistItem.BEDS -> "${nightCount - result.nights.size} of $nightCount"
        ChecklistItem.CONNECTIONS -> if (result.gaps.isEmpty()) "none" else breaks(result.gaps.size)
        ChecklistItem.GETTING_AROUND -> "no car"
        else -> "none"
    }
}

private fun breaks(count: Int) = if (count == 1) "1 break" else "$count breaks"

private val WEEKDAY_NUMBER: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)
