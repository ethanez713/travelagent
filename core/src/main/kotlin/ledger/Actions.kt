package ledger

import java.time.LocalDate
import java.util.Locale

object Actions {
    fun createTrip(
        ledger: Ledger,
        name: String,
        start: LocalDate? = null,
        end: LocalDate? = null,
        destination: String? = null,
        draft: Boolean = false,
    ): Ledger = ledger.copy(
        trips = ledger.trips + Trip(name, start, end, destination = destination, draft = draft),
    )

    fun updateTrip(ledger: Ledger, trip: Trip): Ledger =
        ledger.copy(trips = ledger.trips.map { if (it.id == trip.id) trip else it })

    fun renameTrip(ledger: Ledger, tripId: String, name: String, shownTitle: String? = null): Ledger {
        val kept = name.trim()
        if (kept.isEmpty()) return ledger
        // An app-given name (`yyyy-MM ` prefix) is recomputed from the bookings; storing the shown title would freeze it.
        if (kept == shownTitle) return ledger
        if (ledger.trips.none { it.id == tripId }) return ledger
        return ledger.copy(trips = ledger.trips.map { if (it.id == tripId) it.copy(name = kept) else it })
    }

    /** Stores [trip] whether or not the ledger already has it. */
    fun planDraft(ledger: Ledger, trip: Trip, keepDraft: Boolean = false): Ledger {
        val saved = trip.copy(draft = keepDraft)
        return ledger.copy(
            trips = if (ledger.trips.none { it.id == saved.id }) ledger.trips + saved
            else ledger.trips.map { if (it.id == saved.id) saved else it },
        )
    }

    fun skipDraft(ledger: Ledger, trip: Trip): Ledger = when {
        ledger.trips.any { it.id == trip.id } -> deleteTrip(ledger, trip.id)
        else -> trip.holiday?.let { skipHoliday(ledger, it) } ?: ledger
    }

    fun deleteTrip(ledger: Ledger, tripId: String): Ledger {
        // Otherwise the same holiday comes straight back as a draft.
        val skipped = ledger.trips.find { it.id == tripId }?.holiday
            ?.let { ledger.skippedHolidays + it }
            ?: ledger.skippedHolidays
        return ledger.copy(
            trips = ledger.trips.filter { it.id != tripId },
            skippedHolidays = skipped,
            reservations = ledger.reservations.map { r ->
                if (r.tripId != tripId) r
                else if (r.filing == Filing.FILED) {
                    // Otherwise the same bookings come straight back as a suggested trip.
                    r.copy(tripId = null, filing = Filing.INBOX, loose = true)
                } else r.copy(tripId = null)
            },
        )
    }

    fun file(ledger: Ledger, resId: String, tripId: String): Ledger =
        ledger.copy(reservations = ledger.reservations.map { r ->
            if (r.reservationId == resId) r.copy(tripId = tripId, filing = Filing.FILED, loose = false) else r
        })

    /** Files onto a trip shown on screen, storing it when it is a holiday's draft or a suggestion. A booking makes a draft a trip. */
    fun addTo(ledger: Ledger, trip: Trip, resIds: List<String>): Ledger {
        val stored = ledger.trips.find { it.id == trip.id }
        val ready = planDraft(ledger, stored ?: trip.copy(suggested = false))
        return resIds.fold(ready) { next, id -> file(next, id, trip.id) }
    }

    /** Back to be sorted: the booking stays yours, and its trip stops counting it. */
    fun unfile(ledger: Ledger, resId: String): Ledger =
        ledger.copy(reservations = ledger.reservations.map { r ->
            if (r.reservationId == resId) r.copy(tripId = null, filing = Filing.INBOX) else r
        })

    fun fileAsNewTrip(ledger: Ledger, resIds: List<String>, name: String): Ledger {
        val ids = resIds.toSet()
        val chosen = ledger.reservations.filter { it.reservationId in ids }
        val start = chosen.mapNotNull { it.effective().dateSpan?.start }.minOrNull()
        val end = chosen.mapNotNull { it.effective().dateSpan?.endInclusive }.maxOrNull()
        val created = Trip(name, start, end)
        return ledger.copy(
            trips = ledger.trips + created,
            reservations = ledger.reservations.map { r ->
                if (r.reservationId in ids) r.copy(tripId = created.id, filing = Filing.FILED, loose = false) else r
            },
        )
    }

    /** Accepting twice keeps one trip: a second tap can land before the first is on screen. */
    fun acceptSuggestion(ledger: Ledger, suggestion: TripClusterer.Suggestion, name: String? = null): Ledger {
        if (ledger.trips.any { it.id == suggestion.trip.id }) return ledger
        val kept = name?.trim()?.takeIf { it.isNotEmpty() } ?: suggestion.trip.name
        val trip = suggestion.trip.copy(name = kept, suggested = false)
        val ids = suggestion.members.map { it.reservationId }.toSet()
        return ledger.copy(
            trips = ledger.trips + trip,
            reservations = ledger.reservations.map { r ->
                if (r.reservationId in ids) r.copy(tripId = trip.id, filing = Filing.FILED, loose = false) else r
            },
        )
    }

