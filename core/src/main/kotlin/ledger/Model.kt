package ledger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * A wall time and how precisely it is known. Lodging check-in is a date; a departure is a
 * datetime, and the difference decides whether an overlap between two rows means anything.
 *
 * `timezone` is an IANA name or null. Phase 1 leaves it null for anything derived from an
 * ISO offset, because an offset cannot be turned back into a zone (SPEC.md §03 "Time").
 */
data class WallTime(
    val value: LocalDateTime,
    val precision: Precision,
    val timezone: String? = null,
) {
    val date: LocalDate get() = value.toLocalDate()

    fun render(): String = when (precision) {
        Precision.DATE -> value.toLocalDate().format(DATE)
        Precision.DATETIME -> value.format(DATETIME)
    }

    companion object {
        private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private val DATETIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

        fun date(d: LocalDate, timezone: String? = null) =
            WallTime(d.atStartOfDay(), Precision.DATE, timezone)

        fun dateTime(t: LocalDateTime, timezone: String? = null) =
            WallTime(t, Precision.DATETIME, timezone)

        /** Reads back a cell written by [render]; null for an empty or unreadable cell. */
        fun parse(cell: String?, timezone: String? = null): WallTime? {
            val text = cell?.trim().orEmpty()
            if (text.isEmpty()) return null
            return runCatching { dateTime(LocalDateTime.parse(text, DATETIME), timezone) }
                .recoverCatching { date(LocalDate.parse(text, DATE), timezone) }
                .getOrNull()
        }
    }
}

/** What an extractor recovered from one message. Carries no identity of its own. */
data class ParsedReservation(
    val type: ReservationType,
    val bookingStatus: BookingStatus,
    val title: String,
    val provider: String? = null,
    val carrierCode: String? = null,
    val serviceNumber: String? = null,
    val confirmation: String? = null,
    val start: WallTime? = null,
    val end: WallTime? = null,
    val fromName: String? = null,
    val toName: String? = null,
    val travelers: List<String> = emptyList(),
    /**
     * A stable identifier the vendor minted, not one derived from content — an iCalendar `UID`
     * today. It outranks every other dedup key because a resend keeps it while a corrected
     * time or flight number changes everything else.
     */
    val externalId: String? = null,
    val parseConfidence: ParseConfidence = ParseConfidence.CONFIRMED,
)

/** Where a parsed reservation came from, so a wrong parse is one click from its email. */
data class MessageOrigin(
    val accountEmail: String,
    val messageId: String,
    val receivedAt: Instant,
    /** The envelope sender's domain, which is what resolves the row's `provider_id` (§03). */
    val senderDomain: String? = null,
) {
    /**
     * The `authuser` form rather than `/mail/u/N/`, whose index depends on sign-in order and
     * is not portable between devices (DATA-MODEL.md §2 `Reservations.source_link`).
     */
    val link: String get() = "https://mail.google.com/mail/?authuser=$accountEmail#all/$messageId"
}

