package ledger

import java.time.Instant

data class IngestResult(
    val reservations: List<Reservation>,
    /** Rows this run minted, as against rows an earlier one did and this one updated. */
    val createdIds: Set<String>,
    /** Id of each row folded away because it was a copy, to the id of the row that holds it. */
    val foldedInto: Map<String, String> = emptyMap(),
)

/**
 * The one funnel every signal lands in.
 *
 * No booking is dropped and no two are merged on a guess. A parse updates the row its keys reach
 * and unions its keys on; one that reaches nothing becomes a row. Whether two rows might be one
 * booking is a question for a person, and [SoftMatch] asks it.
 */
object Ingest {

    fun run(existing: List<Reservation>, incoming: List<Reservation>): IngestResult {
        val folded = foldCopies(withCurrentKeys(existing))
        val rows = folded.rows.associateByTo(LinkedHashMap()) { it.reservationId }
        val byKey = HashMap<String, String>()
        fun claimKeys(row: Reservation) = row.naturalKeys.forEach { byKey.putIfAbsent(it, row.reservationId) }
        rows.values.forEach(::claimKeys)

        val created = mutableSetOf<String>()

        for (signal in incoming.sortedBy { it.receivedAt }) {
            // Content keys win when they hit. The message key is only a fallback onto a
            // hand-entered row, and it is never written onto the parse: one email can hold
            // several bookings, and a shared key would merge them.
            //
            // Keys are in rank order, so a parse reaching two rows lands on the one its vendor
            // UID names. The other row keeps its own key, or the next run would fold the two.
            val matched = signal.naturalKeys.firstNotNullOfOrNull(byKey::get) ?: manualFor(signal, rows)
            if (matched == null) {
                rows[signal.reservationId] = signal
                created += signal.reservationId
                claimKeys(signal)
            } else {
                val unclaimed = signal.naturalKeys.filter { key -> byKey[key].let { it == null || it == matched } }
                val updated = update(rows.getValue(matched), signal.copy(naturalKeys = unclaimed))
                rows[matched] = updated
                claimKeys(updated)
            }
        }

        return IngestResult(rows.values.sortedWith(ORDER), created, folded.into)
    }

    /**
     * A row minted under an older key scheme also answers to the key its content has today,
     * unless another row holds that key already.
     */
    private fun withCurrentKeys(rows: List<Reservation>): List<Reservation> {
        val held = rows.flatMapTo(HashSet()) { it.naturalKeys }
        return rows.map { row ->
            val missing = NaturalKey.of(row.parsed, row.providerId).filter(held::add)
            if (missing.isEmpty()) row else row.copy(naturalKeys = row.naturalKeys + missing)
        }
    }

    private class Folded(val rows: List<Reservation>, val into: Map<String, String>)

    /**
     * Rows already in the ledger that are one booking, folded together before anything new
     * arrives. This is not a guess: sharing a natural key *is* the scheme's own statement that
     * two rows are the same booking, and two rows one message produced with the same type, time,
     * title and reference are one parse written twice. A booking entered by hand and later found
     * in the mail is the usual case.
     */
    private fun foldCopies(existing: List<Reservation>): Folded {
        val keepers = LinkedHashMap<String, Reservation>()
        val idsByIdentity = HashMap<String, MutableSet<String>>()
        val into = LinkedHashMap<String, String>()

        for (row in existing.sortedBy { it.reservationId }) {
            val keeperId = row.identities().flatMap { idsByIdentity[it].orEmpty() }
                .firstOrNull { !referencesDiffer(keepers.getValue(it), row) }
            val kept = if (keeperId == null) row else foldIn(keepers.getValue(keeperId), row)
            if (keeperId != null) into[row.reservationId] = keeperId
            keepers[kept.reservationId] = kept
            kept.identities().forEach { idsByIdentity.getOrPut(it) { linkedSetOf() } += kept.reservationId }
        }
        if (into.isEmpty()) return Folded(existing, into)
        return Folded(keepers.values.map { it.repointed(into) }, into)
    }