    fun dismissSuggestion(ledger: Ledger, reservationIds: List<String>): Ledger {
        val ids = reservationIds.toSet()
        return ledger.copy(reservations = ledger.reservations.map { r ->
            if (r.reservationId in ids) r.copy(loose = true) else r
        })
    }

    fun notMine(ledger: Ledger, resId: String): Ledger =
        ledger.copy(reservations = ledger.reservations.map { r ->
            if (r.reservationId == resId) r.copy(filing = Filing.NOT_MINE, tripId = null, loose = false) else r
        })

    fun restoreNotMine(ledger: Ledger, resId: String): Ledger =
        ledger.copy(reservations = ledger.reservations.map { r ->
            if (r.reservationId == resId && r.filing == Filing.NOT_MINE) r.copy(filing = Filing.INBOX, tripId = null) else r
        })

    fun replace(ledger: Ledger, olderId: String, newerId: String): Ledger {
        val older = ledger.reservations.find { it.reservationId == olderId }
        return ledger.copy(reservations = ledger.reservations.map { r ->
            when (r.reservationId) {
                olderId -> r.copy(supersededBy = newerId)
                newerId -> if (older?.filing == Filing.FILED && r.filing != Filing.FILED) {
                    r.copy(tripId = older.tripId, filing = Filing.FILED)
                } else r
                else -> r
            }
        })
    }

    fun keepApart(ledger: Ledger, a: String, b: String): Ledger =
        ledger.copy(keptApart = ledger.keptApart + keptApartKey(a, b))

    fun unkeepApart(ledger: Ledger, a: String, b: String): Ledger =
        ledger.copy(keptApart = ledger.keptApart - keptApartKey(a, b))

    /** A replaced booking counts again, and the pair is asked about again. */
    fun unreplace(ledger: Ledger, resId: String): Ledger =
        ledger.copy(reservations = ledger.reservations.map { r ->
            if (r.reservationId == resId) r.copy(supersededBy = null) else r
        })

    /**
     * Undoes a filing: puts [resIds] back where they stood in [before]. Only where they are filed is
     * touched, so an edit or a scan that landed since is kept.
     */
    fun refile(ledger: Ledger, before: Ledger, resIds: Collection<String>): Ledger {
        val was = before.reservations.filter { it.reservationId in resIds }.associateBy { it.reservationId }
        return ledger.copy(reservations = ledger.reservations.map { r ->
            was[r.reservationId]?.let {
                r.copy(tripId = it.tripId, filing = it.filing, loose = it.loose, supersededBy = it.supersededBy)
            } ?: r
        })
    }

    /** Undoes a change to one trip: [tripId] is as it was in [before], or gone if it was not there. */
    fun restoreTrip(ledger: Ledger, before: Ledger, tripId: String): Ledger {
        val was = before.trips.find { it.id == tripId }
        return ledger.copy(
            trips = when {
                was == null -> ledger.trips.filter { it.id != tripId }
                ledger.trips.any { it.id == tripId } -> ledger.trips.map { if (it.id == tripId) was else it }
                else -> ledger.trips + was
            },
        )
    }

    fun clearScanNews(ledger: Ledger): Ledger {
        val news = ledger.lastScan ?: return ledger
        return ledger.copy(lastScan = news.copy(reservationIds = emptyList(), unreadKeys = emptyList()))
    }

    fun mark(ledger: Ledger, tripId: String, item: ChecklistItem, mark: Mark?): Ledger =
        ledger.copy(trips = ledger.trips.map { trip ->
            if (trip.id != tripId) trip
            else trip.copy(marks = if (mark == null) trip.marks - item else trip.marks + (item to mark))
        })

    fun addCustomItem(ledger: Ledger, tripId: String, label: String): Ledger =
        ledger.copy(trips = ledger.trips.map { trip ->
            if (trip.id != tripId) trip
            else trip.copy(customItems = trip.customItems + CustomItem("item_${Ulid.next()}", label))
        })

    fun setCustomItem(ledger: Ledger, tripId: String, itemId: String, done: Boolean): Ledger =
        ledger.copy(trips = ledger.trips.map { trip ->
            if (trip.id != tripId) trip
            else trip.copy(customItems = trip.customItems.map { if (it.id == itemId) it.copy(done = done) else it })
        })

    fun removeCustomItem(ledger: Ledger, tripId: String, itemId: String): Ledger =
        ledger.copy(trips = ledger.trips.map { trip ->
            if (trip.id != tripId) trip else trip.copy(customItems = trip.customItems.filter { it.id != itemId })
        })

