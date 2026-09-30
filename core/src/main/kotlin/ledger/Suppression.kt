package ledger

/**
 * What scores as travel but is not. Two shapes:
 *
 * - a **non-travel sender** whose mail carries reservation-shaped signals — a residential
 *   building's resident portal sends amenity-booking calendar invites that clear the scorer.
 *   Matched on the registrable label so `mail.welcomehome.com` and `welcomehome.com` both resolve.
 * - a **local dining** reservation that overlaps no trip. Restaurants parse cleanly as `DINING`,
 *   but a dinner at home is noise; one inside a trip window stays, because attachment gives it a
 *   `tripName`.
 *
 * Suppression is a view/scoring filter, never a delete: the rows stay in the sheet.
 */
object Suppression {

    private val NON_TRAVEL_SENDER_LABELS = setOf("welcomehome")

    fun isNonTravelSender(senderDomain: String?): Boolean {
        val label = senderDomain?.let { ProviderDirectory.registrableDomain(it) } ?: return false
        return label in NON_TRAVEL_SENDER_LABELS
    }

    fun isNoise(reservation: Reservation): Boolean =
        isNonTravelSender(reservation.origin?.senderDomain) ||
            (reservation.type == ReservationType.DINING && reservation.tripName == null)
}
