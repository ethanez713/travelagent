package ledger

import java.time.Instant
import java.time.LocalDate
import java.util.Locale

object Absorb {
    fun absorb(
        ledger: Ledger,
        parsed: List<Reservation>,
        stubs: List<Reservation>,
        today: LocalDate,
        flagged: Set<String> = emptySet(),
        at: Instant = Instant.now(),
    ): Ledger {
        val ingested = Ingest.run(ledger.reservations, parsed)
        val reservations = ingested.reservations.map { row ->
            val created = row.reservationId in ingested.createdIds
            val effective = row.effective()
            val background = (created && !effective.type.isTravel && effective.type != ReservationType.LODGING) ||
                (row.filing == Filing.INBOX && effective.bookingStatus == BookingStatus.CANCELLED)
            if (background && row.filing != Filing.BACKGROUND) row.copy(filing = Filing.BACKGROUND) else row
        }
        val unread = mergeUnread(ledger, stubs, flagged)
        val seen = ledger.unread.mapTo(HashSet()) { it.messageKey }
        val updated = ledger.copy(
            reservations = reservations,
            unread = unread,
            lastScan = ScanNews(
                at = at,
                reservationIds = ingested.createdIds.toList(),
                unreadKeys = unread.map { it.messageKey }.filter { it !in seen },
            ),
        )
        val cities = Cities(
            PlaceDirectory.airports,
            ledger.settings.homePlaces,
            ledger.settings.regions,
            ledger.settings.placeAliases,
        )
        return fileThePast(updated, today, cities)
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

    private fun mergeUnread(ledger: Ledger, stubs: List<Reservation>, flagged: Set<String>): List<UnreadMail> {
        if (stubs.isEmpty()) return ledger.unread
        val ignored = ledger.ignoredSenders.map { it.lowercase(Locale.ROOT) }.toSet()
        val seen = ledger.unread.map { it.messageKey }.toMutableSet()
        val added = mutableListOf<UnreadMail>()
        val upgrades = mutableSetOf<String>()
        for (stub in stubs) {
            val origin = stub.origin ?: continue
            val key = "${origin.accountEmail}|${origin.messageId}"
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
