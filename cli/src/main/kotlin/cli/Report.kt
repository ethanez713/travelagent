package cli

import ledger.CandidateQuery
import ledger.ChecklistItem
import ledger.Dashboard
import ledger.InboxItem
import ledger.ItemResult
import ledger.Ledger
import ledger.Reservation
import ledger.TripView
import scan.ParseQueue
import scan.ScanSummary
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What a scan found, and the dashboard the phone will show. The dashboard text lands in chat
 * transcripts, so it names providers, service numbers, places and dates, and never a
 * confirmation code, a natural key or a message id.
 */
object Report {

    private val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
    private val CODE = Regex("""\(([A-Za-z]{3})\)""")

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
        val name = if (trip.suggested) "${trip.trip.name} (suggested)" else trip.trip.name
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
        val label = when (result.item) {
            ChecklistItem.GETTING_THERE -> "getting there"
            ChecklistItem.GETTING_BACK -> "getting back"
            ChecklistItem.BEDS -> "a bed every night"
            ChecklistItem.CONNECTIONS -> "connections"
            ChecklistItem.GETTING_AROUND -> "getting around"
            null -> result.detail
        }
        val rest = when {
            result.item == null -> ""
            result.evidence.isNotEmpty() -> result.evidence.joinToString("; ") { describe(it) }
            else -> result.detail
        }
        val columns = "${state.padEnd(8)} ${label.padEnd(16)}"
        return if (rest.isBlank()) "    ${columns.trimEnd()}" else "    $columns $rest"
    }

    private fun inbox(item: InboxItem): String = when (item) {
        is InboxItem.File -> {
            val where = item.proposed?.let { trip ->
                if (item.proposedIsSuggested) "${trip.name} (suggested)" else trip.name
            } ?: "?"
            "${describe(item.reservation)}  → $where"
        }
        is InboxItem.Change ->
            "${item.candidate.reason.wire}  ${describe(item.older)}  →  ${describe(item.newer)}"
    }

    private fun describe(reservation: Reservation): String {
        val parsed = reservation.effective().parsed
        val who = listOfNotNull(
            parsed.carrierCode?.trim()?.takeIf { it.isNotEmpty() }
                ?: parsed.provider?.trim()?.takeIf { it.isNotEmpty() },
            parsed.serviceNumber?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" ")
        val from = place(parsed.fromName)
        val to = place(parsed.toName)
        val route = when {
            from != null && to != null -> "$from→$to"
            else -> from ?: to
        }
        val date = (parsed.start ?: parsed.end)?.date?.toString()
        return listOfNotNull(who.takeIf { it.isNotEmpty() }, route, date)
            .joinToString(" ")
            .ifBlank { parsed.type.wire }
    }

    private fun place(name: String?): String? {
        val text = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        CODE.find(text)?.groupValues?.get(1)?.let { return it.uppercase(Locale.ROOT) }
        if (text.length == 3 && text.all { it.isLetter() }) return text.uppercase(Locale.ROOT)
        return text
    }
}
