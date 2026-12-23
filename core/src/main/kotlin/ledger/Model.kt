@file:UseSerializers(
    LocalDateSerializer::class,
    LocalDateTimeSerializer::class,
    InstantSerializer::class,
)

package ledger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * A wall time and how precisely it is known. Lodging check-in is a date; a departure is a
 * datetime, and the difference decides whether an overlap between two rows means anything.
 *
 * `timezone` is an IANA name, or null when nothing but an ISO offset was stated and the place is
 * unknown: an offset cannot be turned back into a zone.
 */
@Serializable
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

        /** Reads text written by [render]; null when it is empty or not that. */
        fun parse(rendered: String?, timezone: String? = null): WallTime? {
            val text = rendered?.trim().orEmpty()
            if (text.isEmpty()) return null
            return runCatching { dateTime(LocalDateTime.parse(text, DATETIME), timezone) }
                .recoverCatching { date(LocalDate.parse(text, DATE), timezone) }
                .getOrNull()
        }
    }
}

/**
 * Whether [end] cannot follow [start]. A leg may land at an earlier clock than it left by, and on
 * the previous date across the date line, so only a larger step back is a mistake.
 */
fun endsBeforeStart(type: ReservationType, start: WallTime?, end: WallTime?): Boolean {
    if (start == null || end == null) return false
    if (type.isLeg) return end.date < start.date.minusDays(1)
    if (start.precision == Precision.DATE || end.precision == Precision.DATE) return end.date < start.date
    return end.value < start.value
}

/** What an extractor recovered from one message. Carries no identity of its own. */
@Serializable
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
@Serializable
data class MessageOrigin(
    val accountEmail: String,
    val messageId: String,
    val receivedAt: Instant,
    /** The envelope sender's domain, which is what resolves the row's `provider_id`. */
    val senderDomain: String? = null,
) {
    /**
     * The `authuser` form rather than `/mail/u/N/`, whose index depends on sign-in order and
     * is not portable between devices.
     */
    val link: String get() = "https://mail.google.com/mail/?authuser=$accountEmail#all/$messageId"
}

/** One booking, as read and as you corrected it. */
@Serializable
data class Reservation(
    /** Opaque, minted once, immutable — never derived from content. */
    val reservationId: String,
    /** Every dedup key this row answers to. Additive: a match unions, never replaces. */
    val naturalKeys: List<String>,
    val parsed: ParsedReservation,
    val origin: MessageOrigin?,
    /** From [ProviderDirectory]. Null only when nothing named a vendor at all. */
    val providerId: String? = null,
    /** From [PlaceDirectory]. Null when the parse named somewhere the directory does not hold. */
    val fromPlaceId: String? = null,
    val toPlaceId: String? = null,
    val tripId: String? = null,
    val filing: Filing = Filing.INBOX,
    val edits: Map<EditableField, String> = emptyMap(),
    val supersededBy: String? = null,
    /** You said this belongs to no trip the app would suggest; it waits in To sort. */
    val loose: Boolean = false,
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

    /**
     * Parsed fields with [edits] laid over them, and the place ids and zones that follow from
     * them. An edit that does not parse is skipped.
     */
    fun effective(): Reservation {
        if (edits.isEmpty()) return this
        val corrected = edits.entries.fold(parsed) { fields, (field, value) -> applyEdit(fields, field, value) }
        val from = PlaceDirectory.airports.resolve(corrected.fromName)
        val to = PlaceDirectory.airports.resolve(corrected.toName)
        // A zone belongs to a place, so correcting the place drops the zone its old name gave.
        val startsAt = if (corrected.fromName.isNullOrBlank()) EditableField.TO else EditableField.FROM
        val endsAt = if (corrected.toName.isNullOrBlank()) EditableField.FROM else EditableField.TO
        val unzoned = corrected.copy(
            start = corrected.start?.let { if (startsAt in edits) it.copy(timezone = null) else it },
            end = corrected.end?.let { if (endsAt in edits) it.copy(timezone = null) else it },
        )
        return copy(
            parsed = placed(unzoned, from, to),
            fromPlaceId = if (EditableField.FROM in edits) from?.placeId else fromPlaceId,
            toPlaceId = if (EditableField.TO in edits) to?.placeId else toPlaceId,
        )
    }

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
         * zone. The place it happens at can, so the directory fills it.
         *
         * A flight's two ends are in different zones, so each end takes its own place and falls
         * back to the other only when it names none, which is how lodging is parsed.
         */
        private fun placed(parsed: ParsedReservation, from: Place?, to: Place?): ParsedReservation {
            val startZone = (if (parsed.fromName.isNullOrBlank()) to else from)?.timezone
            val endZone = (if (parsed.toName.isNullOrBlank()) from else to)?.timezone
            return parsed.copy(
                start = parsed.start?.let { it.copy(timezone = it.timezone ?: startZone) },
                end = parsed.end?.let { it.copy(timezone = it.timezone ?: endZone) },
            )
        }

        /**
         * A message that scored as travel and yielded nothing still becomes a row, so the queue
         * lives in the ledger where anything that can read it can count it.
         *
         * It carries no dates on purpose. A stub's only date is when the mail arrived, and
         * scoring that against a trip window files a flight booked in March under March.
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

/**
 * A trip you planned, or one filed from its bookings. Planned dates are yours to set; a trip
 * filed from its bookings has none, so its span follows them (docs/SPEC.md, Trip dates).
 */
@Serializable
data class Trip(
    val name: String,
    val plannedStart: LocalDate? = null,
    val plannedEnd: LocalDate? = null,
    val notes: String? = null,
    /** Proposed by [TripClusterer] and shown, never stored. */
    val suggested: Boolean = false,
    val id: String = Ulid.tripId(),
    val destination: String? = null,
    val marks: Map<ChecklistItem, Mark> = emptyMap(),
    val customItems: List<CustomItem> = emptyList(),
    /** Occurrence key (`holidayId:year`), or null. */
    val holiday: String? = null,
    /** A placeholder not yet committed to, added by hand or computed from a holiday. */
    val draft: Boolean = false,
) {
    val plannedSpan: ClosedRange<LocalDate>? get() {
        val from = plannedStart ?: return null
        val to = plannedEnd ?: return null
        return if (to < from) to..from else from..to
    }
}

private fun applyEdit(parsed: ParsedReservation, field: EditableField, value: String): ParsedReservation =
    when (field) {
        EditableField.TITLE -> parsed.copy(title = value)
        EditableField.TYPE -> enumOrNull<ReservationType>(value)?.let { parsed.copy(type = it) } ?: parsed
        EditableField.STATUS -> enumOrNull<BookingStatus>(value)?.let { parsed.copy(bookingStatus = it) } ?: parsed
        EditableField.START -> WallTime.parse(value, parsed.start?.timezone)?.let { parsed.copy(start = it) } ?: parsed
        EditableField.END -> WallTime.parse(value, parsed.end?.timezone)?.let { parsed.copy(end = it) } ?: parsed
        EditableField.FROM -> parsed.copy(fromName = value)
        EditableField.TO -> parsed.copy(toName = value)
        EditableField.CONFIRMATION -> parsed.copy(confirmation = value)
        EditableField.PROVIDER -> parsed.copy(provider = value)
    }

private inline fun <reified T : Enum<T>> enumOrNull(name: String): T? =
    runCatching { enumValueOf<T>(name) }.getOrNull()
