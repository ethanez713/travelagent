package ledger

/**
 * A sender whose mail carries reservation-shaped signals and is not travel: a residential
 * building's resident portal sends amenity-booking calendar invites that clear the scorer, and
 * a card issuer's servicing domain sends statements, payments and fare alerts while its
 * bookings arrive from `capitalonebooking.com`, a different label.
 * Matched on the registrable label so `mail.welcomehome.com` and `welcomehome.com` both resolve.
 */
object Suppression {

    private val NON_TRAVEL_SENDER_LABELS = setOf("welcomehome", "capitalone")

    fun isNonTravelSender(senderDomain: String?): Boolean {
        val label = senderDomain?.let { ProviderDirectory.registrableDomain(it) } ?: return false
        return label in NON_TRAVEL_SENDER_LABELS
    }
}