/** One row of the `Reservations` tab. The tool owns every column. */
data class Reservation(
    /** Opaque, minted once, immutable — never derived from content (SPEC.md §03). */
    val reservationId: String,
    /** Every dedup key this row answers to. App-owned and additive: a match unions, never replaces. */
    val naturalKeys: List<String>,
    val parsed: ParsedReservation,
    val origin: MessageOrigin?,
    /** Into `Providers`, normalised. Null only when nothing named a vendor at all. */
    val providerId: String? = null,
    /** Into `Places`. Null when the parse named somewhere the directory does not hold. */
    val fromPlaceId: String? = null,
    val toPlaceId: String? = null,
    val tripName: String? = null,
    /** Whether *you* have seen this row. Orthogonal to how it was derived (SPEC.md §04). */
    val triageState: TriageState = TriageState.UNTRIAGED,
) {
    val type get() = parsed.type
    val bookingStatus get() = parsed.bookingStatus
    val title get() = parsed.title
    val start get() = parsed.start
    val end get() = parsed.end

    /** The days this reservation occupies, for attaching it to a trip by date overlap. */
    val dateSpan: ClosedRange<LocalDate>? get() {
        val from = start?.date ?: end?.date ?: return null
        val to = end?.date ?: start?.date ?: return null
        return if (to < from) to..from else from..to
    }

    /** A stub is the scorer's opinion, not a fact, and only until you rule on it. */
    val isUnreviewedStub: Boolean
        get() = parsed.parseConfidence == ParseConfidence.UNPARSED &&
            triageState == TriageState.UNTRIAGED

    companion object {
        fun of(
            parsed: ParsedReservation,
            origin: MessageOrigin?,
            providers: ProviderDirectory = ProviderDirectory.builtIn,
            places: PlaceDirectory = PlaceDirectory.airports,
        ): Reservation {
            val providerId = providers.resolve(origin?.senderDomain, parsed.provider)
            val from = places.resolve(parsed.fromName)
            val to = places.resolve(parsed.toName)
            val placed = placed(parsed, from, to)
            val id = Ulid.reservationId(origin?.receivedAt ?: Instant.now())
            return Reservation(
                reservationId = id,
                naturalKeys = NaturalKey.of(placed, providerId).ifEmpty {
                    listOf(
                        if (origin != null) NaturalKey.forMessage(origin.accountEmail, origin.messageId)
                        else NaturalKey.forMessage("offline", id)
                    )
                },
                parsed = placed,
                origin = origin,
                providerId = providerId,
                fromPlaceId = from?.placeId,
                toPlaceId = to?.placeId,
            )
        }

        /**
         * A wall time with no zone is the one value a reader misreads, and a vendor that states
         * an ISO offset has told us nothing recoverable — an offset cannot be turned back into a
         * zone (SPEC.md §03 "Time"). The place it happens at can, so the directory fills it.
         *
         * A flight's two ends are in different zones, so each end takes its own place and falls
         * back to the other only when there is one place in play, which is what lodging has.
         */
        private fun placed(parsed: ParsedReservation, from: Place?, to: Place?): ParsedReservation {
            val startZone = from?.timezone ?: to?.timezone
            val endZone = to?.timezone ?: from?.timezone
            return parsed.copy(
                start = parsed.start?.let { it.copy(timezone = it.timezone ?: startZone) },
                end = parsed.end?.let { it.copy(timezone = it.timezone ?: endZone) },
            )
        }

        /**
         * A message that scored as travel and yielded nothing still becomes a row, so the queue
         * lives in the ledger where anything that can read it can count it (SPEC.md §04).
         *
         * It carries no dates on purpose. A stub's only date is when the mail arrived, and
         * scoring that against a trip window files a flight booked in March under March (§05).
         */
        fun stub(
            origin: MessageOrigin,
            subject: String?,
            providers: ProviderDirectory = ProviderDirectory.builtIn,
        ) = Reservation(
            reservationId = Ulid.reservationId(origin.receivedAt),
            naturalKeys = listOf(NaturalKey.forMessage(origin.accountEmail, origin.messageId)),
            parsed = ParsedReservation(
                type = ReservationType.OTHER,
                bookingStatus = BookingStatus.CONFIRMED,
                title = subject?.takeIf { it.isNotBlank() } ?: "(no subject)",
                provider = origin.senderDomain,
                parseConfidence = ParseConfidence.UNPARSED,
            ),
            origin = origin,
            providerId = providers.resolve(origin.senderDomain, null),
        )
    }
}

/** One row of the Phase 1 `Trips` tab. The human owns every column. */
data class Trip(
    val name: String,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val travelHandled: Boolean = false,
    val notes: String? = null,
    /** Proposed by [TripClusterer] rather than read from a `Trips` row; never written back. */
    val suggested: Boolean = false,
) {
    val span: ClosedRange<LocalDate>? get() {
        val from = startDate ?: return null
        val to = endDate ?: return null
        return if (to < from) to..from else from..to
    }
}
