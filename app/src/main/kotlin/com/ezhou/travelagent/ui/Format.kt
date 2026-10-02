package com.ezhou.travelagent.ui

import androidx.work.WorkInfo
import com.ezhou.travelagent.ScanWorker
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import ledger.Dashboard
import ledger.InboxItem
import ledger.ItemResult
import ledger.Ledger
import ledger.Precision
import ledger.Reservation
import ledger.TripClusterer
import ledger.TripView
import ledger.dayRange
import ledger.headline
import ledger.label
import ledger.oneLine

typealias Act = ((Ledger) -> Ledger) -> Unit

/**
 * A suggested trip is rebuilt, with a fresh id, each time the dashboard is; its name is what
 * holds still, and keeping it stores a trip under that same name.
 */
val TripView.key: String get() = if (suggested) SUGGESTED + trip.name else trip.id

fun Dashboard.trip(key: String): TripView? {
    val all = upcoming + past
    return all.firstOrNull { it.key == key } ?: all.firstOrNull { SUGGESTED + it.trip.name == key }
}

fun TripView.suggestion() = TripClusterer.Suggestion(trip, members)

val InboxItem.key: String
    get() = when (this) {
        is InboxItem.File -> reservation.reservationId
        is InboxItem.Change -> older.reservationId + "|" + newer.reservationId
    }

val ItemResult.id: String get() = item?.name ?: customId.orEmpty()

val ItemResult.isOpen: Boolean
    get() = state == ItemResult.State.MISSING || state == ItemResult.State.UNKNOWN

val ItemResult.isMarked: Boolean
    get() = item != null && (state == ItemResult.State.NOT_NEEDED || state == ItemResult.State.HANDLED)

val ItemResult.title: String get() = (item?.label ?: detail).sentence()

/** What stands behind a finished item: its bookings, or the mark and its note. */
val ItemResult.because: String?
    get() = when (state) {
        ItemResult.State.DONE -> evidence.takeIf { it.isNotEmpty() }?.joinToString("; ") { it.oneLine() }
        ItemResult.State.NOT_NEEDED -> listOf("not needed", detail).filter { it.isNotBlank() }.joinToString(" · ")
        ItemResult.State.HANDLED -> listOf("handled", detail).filter { it.isNotBlank() }.joinToString(" · ")
        ItemResult.State.MISSING, ItemResult.State.UNKNOWN -> null
    }

fun String.sentence(): String = replaceFirstChar { it.titlecase(Locale.ROOT) }

fun bookings(count: Int): String = if (count == 1) "1 booking" else "$count bookings"

fun TripView.dateLine(withYear: Boolean = false): String {
    val from = start
    val to = end
    val year = if (withYear) (from ?: to)?.let { " ${it.year}" }.orEmpty() else ""
    return when {
        from != null && to != null -> dayRange(from, to) + year
        from != null -> "from ${from.format(DAY)}$year"
        to != null -> "until ${to.format(DAY)}$year"
        else -> "no dates yet"
    }
}

fun TripView.longDateLine(): String {
    val from = start
    val to = end
    return when {
        from != null && to != null && from != to -> "${from.format(WEEKDAY)} – ${to.format(WEEKDAY)} ${to.year}"
        from != null -> "${from.format(WEEKDAY)} ${from.year}"
        to != null -> "until ${to.format(WEEKDAY)} ${to.year}"
        else -> "no dates yet"
    }
}

/** `21 Nov 08:00` for a timed leg, `21–24 Nov` for a stay. */
fun Reservation.whenLine(): String {
    val parsed = effective().parsed
    val from = parsed.start
    val to = parsed.end
    return when {
        from == null && to == null -> "no date"
        from != null && to != null && from.date != to.date -> dayRange(from.date, to.date)
        else -> (from ?: to)!!.let {
            if (it.precision == Precision.DATETIME) it.value.format(DAY_TIME) else it.date.format(DAY)
        }
    }
}

fun InboxItem.File.proposalLine(): String =
    reservation.whenLine() + " → " + (proposed?.name ?: "no trip yet")

fun InboxItem.headline(): String = when (this) {
    is InboxItem.File -> reservation.headline()
    is InboxItem.Change -> "Change · " + newer.headline()
}

fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text.trim()) }.getOrNull()

fun scanStatus(scan: WorkInfo?): String = when (scan?.state) {
    null -> "Not scanned since the app was installed"
    WorkInfo.State.ENQUEUED -> "Waiting for network…"
    WorkInfo.State.RUNNING -> {
        val fetched = scan.progress.getInt(ScanWorker.KEY_FETCHED, 0)
        val total = scan.progress.getInt(ScanWorker.KEY_TOTAL, 0)
        if (total > 0) "Scanning… $fetched of $total messages" else "Scanning…"
    }
    WorkInfo.State.SUCCEEDED -> "Last scan read ${scan.outputData.getInt(ScanWorker.KEY_FOUND, 0)} booking emails"
    WorkInfo.State.FAILED -> scan.outputData.getString(ScanWorker.KEY_ERROR) ?: "Scan failed"
    WorkInfo.State.BLOCKED, WorkInfo.State.CANCELLED -> "Scan stopped"
}

val WorkInfo?.isRunning: Boolean
    get() = this?.state == WorkInfo.State.RUNNING || this?.state == WorkInfo.State.ENQUEUED

private const val SUGGESTED = "suggested:"
private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
private val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

fun InboxItem.leadType() = when (this) {
    is InboxItem.File -> reservation.effective().type
    is InboxItem.Change -> newer.effective().type
}

fun InboxItem.metaLine(): String = when (this) {
    is InboxItem.File -> proposalLine()
    is InboxItem.Change -> "replaces " + older.oneLine()
}