    /** What two rows have to share to be the same booking rather than two of them. */
    private fun Reservation.identities(): List<String> = naturalKeys + listOfNotNull(
        origin?.messageId?.let { "message|$it|${type.wire}|${start?.render()}|$title" },
    )

    /** One email can book two rooms alike in everything but their references. */
    private fun referencesDiffer(a: Reservation, b: Reservation): Boolean {
        if (a.naturalKeys.any { it in b.naturalKeys }) return false
        val x = a.parsed.reference ?: return false
        val y = b.parsed.reference ?: return false
        return x != y
    }

    /** What you decided about either row holds for the one that is left, the kept row's first. */
    private fun foldIn(keeper: Reservation, copy: Reservation): Reservation {
        val merged = update(keeper, copy).copy(
            edits = copy.edits + keeper.edits,
            supersededBy = keeper.supersededBy ?: copy.supersededBy,
        )
        if (keeper.filing != Filing.INBOX || copy.filing == Filing.INBOX) return merged
        return merged.copy(filing = copy.filing, tripId = copy.tripId, loose = copy.loose)
    }

    private fun Reservation.repointed(into: Map<String, String>): Reservation {
        val target = supersededBy?.let { into[it] } ?: return this
        return copy(supersededBy = target.takeIf { it != reservationId })
    }

    /**
     * The hand-entered booking of this message, when the parse is the same kind of booking.
     * It stops qualifying once a parse has filled it in, so the first one wins and the rest
     * of the email stays as new rows.
     */
    private fun manualFor(signal: Reservation, rows: Map<String, Reservation>): String? {
        val origin = signal.origin ?: return null
        val key = NaturalKey.forMessage(origin.accountEmail, origin.messageId)
        return rows.values.firstOrNull { row ->
            row.parsed.parseConfidence == ParseConfidence.MANUAL &&
                row.effective().type == signal.type &&
                key in row.naturalKeys
        }?.reservationId
    }

    /**
     * The newer message wins the content and the row keeps its id and every key it has ever
     * answered to. That ordering is what makes cancellations work without a special case: an
     * airline's `ReservationCancelled` notice carries the same confirmation as the booking it
     * cancels and arrives after it, so it replaces the content rather than adding a row.
     *
     * A human's triage ruling is never overwritten — it is a ruling about the booking, not about
     * the message that happened to arrive last.
     *
     * The newer message wins each field it states, and a field it leaves blank keeps the older
     * message's value: an Amtrak boarding notice names only the destination station, and
     * letting it win outright erased the origin its confirmation stated.
     */
    private fun update(keeper: Reservation, signal: Reservation): Reservation {
        val (fresh, stale) = if (signal.receivedAt >= keeper.receivedAt) signal to keeper else keeper to signal
        return keeper.copy(
            naturalKeys = (keeper.naturalKeys + signal.naturalKeys).distinct(),
            parsed = fresh.parsed.filledFrom(stale.parsed),
            origin = fresh.origin,
            providerId = fresh.providerId ?: stale.providerId,
        )
    }

    private fun ParsedReservation.filledFrom(older: ParsedReservation) = copy(
        provider = provider ?: older.provider,
        carrierCode = carrierCode ?: older.carrierCode,
        serviceNumber = serviceNumber ?: older.serviceNumber,
        confirmation = confirmation ?: older.confirmation,
        start = start ?: older.start,
        end = end ?: older.end,
        fromName = fromName ?: older.fromName,
        toName = toName ?: older.toName,
        travelers = travelers.ifEmpty { older.travelers },
        externalId = externalId ?: older.externalId,
    )

    private val ORDER = compareBy<Reservation>(
        { it.start?.date }, { it.start?.render() }, { it.title }, { it.reservationId },
    )

    private val Reservation.receivedAt: Instant get() = origin?.receivedAt ?: Instant.EPOCH
}
