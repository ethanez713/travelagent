package scan

import ledger.Reservation

/** What one pass read, and what to store once its bookings are safely in the ledger. */
data class ScanSummary(
    val account: String,
    val source: Source,
    val enumerated: Int,
    /** Messages skipped because an earlier scan already read them. */
    val alreadySeen: Int = 0,
    val fetched: Int,
    /** Messages that yielded at least one reservation. */
    val productive: Int,
    /** Messages read without error that yielded no reservation. */
    val unreadable: Int,
    /** One line for each message that could not be fetched or crashed the reader. */
    val failures: List<String>,
    /** How many of those the next scan has to try again. */
    val unfetched: Int = 0,
    /** Detectors that recognised a message and read nothing from it — a rule has broken. */
    val brokenDetectors: List<String> = emptyList(),
    val reservations: List<Reservation>,
    /** Stub rows for messages that scored as travel and yielded nothing. */
    val stubs: List<Reservation> = emptyList(),
    /** `account|messageId` keys you labelled that no rule could parse. */
    val flagged: Set<String> = emptySet(),
    /** Messages found and left for another pass because this one was full. */
    val remaining: Int = 0,
    val commit: ScanCommit = ScanCommit(),
) {
    enum class Source { CANDIDATE_QUERY, HISTORY, UNREAD_MAIL }
}

/**
 * The scan's own bookkeeping, handed back rather than written. Storing it before the ledger is
 * saved would mark mail as read whose bookings an interruption then loses.
 */
data class ScanCommit(
    val processed: List<String> = emptyList(),
    /** Null while anything before it is still unread, so the next scan starts from the old one. */
    val cursor: String? = null,
)
