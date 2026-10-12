package com.ezhou.travelagent.ui

import androidx.work.WorkInfo
import com.ezhou.travelagent.ScanWorker
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import ledger.Dashboard
import ledger.DateText
import ledger.InboxItem
import ledger.ItemResult
import ledger.Ledger
import ledger.Precision
import ledger.ScanNews
import ledger.TripClusterer
import ledger.TripView
import ledger.WallTime
import ledger.headline
import ledger.usDate
import ledger.usLine
import ledger.usWhen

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

fun InboxItem.File.proposalLine(): String =
    reservation.usWhen() + " → " + (proposed?.name ?: "no trip yet")

fun InboxItem.headline(): String = when (this) {
    is InboxItem.File -> reservation.headline()
    is InboxItem.Change -> "Change · " + newer.headline()
}

fun parseDate(text: String): LocalDate? = DateText.date(text, LocalDate.now())

fun parseTime(text: String): WallTime? = DateText.wallTime(text, LocalDate.now())

/** The date a field already holds, or today when it does not parse. */
fun typedDate(text: String): LocalDate = parseTime(text)?.date ?: parseDate(text) ?: LocalDate.now()

fun LocalDate.spoken(): String = "${format(WEEKDAY)} ${usDate()}"

fun WallTime.spoken(): String =
    if (precision == Precision.DATETIME) "${date.spoken()} ${value.format(CLOCK)}" else date.spoken()

const val DATE_ERROR = "Not a date. Try 11/21/26"
const val TIME_ERROR = "Not a date. Try 11/21/26 8:00am"

fun scanStatus(scan: WorkInfo?, news: ScanNews? = null): String {
    when (scan?.state) {
        WorkInfo.State.ENQUEUED -> return "Waiting for network…"
        WorkInfo.State.RUNNING -> {
            val fetched = scan.progress.getInt(ScanWorker.KEY_FETCHED, 0)
            val total = scan.progress.getInt(ScanWorker.KEY_TOTAL, 0)
            return if (total > 0) "Scanning… $fetched of $total messages" else "Scanning…"
        }
        WorkInfo.State.FAILED -> return scan.outputData.getString(ScanWorker.KEY_ERROR) ?: "Scan failed"
        else -> Unit
    }
    news?.let { return it.finishedLine() }
    return when (scan?.state) {
        null -> "Not scanned since the app was installed"
        WorkInfo.State.SUCCEEDED -> when (val found = scan.outputData.getInt(ScanWorker.KEY_FOUND, 0)) {
            0 -> "Last scan found nothing new"
            1 -> "Last scan read 1 booking email"
            else -> "Last scan read $found booking emails"
        }
        WorkInfo.State.BLOCKED, WorkInfo.State.CANCELLED -> "Scan stopped"
        else -> "Not scanned since the app was installed"
    }
}

private fun ScanNews.finishedLine(): String {
    val zoned = at.atZone(ZoneId.systemDefault())
    val stamp = "${zoned.toLocalDate().usDate()} ${zoned.toLocalTime().format(CLOCK)}"
    val fresh = when (val count = reservationIds.size) {
        0 -> "nothing new"
        1 -> "1 new booking"
        else -> "$count new bookings"
    }
    return "Last scan $stamp · $fresh"
}

val WorkInfo?.isRunning: Boolean
    get() = this?.state == WorkInfo.State.RUNNING || this?.state == WorkInfo.State.ENQUEUED

private const val SUGGESTED = "suggested:"

private val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/** When the mail arrived. Not a trip date. */
fun Instant.receivedDate(): String = atZone(ZoneId.systemDefault()).toLocalDate().usDate()

fun Instant.receivedLabel(): String = "Received ${receivedDate()}"

fun InboxItem.leadType() = when (this) {
    is InboxItem.File -> reservation.effective().type
    is InboxItem.Change -> newer.effective().type
}

fun InboxItem.metaLine(): String = when (this) {
    is InboxItem.File -> proposalLine()
    is InboxItem.Change -> "replaces " + older.usLine()
}
