package ledger

import java.time.Instant
import java.time.LocalDate
import java.util.Locale

object Absorb {
    /**
     * A long scan arrives in passes. [isFirst] starts the scan's news afresh, and [isLast] files
     * past bookings, which waits for the whole scan because a trip clustered from half its
     * bookings is the wrong trip.
     */
    fun absorb(
        ledger: Ledger,
        parsed: List<Reservation>,
        stubs: List<Reservation>,
        today: LocalDate,
        flagged: Set<String> = emptySet(),
        at: Instant = Instant.now(),
        isFirst: Boolean = true,
        isLast: Boolean = true,
    ): Ledger {
        val ingested = Ingest.run(ledger.reservations, parsed)
        val reservations = ingested.reservations.map { row ->
            val created = row.reservationId in ingested.createdIds
            val effective = row.effective()
            val cancelled = effective.bookingStatus == BookingStatus.CANCELLED
            val asksForATrip = effective.type.isTravel || effective.type == ReservationType.LODGING
            when {
                (created && !asksForATrip) || (row.filing == Filing.INBOX && cancelled) ->
                    row.copy(filing = Filing.BACKGROUND)
                row.filing == Filing.BACKGROUND && asksForATrip && !cancelled -> row.copy(filing = Filing.INBOX)
                else -> row
            }
        }
        val unread = mergeUnread(withoutNowRead(ledger, parsed), stubs, flagged)
        val news = ledger.lastScan.takeUnless { isFirst }
        val seen = ledger.unread.mapTo(HashSet()) { it.messageKey }
        val updated = ledger.copy(
            reservations = reservations,
            unread = unread,
            keptApart = ledger.keptApart.mapNotNullTo(LinkedHashSet()) { repointed(it, ingested.foldedInto) },
            lastScan = ScanNews(
                at = at,
                reservationIds = news?.reservationIds.orEmpty() + ingested.createdIds,
                unreadKeys = news?.unreadKeys.orEmpty() + unread.map { it.messageKey }.filter { it !in seen },
            ),
        )
        if (!isLast) return updated
        val cities = Cities(
            PlaceDirectory.airports,
            ledger.settings.homePlaces,
            ledger.settings.regions,
            ledger.settings.placeAliases,
        )
        return fileThePast(updated, today, cities)
    }

    /** Null when the two rows you kept apart have become one. */
    private fun repointed(pair: String, foldedInto: Map<String, String>): String? {
        if (foldedInto.isEmpty()) return pair
        val ids = pair.split(KEPT_APART_SEPARATOR).map { foldedInto[it] ?: it }
        return if (ids.distinct().size == 2) keptApartKey(ids[0], ids[1]) else null
    }

    fun fileThePast(ledger: Ledger, today: LocalDate, cities: Cities): Ledger {
        val cutoff = today.minusDays(7)
        val past = ledger.reservations.filter { r ->
            r.filing == Filing.INBOX && r.supersededBy == null &&
                r.effective().dateSpan?.endInclusive?.let { it < cutoff } == true
        }
        if (past.isEmpty()) return ledger

        val proposed = past.associate { it.reservationId to Planner.propose(it, ledger.trips, ledger, cities) }
        val unproposed = past.filter { proposed[it.reservationId] == null && !it.loose }
        val created = mutableListOf<Trip>()
        val clustered = mutableMapOf<String, String>()
        if (unproposed.isNotEmpty()) {
            val taken = ledger.trips.map { it.name }.toSet()
            for (suggestion in TripClusterer.suggest(unproposed, cities.places, takenNames = taken, cities = cities)) {
                // Planned dates are yours to set. A trip filed from its bookings takes its span
                // from them, so one still missing its return can catch it from the inbox.
                val trip = suggestion.trip.copy(suggested = false, plannedStart = null, plannedEnd = null)
                created += trip
                suggestion.members.forEach { clustered[it.reservationId] = trip.id }
            }
        }
        val reservations = ledger.reservations.map { r ->
            val tripId = proposed[r.reservationId]?.id ?: clustered[r.reservationId]
            if (tripId == null) r else r.copy(tripId = tripId, filing = Filing.FILED)
        }
        val filedInto = proposed.values.mapNotNullTo(HashSet()) { it?.id }
        val trips = ledger.trips.map { if (it.draft && it.id in filedInto) it.copy(draft = false) else it }
        return ledger.copy(trips = trips + created, reservations = reservations)
    }

    /** A rule written since can read mail an earlier scan could not, and it is then a booking. */
    private fun withoutNowRead(ledger: Ledger, parsed: List<Reservation>): Ledger {
        val read = parsed.mapNotNullTo(HashSet()) { row -> row.origin?.let(::messageKey) }
        return ledger.copy(
            unread = ledger.unread.filterNot { it.state == UnreadMail.State.NEW && it.messageKey in read },
        )
    }

    private fun messageKey(origin: MessageOrigin) = "${origin.accountEmail}|${origin.messageId}"

    private fun mergeUnread(ledger: Ledger, stubs: List<Reservation>, flagged: Set<String>): List<UnreadMail> {
        if (stubs.isEmpty()) return ledger.unread
        val ignored = ledger.ignoredSenders.map { it.lowercase(Locale.ROOT) }.toSet()
        val seen = ledger.unread.map { it.messageKey }.toMutableSet()
        val added = mutableListOf<UnreadMail>()
        val upgrades = mutableSetOf<String>()
        for (stub in stubs) {
            val origin = stub.origin ?: continue
            val key = messageKey(origin)
            // You labelled it, so a sender you have ignored does not overrule you.
            val isFlagged = key in flagged
            if (!seen.add(key)) {
                if (isFlagged) upgrades += key
                continue
            }
            val domain = origin.senderDomain
            if (!isFlagged && domain != null && domain.lowercase(Locale.ROOT) in ignored) continue
            if (!isFlagged && Suppression.isNonTravelSender(domain)) continue
            added += UnreadMail(
                messageKey = key,
                subject = stub.title,
                senderDomain = domain,
                receivedAt = origin.receivedAt,
                link = origin.link,
                flagged = isFlagged,
            )
        }
        val base = if (upgrades.isEmpty()) ledger.unread else ledger.unread.map { mail ->
            if (mail.messageKey in upgrades && !mail.flagged) mail.copy(flagged = true) else mail
        }
        return if (added.isEmpty()) base else base + added
    }
}
