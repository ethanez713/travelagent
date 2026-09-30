package ledger

import java.time.Instant

data class MergeCandidate(
    val reason: MergeReason,
    val reservationIds: List<String>,
    val evidence: String,
)

data class IngestResult(
    val reservations: List<Reservation>,
    val candidates: List<MergeCandidate>,
    /** Rows this run minted, as against rows an earlier one did and this one updated. */
    val createdIds: Set<String>,
    /** Rows already in the ledger that turned out to be one booking written twice. */
    val collapsed: Int = 0,
)

/**
 * The one funnel every signal lands in, per DATA-MODEL.md §6 "Ingest and dedup".
 *
 * Nothing is deleted and nothing is auto-merged. A parse whose keys reach exactly one row
 * updates it and unions its keys on; a parse whose keys reach several is real ambiguity that
 * only a person can settle, so it raises a merge candidate and writes nothing.
 */
object Ingest {

    fun run(existing: List<Reservation>, incoming: List<Reservation>): IngestResult {
        val deduplicated = collapse(existing)
        val rows = deduplicated.map { it.reservationId to it }.toMap(LinkedHashMap())
        val byKey = HashMap<String, String>()
        rows.values.forEach { row -> row.naturalKeys.forEach { byKey[it] = row.reservationId } }

        val candidates = mutableListOf<MergeCandidate>()
        val created = mutableSetOf<String>()

        for (signal in incoming.sortedBy { it.receivedAt }) {
            val matched = signal.naturalKeys.mapNotNull(byKey::get).distinct()
            when (matched.size) {
                /*
                 * A soft match raises a candidate and still creates the row. Unlike the
                 * ambiguous case below, the signal is evidence no existing row holds, and §04
                 * is that every signal lands in the sheet — dropping it here would lose a
                 * booking outright, where writing it costs a row a person can merge away.
                 */
                0 -> {
                    candidates += SoftMatch.candidates(signal, rows.values)
                    rows[signal.reservationId] = signal
                    created += signal.reservationId
                    signal.naturalKeys.forEach { byKey[it] = signal.reservationId }
                }
                1 -> {
                    val keeper = rows.getValue(matched.single())
                    val updated = update(keeper, signal)
                    rows[updated.reservationId] = updated
                    updated.naturalKeys.forEach { byKey[it] = updated.reservationId }
                }
                else -> candidates += MergeCandidate(
                    MergeReason.AMBIGUOUS_KEYS,
                    matched,
                    "one parse of ${signal.title} answers to keys held by ${matched.size} rows",
                )
            }
        }

        return IngestResult(
            rows.values.sortedWith(ORDER),
            candidates,
            created,
            collapsed = existing.size - deduplicated.size,
        )
    }

    /**
     * Rows already in the ledger that are one booking, folded together before anything new
     * arrives. This is not the ambiguity a merge candidate exists for: sharing a natural key
     * *is* the scheme's own statement that two rows are the same booking, and two rows the same
     * message produced with the same type, time and title are one parse written twice.
     *
     * The tool writes both — a change to key derivation orphans a row from its own key, and the
     * next scan then adds a copy beside it — so leaving them is leaving the tool's own mess for
     * a person to clear by hand.
     */
    private fun collapse(existing: List<Reservation>): List<Reservation> {
        val keepers = LinkedHashMap<String, Reservation>()
        val identityOf = HashMap<String, String>()

        for (row in existing.sortedBy { it.reservationId }) {
            val identity = row.identities().firstNotNullOfOrNull(identityOf::get)
            if (identity == null) {
                keepers[row.reservationId] = row
                row.identities().forEach { identityOf[it] = row.reservationId }
            } else {
                val keeper = update(keepers.getValue(identity), row)
                keepers[identity] = keeper
                keeper.identities().forEach { identityOf.putIfAbsent(it, identity) }
            }
        }
        return keepers.values.toList()
    }

    /** What two rows have to share to be the same booking rather than two of them. */
    private fun Reservation.identities(): List<String> = naturalKeys + listOfNotNull(
        origin?.messageId?.let { "message|$it|${type.wire}|${start?.render()}|$title" },
    )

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
