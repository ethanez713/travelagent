package ledger

/** Everything known about a message before deciding whether it is worth a row. */
data class CandidateSignals(
    val senderDomain: String? = null,
    val subject: String? = null,
    val bodyText: String = "",
    /** schema.org markup was present but yielded no reservation — the strongest signal there is. */
    val hasUnparsedMarkup: Boolean = false,
    val hasCalendarPart: Boolean = false,
    val attachmentTypes: List<String> = emptyList(),
    val extractedReservations: Int = 0,
)

data class CandidateVerdict(
    val score: Int,
    val reasons: List<String>,
    val isCandidate: Boolean,
)

/**
 * Decides whether a message that produced no reservation is nonetheless travel, and so becomes
 * an `unparsed` + `untriaged` stub row.
 *
 * Deliberately greedy, because the two errors are not symmetric: a false positive is one row
 * you reject and a sender the app remembers, while a false negative is a booking you are never
 * told you are missing. Triage absorbs the first; nothing absorbs the second.
 *
 * Every signal is additive and named, so a surprising verdict is explained by its own output
 * rather than by reading this file.
 */
object CandidateScorer {

    /** Tuned against a real mailbox to land near twenty stub rows a week. */
    const val THRESHOLD = 4

    private val BOOKING_WORDS = anyWord(
        "itinerary", """boarding\s?pass""", "e-?ticket", "reservation", "confirmation", "confirmed",
        "booking", "check-?in", "check-?out", "receipt",
    )

    private val TRAVEL_NOUNS = anyWord(
        "flight", "airline", "airport", "terminal", "gate", "train", "rail", "platform", "coach",
        "ferry", "cruise", "hotel", "hostel", "apartment", "room", "stay", "night", "lodging",
        """rental\s?car""", "pick-?up", "drop-?off",
    )

    private val MARKETING = anyWord(
        "sale", "deal", "% ?off", "save up to", "fare alert", "earn", "points expire", "newsletter",
        "unsubscribe", "from only", "starting at", "last chance", "limited time", "promo", "survey",
        "review your",
    )

    private fun anyWord(vararg patterns: String) =
        Regex(patterns.joinToString("|", prefix = """\b(?:""", postfix = """)\b"""), RegexOption.IGNORE_CASE)

    /**
     * A booking reference stated next to its own label, not any code-shaped token.
     *
     * The label is matched case-insensitively and the reference is not: a booking reference is
     * upper case, and letting `IGNORE_CASE` reach the character class made it match ordinary
     * prose, so every retailer's "Confirmation: your order has shipped" scored as travel.
     */
    private val LABELLED_REFERENCE = Regex(
        """(?i:confirmation|booking|reservation|record locator|pnr)\s*""" +
            """(?i:number|code|ref\w*|#)?\s*[:#]\s*[A-Z0-9]{2,}[A-Z0-9-]{2,}""")

    /** `SFO → NRT`, `SFO-NRT`, `SFO to NRT` — three letters either side and nothing else. */
    private val ROUTE = Regex("""\b([A-Z]{3})\s*(?:→|->|–|-|to|/)\s*([A-Z]{3})\b""")

    private val FLIGHT_NUMBER = Regex("""\b([A-Z]{2}|[A-Z]\d|\d[A-Z])\s?\d{1,4}\b""")

    private val DATE_RANGE = Regex(
        """\b\d{1,2}[\s./-][A-Za-z]{3,9}[\s./-]?\d{0,4}\s*(?:→|->|–|-|to|until|—)\s*\d{1,2}[\s./-][A-Za-z]{3,9}""",
        RegexOption.IGNORE_CASE)

    fun score(signals: CandidateSignals, knownTravelSenders: Set<String> = emptySet()): CandidateVerdict {
        val reasons = mutableListOf<String>()
        var score = 0

        fun award(points: Int, reason: String) {
            score += points
            reasons += "${if (points >= 0) "+" else ""}$points $reason"
        }

        if (Suppression.isNonTravelSender(signals.senderDomain)) {
            return CandidateVerdict(score, listOf("non-travel sender"), isCandidate = false)
        }

        if (signals.extractedReservations > 0) {
            return CandidateVerdict(score, listOf("already parsed"), isCandidate = false)
        }

        val subject = signals.subject.orEmpty()
        val haystack = "$subject\n${signals.bodyText}"

        if (signals.hasUnparsedMarkup) award(5, "schema.org markup present but unreadable")
        if (signals.hasCalendarPart) award(4, "carries a calendar part")

        // Corroboration, not a pass. At +4 the sender alone cleared the bar, and 196 of 274
        // candidates in a real mailbox were admitted on it — every airline newsletter and hotel
        // promotion among them. A vendor sending you mail is not a vendor selling you a trip.
        val domain = signals.senderDomain?.lowercase()
        if (domain != null && knownTravelSenders.any { domain == it || domain.endsWith(".$it") }) {
            award(2, "known travel sender")
        }

        val bookingInSubject = BOOKING_WORDS.containsMatchIn(subject)
        val travelInSubject = TRAVEL_NOUNS.containsMatchIn(subject)
        when {
            bookingInSubject && travelInSubject -> award(4, "subject names a booking and a travel noun")
            bookingInSubject -> award(2, "subject names a booking")
            travelInSubject -> award(1, "subject names a travel noun")
        }

        if (LABELLED_REFERENCE.containsMatchIn(haystack)) award(3, "a labelled booking reference")
        if (DATE_RANGE.containsMatchIn(haystack)) award(2, "a date range")
        if (ROUTE.containsMatchIn(haystack)) award(2, "an airport-code route")
        else if (FLIGHT_NUMBER.containsMatchIn(subject)) award(1, "a flight-number shape in the subject")

        if (signals.attachmentTypes.any { it.contains("pdf") }) award(1, "a PDF attachment")

        // Marketing mail from a real airline is the dominant false positive, and it is the one
        // case where the sender signal actively misleads.
        if (MARKETING.containsMatchIn(subject)) award(-3, "subject reads as marketing")

        return CandidateVerdict(score, reasons, isCandidate = score >= THRESHOLD)
    }
}
