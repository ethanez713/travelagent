package cli

import ledger.CandidateQuery
import ledger.label
import ledger.Dashboard
import ledger.InboxItem
import ledger.ItemResult
import ledger.Ledger
import ledger.oneLine
import ledger.TripView
import scan.ParseQueue
import scan.ScanSummary
import java.time.format.DateTimeFormatter

/**
 * What a scan found, and the dashboard the phone will show. The dashboard text lands in chat
 * transcripts, so it names providers, service numbers, places and dates, and never a
 * confirmation code, a natural key or a message id.
 */
object Report {

    private val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

    fun scan(summary: ScanSummary): String = buildString {
        appendLine("Scan  ${summary.account}")
        if (summary.manualQueue) {
            appendLine("  ${summary.enumerated} message(s) carry ${CandidateQuery.MANUAL_LABEL}")
            appendLine("  each becomes a row whatever the scorer makes of it — you labelled it")
        } else if (summary.incremental) {
            appendLine("  ${summary.enumerated} new message(s) since last sync")
        } else {
            appendLine("  ${summary.enumerated} message(s) matched the candidate query")
        }
        if (summary.alreadySeen > 0) {
            appendLine("  ${summary.alreadySeen} already ingested by an earlier scan, skipped")
        }
        appendLine("  ${summary.fetched} fetched")
        appendLine("  ${summary.productive} yielded a reservation")
        if (summary.unreadable > 0) {
            appendLine("  ${summary.unreadable} matched but yielded nothing — L1 reads vendor markup only,")
            appendLine("     and most hotel confirmations carry none")
        }
        if (summary.brokenDetectors.isNotEmpty()) {
            val byDetector = summary.brokenDetectors.groupingBy { it }.eachCount()
                .entries.sortedByDescending { it.value }
            appendLine()
            appendLine("  !! ${summary.brokenDetectors.size} message(s) were recognised and could not be read.")
            appendLine("     A rule that recognises its vendor and recovers nothing has broken.")
            byDetector.forEach { (detector, count) -> appendLine("       $count  $detector") }
            appendLine("     The messages are saved under ${ParseQueue.DEFAULT_PATH} for repair.")
            appendLine()
        }
        if (summary.failures.isNotEmpty()) {
            appendLine("  ${summary.failures.size} could not be fetched or parsed:")
            summary.failures.take(5).forEach { appendLine("     ${it.lineSequence().first().take(551)}") }
            if (summary.failures.size > 5) appendLine("     … and ${summary.failures.size - 5} more")
        }
    }

    fun dashboard(ledger: Ledger, view: Dashboard): String = buildString {
        val home = ledger.settings.homePlaces.joinToString(", ")
        appendLine(if (home.isEmpty()) "Home:" else "Home: $home")
        appendLine("UPCOMING")
        view.upcoming.forEach { trip ->
            appendLine(upcoming(trip))
            trip.checklist.items.forEach { appendLine(check(it)) }
        }
        appendLine("INBOX  ${view.inbox.size}")
        view.inbox.forEach { item ->
            appendLine("  ${inbox(item)}")
        }
        appendLine("UNREAD TRAVEL EMAIL  ${view.unreadCount}")
        appendLine("PAST")
        view.past.forEach { appendLine(past(it)) }
    }

    private fun upcoming(trip: TripView): String {
        val start = trip.start?.toString() ?: "?"
        val end = trip.end?.toString() ?: "?"
        val name = when {
            trip.suggested -> "${trip.trip.name} (suggested)"
            trip.draft -> "${trip.trip.name} (draft)"
            else -> trip.trip.name
        }
        return "  $start → $end   $name   ${trip.done} of ${trip.total}"
    }

    private fun past(trip: TripView): String {
        val start = trip.start?.format(MONTH_DAY) ?: "?"
        val end = trip.end?.format(MONTH_DAY) ?: "?"
        val count = trip.members.size
        val bookings = if (count == 1) "booking" else "bookings"
        return "  ${trip.trip.name}   $start → $end   $count $bookings"
    }

    private fun check(result: ItemResult): String {
        val state = when (result.state) {
            ItemResult.State.MISSING -> "MISSING"
            ItemResult.State.DONE -> "done"
            ItemResult.State.UNKNOWN -> "unknown"
            ItemResult.State.NOT_NEEDED -> "not needed"
            ItemResult.State.HANDLED -> "handled"
        }
        val label = result.item?.label ?: result.detail
        val rest = when {
            result.item == null -> ""
            result.evidence.isNotEmpty() -> result.evidence.joinToString("; ") { it.oneLine() }
            else -> result.detail
        }
        val columns = "${state.padEnd(8)} ${label.padEnd(16)}"
        return if (rest.isBlank()) "    ${columns.trimEnd()}" else "    $columns $rest"
    }

    private fun inbox(item: InboxItem): String = when (item) {
        is InboxItem.File -> {
            val where = item.proposed?.let { trip ->
                when {
                    item.proposedIsSuggested -> "${trip.name} (suggested)"
                    item.proposedIsDraft -> "${trip.name} (draft)"
                    else -> trip.name
                }
            } ?: "?"
            "${item.reservation.oneLine()}  → $where"
        }
        is InboxItem.Change ->
            "${item.candidate.reason.wire}  ${item.older.oneLine()}  →  ${item.newer.oneLine()}"
    }
}
