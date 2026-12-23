package ledger

/**
 * Dedup keys.
 *
 * A parse yields every key it can support, not one, and a row answers to the union of the keys
 * of every message that reached it. That is what makes two messages about one booking converge:
 * a calendar invite states a vendor `UID` and a confirmation email states the flight, so keying
 * on either alone puts one booking in two rows.
 */
object NaturalKey {

    /**
     * The keys for a parse with no envelope behind it — an offline run over a saved file, or a
     * signal that arrived without a sender. The vendor is then whatever the parse itself named.
     */
    fun of(r: ParsedReservation): List<String> =
        of(r, ProviderDirectory.builtIn.resolve(senderDomain = null, providerName = r.provider))

    /**
     * May be empty. A parse that states no reference, no time and no place has nothing to be
     * identified *by*, and the caller keys it on the message it came from instead — inventing a
     * key out of the fields that are left would put every such row from one vendor in one
     * bucket, which reads as a dedup key right up until it silently merges unrelated rows.
     */
    fun of(r: ParsedReservation, providerId: String?): List<String> {
        val uid = r.externalId?.trim()?.takeIf { it.isNotEmpty() }?.let { join("uid", it) }
        return listOfNotNull(uid, content(r, providerId)).distinct()
    }

    private fun content(r: ParsedReservation, providerId: String?): String? {
        val provider = providerId.orEmpty()
        val confirmation = r.reference
        val departureDate = r.start?.date?.toString()

        return when (r.type) {
            ReservationType.FLIGHT -> flightKey(r, provider, confirmation, departureDate)
            ReservationType.LODGING, ReservationType.CAR ->
                if (confirmation != null) join(r.type.wire, provider, confirmation)
                else fallback(r, provider)
            // Without the service number, two trains on one ticket and one day are one booking.
            ReservationType.RAIL, ReservationType.BUS ->
                if (confirmation != null && departureDate != null)
                    join(r.type.wire, provider, confirmation, departureDate, r.serviceNumber?.trim()?.uppercase().orEmpty())
                else fallback(r, provider)
            else -> fallback(r, provider)
        }
    }

    /**
     * Two travellers on one PNR key identically and become one row with a party of two; two
     * travellers on separate PNRs key apart and keep their own references. The no-confirmation
     * form is emitted only for a bare barcode scan, which has no PNR to carry.
     */
    private fun flightKey(
        r: ParsedReservation,
        provider: String,
        confirmation: String?,
        departureDate: String?,
    ): String? {
        val carrier = r.carrierCode?.trim()?.uppercase()
        val number = r.serviceNumber?.trim()?.uppercase()
        if (carrier == null || number == null || departureDate == null) return fallback(r, provider)
        return if (confirmation != null) join("flight", confirmation, carrier, number, departureDate)
        else join("flight", carrier, number, departureDate)
    }

    /** Null when neither a time nor a place is known: there is nothing here to tell rows apart. */
    private fun fallback(r: ParsedReservation, provider: String): String? {
        val start = r.start?.render().orEmpty()
        val place = slug((r.fromName ?: r.toName).orEmpty())
        if (start.isEmpty() && place.isEmpty()) return null
        return join(r.type.wire, provider, start, place)
    }

    /**
     * The key for a signal identified only by the message it arrived in — a stub, or a parse
     * with nothing to be identified by. Qualified by the mailbox, because a Gmail message id is
     * unique within one account and two accounts would otherwise key onto each other.
     */
    fun forMessage(accountEmail: String, messageId: String) = join("message", accountEmail, messageId)

    private fun join(vararg parts: String) = parts.joinToString("|")
}

/** The booking reference as it is compared: trimmed, upper case, null when blank. */
internal val ParsedReservation.reference: String?
    get() = confirmation?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
