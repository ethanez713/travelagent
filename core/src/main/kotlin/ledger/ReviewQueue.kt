package ledger

/**
 * A vendor whose mail is repeatedly travel and repeatedly not fully read — the answer to
 * "write a rule for this", which `Ignored Senders` deliberately cannot give (SPEC.md §04).
 */
data class RuleCandidate(val providerId: String, val unreadable: Int, val partial: Int) {
    val total: Int get() = unreadable + partial
}

/**
 * What the ledger is waiting on you for, per SPEC.md §04 "One funnel".
 *
 * Every outcome of ingest is already a row in the sheet; this groups them by what you would
 * actually do about each, which is not the same axis as how the row was derived. A confident
 * parse and a heuristic one are both untriaged and only one of them is worth opening.
 *
 * Merge candidates are **derived, never stored**. Recomputing them from the rows means a merge
 * you performed by hand simply stops being raised, where a stored queue would have to be told.
 */
data class ReviewQueue(
    /** Parsed from a machine format. Accept in bulk without opening anything. */
    val confident: List<Reservation>,
    /** A reading of prose or a partial parse. Worth opening the mail behind it. */
    val needsCheck: List<Reservation>,
    /** Scored as travel, read as nothing. The queue that ranks the next L5 rule. */
    val unreadable: List<Reservation>,
    val merges: List<MergeCandidate>,
    val ruleCandidates: List<RuleCandidate>,
) {
    val size: Int get() = confident.size + needsCheck.size + unreadable.size + merges.size

    companion object {
        fun of(reservations: List<Reservation>): ReviewQueue {
            val untriaged = reservations.filter { it.triageState == TriageState.UNTRIAGED }
            val byConfidence = untriaged.groupBy { it.parsed.parseConfidence }

            return ReviewQueue(
                confident = byConfidence[ParseConfidence.CONFIRMED].orEmpty(),
                needsCheck = byConfidence[ParseConfidence.REVIEW].orEmpty(),
                unreadable = byConfidence[ParseConfidence.UNPARSED].orEmpty(),
                merges = merges(reservations),
                ruleCandidates = ruleCandidates(untriaged),
            )
        }

        /** Every pair once, so one relationship is one item in the queue rather than two. */
        private fun merges(reservations: List<Reservation>): List<MergeCandidate> =
            reservations.flatMapIndexed { index, row ->
                SoftMatch.candidates(row, reservations.subList(0, index))
            }

        private fun ruleCandidates(untriaged: List<Reservation>): List<RuleCandidate> = untriaged
            .filter { it.parsed.parseConfidence in RULE_WORTHY }
            .groupBy { it.providerId }
            .mapNotNull { (providerId, rows) ->
                if (providerId == null) null else RuleCandidate(
                    providerId,
                    unreadable = rows.count { it.parsed.parseConfidence == ParseConfidence.UNPARSED },
                    partial = rows.count { it.parsed.parseConfidence == ParseConfidence.REVIEW },
                )
            }
            .sortedWith(compareByDescending<RuleCandidate> { it.total }.thenBy { it.providerId })

        private val RULE_WORTHY = setOf(ParseConfidence.UNPARSED, ParseConfidence.REVIEW)
    }
}
