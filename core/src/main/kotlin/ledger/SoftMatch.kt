package ledger

import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * The ways one booking ends up in two rows despite the key scheme, per DATA-MODEL.md §6
 * "Soft matches are raised, never applied".
 *
 * All are raised and none is applied. The evidence genuinely cannot be told from two separate
 * bookings without a person, and guessing wrong in either direction is worse than asking: a
 * false merge silently deletes a booking, a false split shows a trip two outbound flights.
 */
object SoftMatch {

    fun candidates(signal: Reservation, existing: Collection<Reservation>): List<MergeCandidate> =
        existing.mapNotNull { row -> candidate(signal, row) }

    private fun candidate(signal: Reservation, row: Reservation): MergeCandidate? {
        if (row.naturalKeys.any { it in signal.naturalKeys }) return null
        /*
         * Legs of one itinerary key apart by design and arrive together. Without this every
         * multi-leg booking — a round trip under one reservation number, an Amtrak receipt
         * stating both directions — raises a rebooking candidate against its own other half.
         */
        if (signal.origin?.messageId != null && signal.origin.messageId == row.origin?.messageId) return null

        return rebooking(signal, row)
            ?: replacement(signal, row)
            ?: differentEvidence(signal, row)
    }

    /**
     * One reference, one provider, one kind of thing — and a different flight number or date.
     * The changed field is *in* the key, so the airline's own change notice would otherwise mint
     * a second row and leave the trip showing two outbound flights.
     */
    private fun rebooking(signal: Reservation, row: Reservation): MergeCandidate? {
        val reference = signal.parsed.reference ?: return null
        if (row.parsed.reference != reference) return null
        if (row.type != signal.type || row.providerId != signal.providerId) return null
        // An outbound and its return share one reference and head opposite ways, each in its own
        // email; a change of booking keeps where you were going.
        if (headElsewhere(signal, row)) return null

        return MergeCandidate(
            MergeReason.REBOOKING,
            listOf(row.reservationId, signal.reservationId),
            "${signal.title} looks like a change to ${row.title} — one reference, $reference",
        )
    }

    private fun headElsewhere(a: Reservation, b: Reservation): Boolean {
        if (a.toPlaceId != null && b.toPlaceId != null) return a.toPlaceId != b.toPlaceId
        val x = a.parsed.toName?.let(::slug) ?: return false
        val y = b.parsed.toName?.let(::slug) ?: return false
        return x != y
    }

    /**
     * You cancelled one booking and bought another, under a reference that ties them to
     * nothing. No key can reach across that, and the two rows are a real cancellation and a
     * real booking — so the ledger is not wrong, only unaware that one replaced the other.
     *
     * Deliberately narrow. The signal is a *cancelled* row, which is what separates a
     * replacement from two legitimate bookings of the same route a fortnight apart.
     */
    private fun replacement(signal: Reservation, row: Reservation): MergeCandidate? {
        if (row.bookingStatus != BookingStatus.CANCELLED) return null
        if (signal.bookingStatus == BookingStatus.CANCELLED) return null
        if (signal.type != row.type) return null
        if (!travellersCouldOverlap(signal.parsed, row.parsed)) return null
        if (!sharesAPlace(signal, row)) return null

        val was = row.start?.date ?: return null
        val now = signal.start?.date ?: return null
        if (abs(ChronoUnit.DAYS.between(was, now)) > REPLACEMENT_WINDOW_DAYS) return null

        val cancelledAt = row.origin?.receivedAt ?: return null
        val boughtAt = signal.origin?.receivedAt ?: return null
        if (!boughtAt.isAfter(cancelledAt)) return null

        return MergeCandidate(
            MergeReason.REPLACEMENT,
            listOf(row.reservationId, signal.reservationId),
            "${signal.title} looks like what you bought after cancelling ${row.title}",
        )
    }

    /** Continuity by id where the directory resolved one, by name where it did not. */
    private fun sharesAPlace(a: Reservation, b: Reservation): Boolean =
        a.places().intersect(b.places()).isNotEmpty()

    private fun Reservation.places(): Set<String> = setOfNotNull(
        fromPlaceId ?: parsed.fromName?.let(::slug)?.takeIf { it.isNotEmpty() },
        toPlaceId ?: parsed.toName?.let(::slug)?.takeIf { it.isNotEmpty() },
    )

    /**
     * The same flight described two ways. A bare barcode scan carries no PNR, so it cannot key
     * onto the confirmation email for the flight it is a pass for; two *confirmations* that
     * disagree are two travellers on separate PNRs and stay two rows, which is what §03 wants.
     */
    private fun differentEvidence(signal: Reservation, row: Reservation): MergeCandidate? {
        if (signal.type != ReservationType.FLIGHT || row.type != ReservationType.FLIGHT) return null
        if (signal.parsed.reference != null && row.parsed.reference != null) return null
        if (!sameService(signal.parsed, row.parsed)) return null
        if (!travellersCouldOverlap(signal.parsed, row.parsed)) return null

        return MergeCandidate(
            MergeReason.DIFFERENT_EVIDENCE,
            listOf(row.reservationId, signal.reservationId),
            "${signal.title} and ${row.title} are the same flight, and only one states a reference",
        )
    }

    private fun sameService(a: ParsedReservation, b: ParsedReservation): Boolean {
        val carrier = a.carrierCode?.trim()?.uppercase() ?: return false
        val number = a.serviceNumber?.trim()?.uppercase() ?: return false
        val date = a.start?.date ?: return false
        return carrier == b.carrierCode?.trim()?.uppercase() &&
            number == b.serviceNumber?.trim()?.uppercase() &&
            date == b.start?.date
    }

    /** Named travellers that do not intersect are two people, not two readings of one booking. */
    private fun travellersCouldOverlap(a: ParsedReservation, b: ParsedReservation): Boolean =
        a.travelers.isEmpty() || b.travelers.isEmpty() ||
            a.travelers.map(::slug).intersect(b.travelers.map(::slug).toSet()).isNotEmpty()

    private val ParsedReservation.reference: String?
        get() = confirmation?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

    /** Wide enough for a rebooked week, narrow enough not to reach the next trip. */
    private const val REPLACEMENT_WINDOW_DAYS = 14L
}
