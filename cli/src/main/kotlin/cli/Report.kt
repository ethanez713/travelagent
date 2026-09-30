package cli

import ledger.BookingStatus
import ledger.CandidateQuery
import ledger.Phase1Readiness
import ledger.ProviderDirectory
import ledger.ReviewQueue
import ledger.Requirement
import ledger.Reservation
import ledger.Trip
import ledger.TripReadiness
import scan.ParseQueue
import scan.ScanSummary
import java.time.LocalDate

/**
 * Scaffold, per SPEC.md S10 — the presentation layer is a later design pass and this exists to
 * exercise the capability.
 *
 * It reports **what it checked**, not a verdict. The slice's existence test is materially weaker
 * than the readiness engine it stands in for, and papering over that would make its one output
 * untrustworthy in exactly the way the spec spends P1 avoiding.
 */
object Report {

    private const val CHECK_INDENT = "  "
    private val EVIDENCE_INDENT = " ".repeat(CHECK_INDENT.length + 18)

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

    fun ledger(
        trips: List<Trip>,
        reservations: List<Reservation>,
        unreadable: Int?,
        today: LocalDate,
        includePast: Boolean,
    ): String = buildString {
        val shown = trips.filter { includePast || it.endDate == null || !it.endDate!!.isBefore(today) }

        if (trips.isEmpty()) {
            appendLine("No trips yet. Add a row to the Trips tab: a name, a start date and an end date.")
            return@buildString
        }
        if (shown.isEmpty()) {
            appendLine("No upcoming trips. ${trips.size} trip(s) have already ended — pass --all to include them.")
            return@buildString
        }

        shown.forEach { trip ->
            append(trip(Phase1Readiness.evaluate(trip, reservations)))
            appendLine()
        }

        val unassigned = reservations.count { it.tripName == null }
        if (unassigned > 0) {
            appendLine("Unassigned  $unassigned reservation(s) overlap no trip's dates")
        }
        if (unreadable != null && unreadable > 0) {
            appendLine("$unreadable message(s) looked like travel and could not be read. Counted across the")
            appendLine("whole ledger rather than per trip, because an unread message has no dates to place it by.")
        }
        appendLine()
        append(caveats())
    }

    /**
     * Grouped by what you would do, not by how the row was derived: a confident parse is a
     * bulk accept, a heuristic one is worth opening, and an unread message is a rule waiting to
     * be written (SPEC.md §04).
     */
    fun review(queue: ReviewQueue, providers: ProviderDirectory): String = buildString {
        if (queue.size == 0) {
            appendLine("Nothing awaiting review.")
            return@buildString
        }

        section("Accept in bulk", queue.confident,
            "parsed from a machine format; nothing to open")
        section("Worth opening", queue.needsCheck,
            "a reading of prose or a partial parse — source_link is on the row")
        section("Scored as travel, read as nothing", queue.unreadable,
            "each one is a message an L5 rule would recover")

        if (queue.merges.isNotEmpty()) {
            appendLine("Merge candidates  ${queue.merges.size}")
            appendLine("  Two rows that may be one booking. Resolved by merging or by keeping both;")
            appendLine("  the tool never merges on its own.")
            queue.merges.forEach { appendLine("    ${it.reason.wire.padEnd(18)}${it.evidence}") }
            appendLine()
        }

        if (queue.ruleCandidates.isNotEmpty()) {
            appendLine("Write a rule for  (vendors whose mail is travel and is not being read)")
            queue.ruleCandidates.take(10).forEach { candidate ->
                val name = providers.providers
                    .firstOrNull { it.providerId == candidate.providerId }?.displayName
                    ?: candidate.providerId
                appendLine("  ${candidate.total.toString().padStart(4)}  ${name.padEnd(28)}" +
                    "${candidate.unreadable} unread, ${candidate.partial} partial")
            }
        }
    }

    private fun StringBuilder.section(heading: String, rows: List<Reservation>, note: String) {
        if (rows.isEmpty()) return
        appendLine("$heading  ${rows.size}")
        appendLine("  $note")
        rows.take(20).forEach { appendLine("    ${describe(it)}") }
        if (rows.size > 20) appendLine("    … and ${rows.size - 20} more")
        appendLine()
    }

    fun trip(readiness: TripReadiness): String = buildString {
        val trip = readiness.trip
        val dates = listOfNotNull(trip.startDate, trip.endDate)
            .joinToString(" → ").ifEmpty { "no dates set" }
        appendLine("${trip.name}   $dates   ${readiness.attached.size} reservation(s)")

        readiness.checks.forEach { check ->
            appendLine(CHECK_INDENT + label(check.requirement).padEnd(18) +
                check.state.wire.uppercase().padEnd(16) + check.note)
            check.evidence.forEach { appendLine(EVIDENCE_INDENT + describe(it)) }
        }

        val cancelled = readiness.cancelled
        if (cancelled.isNotEmpty()) {
            appendLine("  ${cancelled.size} cancelled reservation(s) attached here were ignored:")
            cancelled.forEach { appendLine("      ${describe(it)}") }
        }
    }

    private fun describe(r: Reservation): String = listOfNotNull(
        r.title.ifBlank { r.type.wire },
        r.start?.render()?.let { "departs $it" },
        r.parsed.confirmation?.let { "($it)" },
        "cancelled".takeIf { r.bookingStatus == BookingStatus.CANCELLED },
    ).joinToString(" ")

    private fun label(requirement: Requirement) = when (requirement) {
        Requirement.OUTBOUND_TRAVEL -> "outbound travel"
        Requirement.RETURN_TRAVEL -> "return travel"
        else -> requirement.wire.replace('_', ' ')
    }

    private fun caveats() = buildString {
        appendLine("This checked whether a non-cancelled travel reservation is dated near each end of")
        appendLine("each trip. It did not check:")
        Phase1Readiness.notChecked.forEach { appendLine("  • $it") }
    }
}
