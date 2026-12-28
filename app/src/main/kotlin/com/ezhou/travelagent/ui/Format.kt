package com.ezhou.travelagent.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.ezhou.travelagent.ScanState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import ledger.BookingStatus
import ledger.Cities
import ledger.Dashboard
import ledger.EditableField
import ledger.InboxItem
import ledger.ItemResult
import ledger.Reservation
import ledger.ReservationType
import ledger.ScanNews
import ledger.TripClusterer
import ledger.TripView
import ledger.clockText
import ledger.dayText
import ledger.isOpen
import ledger.openWords
import ledger.spanText
import ledger.title
import ledger.word
import ledger.because
import ledger.brief

val LocalToday = staticCompositionLocalOf<LocalDate> { error("no day") }
val LocalCities = staticCompositionLocalOf<Cities> { error("no cities") }

val Today: LocalDate @Composable @ReadOnlyComposable get() = LocalToday.current
val PlaceNames: Cities @Composable @ReadOnlyComposable get() = LocalCities.current

/**
 * A suggested trip is rebuilt, with a fresh id, each time the dashboard is; its name is what
 * holds still. Keeping it stores the trip under the id it was shown with.
 */
val TripView.key: String get() = if (suggested) SUGGESTED + trip.name else trip.id

fun Dashboard.trip(key: String): TripView? {
    val all = upcoming + past
    return all.firstOrNull { it.key == key || it.trip.id == key }
}

/** The trips a booking can be put on. */
val Dashboard.tripsToFileOn: List<TripView> get() = (upcoming + past).filter { !it.suggested && !it.draft }

fun TripView.suggestion() = TripClusterer.Suggestion(trip, members)

val InboxItem.key: String
    get() = when (this) {
        is InboxItem.File -> reservation.reservationId
        is InboxItem.Change -> older.reservationId + "|" + newer.reservationId
    }

val ItemResult.id: String get() = item?.name ?: customId.orEmpty()

val ItemResult.isMarked: Boolean
    get() = item != null && (state == ItemResult.State.NOT_NEEDED || state == ItemResult.State.HANDLED)

/** An item and its state in words, for a screen reader where the screen has an icon and a colour. */
fun ItemResult.spoken(): String = when {
    item == null -> "$title, ${if (isOpen) "to do" else "done"}"
    isOpen -> listOf(title, if (state == ItemResult.State.UNKNOWN) "unclear" else "missing", brief).filter { it.isNotBlank() }.joinToString(", ")
    state == ItemResult.State.DONE -> listOfNotNull(title, state.word, because).joinToString(", ")
    else -> listOfNotNull(title, because ?: state.word).joinToString(", ")
}

/** What is still open on a trip, in the words its own row uses. */
fun TripView.openLine(): String = checklist.items.mapNotNull { openWords(it) }.joinToString(", ")

fun nights(count: Int): String = if (count == 1) "1 night" else "$count nights"

fun mails(count: Int): String = if (count == 1) "1 mail" else "$count mails"

val ReservationType.label: String
    get() = when (this) {
        ReservationType.FLIGHT -> "Flight"
        ReservationType.RAIL -> "Train"
        ReservationType.BUS -> "Bus"
        ReservationType.FERRY -> "Ferry"
        ReservationType.LODGING -> "Hotel"
        ReservationType.CAR -> "Car"
        ReservationType.EVENT -> "Event"
        ReservationType.DINING -> "Dining"
        ReservationType.ACTIVITY -> "Activity"
        ReservationType.OTHER -> "Other"
    }

val BookingStatus.label: String get() = wire.replaceFirstChar { it.uppercase() }

fun EditableField.label(type: ReservationType): String = when (this) {
    EditableField.TITLE -> "Title"
    EditableField.TYPE -> "Type"
    EditableField.STATUS -> "Status"
    EditableField.START -> when {
        type == ReservationType.LODGING -> "Check-in"
        type == ReservationType.CAR -> "Pick-up"
        type.isLeg -> "Departs"
        else -> "Starts"
    }
    EditableField.END -> when {
        type == ReservationType.LODGING -> "Check-out"
        type == ReservationType.CAR -> "Drop-off"
        type.isLeg -> "Arrives"
        else -> "Ends"
    }
    EditableField.FROM -> when {
        type == ReservationType.CAR -> "Pick-up at"
        type.isLeg -> "From"
        else -> "Where"
    }
    EditableField.TO -> when {
        type == ReservationType.CAR -> "Drop-off at"
        type.isLeg -> "To"
        else -> "City"
    }
    EditableField.CONFIRMATION -> "Confirmation"
    EditableField.PROVIDER -> "Provider"
}

fun rangeText(start: LocalDate?, end: LocalDate?, today: LocalDate): String = when {
    start != null && end != null -> spanText(minOf(start, end), maxOf(start, end), today)
    else -> (start ?: end)?.dayText(today).orEmpty()
}

fun Instant.localDate(): LocalDate = atZone(ZoneId.systemDefault()).toLocalDate()

/** When the mail arrived. Not a trip date. */
fun Instant.receivedText(today: LocalDate): String = localDate().dayText(today)

fun Reservation.sourceText(today: LocalDate): String? = origin?.let { mail ->
    listOfNotNull(mail.senderDomain, mail.receivedAt.receivedText(today)).joinToString(", ")
}

/** `09:00` today, `Sat 26 Dec` any other day. */
fun ScanNews.stamp(today: LocalDate): String {
    val zoned = at.atZone(ZoneId.systemDefault())
    return if (zoned.toLocalDate() == today) zoned.toLocalDateTime().clockText() else zoned.toLocalDate().dayText(today)
}

private fun ScanNews.fullStamp(today: LocalDate): String {
    val zoned = at.atZone(ZoneId.systemDefault())
    return "${zoned.toLocalDate().dayText(today)}, ${zoned.toLocalDateTime().clockText()}"
}

fun lastScanText(news: ScanNews?, today: LocalDate): String =
    if (news == null) "not scanned yet" else "last scan ${news.fullStamp(today)}"

/** The scan in one line: what it is doing, why it failed, or what the last one found. */
fun scanStatus(scan: ScanState, news: ScanNews?, today: LocalDate): String = when {
    scan == ScanState.WaitingForNetwork -> "Waiting for network"
    scan is ScanState.Running -> if (scan.total > 0) "Reading ${scan.fetched} of ${scan.total} mails" else "Reading Gmail"
    scan is ScanState.Failed -> scan.message
    news != null -> "Scanned ${news.fullStamp(today)}, ${news.freshText()}"
    scan == ScanState.Stopped -> "Scan stopped"
    else -> "Not scanned yet"
}

fun ScanNews.freshText(): String = if (reservationIds.isEmpty()) "nothing new" else "${reservationIds.size} new"

/** Nearer trips read warmer, so a list of countdowns can be scanned without reading it. */
@Composable
fun countdownColor(view: TripView): Color {
    val start = view.start ?: return Colors.muted
    val days = ChronoUnit.DAYS.between(Today, start)
    return when {
        days <= 30 -> Colors.soon
        days <= 60 -> Colors.link
        days <= 90 -> Colors.ok
        days <= 180 -> Colors.link
        else -> Colors.muted
    }
}

private const val SUGGESTED = "suggested:"