    /** A value equal to the email's own is no edit: storing it would hide what a later email corrects. */
    fun edit(ledger: Ledger, resId: String, field: EditableField, value: String?): Ledger =
        ledger.copy(reservations = ledger.reservations.map { r ->
            if (r.reservationId != resId) return@map r
            val asParsed = r.copy(edits = r.edits - field)
            val edited = if (value == null) asParsed else r.copy(edits = r.edits + (field to value))
            if (edited.effective().parsed == asParsed.effective().parsed) asParsed else edited
        })

    fun resetEdits(ledger: Ledger, resId: String): Ledger =
        ledger.copy(reservations = ledger.reservations.map { r ->
            if (r.reservationId == resId) r.copy(edits = emptyMap()) else r
        })

    fun addManual(
        ledger: Ledger,
        parsed: ParsedReservation,
        tripId: String? = null,
        unreadKey: String? = null,
    ): Ledger {
        val manual = parsed.copy(parseConfidence = ParseConfidence.MANUAL)
        val mail = unreadKey?.let { key -> ledger.unread.find { it.messageKey == key } }
        // Only mail you pointed at carries an origin. A hand entry of ordinary unread mail
        // has no message to open, and inventing one would make Open email a dead link.
        val origin = mail?.takeIf { it.flagged }?.messageOrigin()
        val seeded = Reservation.of(manual, origin = origin)
        val messageKey = origin?.let { NaturalKey.forMessage(it.accountEmail, it.messageId) }
        val keys = (NaturalKey.of(seeded.parsed, seeded.providerId) + listOfNotNull(messageKey)).distinct()
            .ifEmpty { listOf("manual|${seeded.reservationId}") }
        val row = seeded.copy(
            naturalKeys = keys,
            tripId = tripId,
            filing = if (tripId == null) Filing.INBOX else Filing.FILED,
        )
        val unread = if (unreadKey == null) ledger.unread else ledger.unread.map {
            if (it.messageKey == unreadKey) it.copy(state = UnreadMail.State.ENTERED) else it
        }
        return ledger.copy(reservations = ledger.reservations + row, unread = unread)
    }

    fun dismissUnread(ledger: Ledger, messageKey: String): Ledger =
        ledger.copy(unread = ledger.unread.map {
            if (it.messageKey == messageKey) it.copy(state = UnreadMail.State.DISMISSED) else it
        })

    fun restoreDismissed(ledger: Ledger, messageKey: String): Ledger =
        ledger.copy(unread = ledger.unread.map { mail ->
            if (mail.messageKey == messageKey && mail.state == UnreadMail.State.DISMISSED) {
                mail.copy(state = UnreadMail.State.NEW)
            } else mail
        })

    fun ignoreSender(ledger: Ledger, senderDomain: String): Ledger =
        ledger.copy(ignoredSenders = ledger.ignoredSenders + senderDomain.trim().lowercase(Locale.ROOT))

    fun unignoreSender(ledger: Ledger, senderDomain: String): Ledger {
        val domain = senderDomain.trim().lowercase(Locale.ROOT)
        return ledger.copy(ignoredSenders = ledger.ignoredSenders.filterNot { it.equals(domain, ignoreCase = true) }.toSet())
    }

    fun setHome(ledger: Ledger, homePlaces: List<String>): Ledger =
        ledger.copy(settings = ledger.settings.copy(homePlaces = homePlaces))

    fun setRegions(ledger: Ledger, regions: List<Region>): Ledger =
        ledger.copy(settings = ledger.settings.copy(regions = regions))

    fun setPlaceAliases(ledger: Ledger, placeAliases: List<PlaceAlias>): Ledger =
        ledger.copy(settings = ledger.settings.copy(placeAliases = placeAliases))

    fun setExportSheetId(ledger: Ledger, spreadsheetId: String): Ledger =
        ledger.copy(settings = ledger.settings.copy(exportSheetId = spreadsheetId))

    fun setHolidays(ledger: Ledger, holidays: List<Holiday>): Ledger =
        ledger.copy(settings = ledger.settings.copy(holidays = holidays))

    fun skipHoliday(ledger: Ledger, key: String): Ledger =
        ledger.copy(skippedHolidays = ledger.skippedHolidays + key)

    fun restoreHoliday(ledger: Ledger, key: String): Ledger =
        ledger.copy(skippedHolidays = ledger.skippedHolidays - key)
}

/** Account and message id are the two halves of [UnreadMail.messageKey]; the link is derived from them. */
private fun UnreadMail.messageOrigin(): MessageOrigin? {
    val split = messageKey.indexOf('|')
    if (split <= 0 || split == messageKey.lastIndex) return null
    return MessageOrigin(
        accountEmail = messageKey.substring(0, split),
        messageId = messageKey.substring(split + 1),
        receivedAt = receivedAt,
        senderDomain = senderDomain,
    )
}
