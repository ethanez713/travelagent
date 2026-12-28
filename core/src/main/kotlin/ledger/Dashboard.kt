package ledger

import java.time.Instant
import java.time.LocalDate
import java.util.Locale

data class TripView(
    val trip: Trip,
    val suggested: Boolean,
    val start: LocalDate?,
    val end: LocalDate?,
    val members: List<Reservation>,
    val background: List<Reservation>,
    val checklist: TripChecklist,
    val done: Int,
    val total: Int,
    /** Inbox bookings proposed for this trip; a suggested trip's are its members. */
    val pending: List<Reservation> = emptyList(),
    val stops: List<Stop> = emptyList(),
    val title: String = trip.displayName,
    val ribbon: List<RibbonPiece> = emptyList(),
) {
    val draft: Boolean get() = trip.draft

    fun item(item: ChecklistItem): ItemResult? = checklist.items.firstOrNull { it.item == item }
}

sealed class InboxItem {
    data class File(
        val reservation: Reservation,
        val proposed: Trip?,
    ) : InboxItem()

    data class Change(
        val candidate: MergeCandidate,
        val older: Reservation,
        val newer: Reservation,
    ) : InboxItem()
}

private val InboxItem.firstDay: LocalDate?
    get() = when (this) {
        is InboxItem.File -> reservation
        is InboxItem.Change -> newer
    }.effective().dateSpan?.start

/** A reservation the latest scan added, and where it stands in the ledger now. */
data class NewsBooking(val reservation: Reservation, val where: String)

data class Dashboard(
    val upcoming: List<TripView>,
    val past: List<TripView>,
    val inbox: List<InboxItem>,
    /** The inbox items no upcoming trip shows as its own. */
    val toSort: List<InboxItem>,
    val unread: List<UnreadMail>,
    /** New reservations from [Ledger.lastScan] that are still in the ledger, in that order. */
    val news: List<NewsBooking> = emptyList(),
    /** Unreadable mail [Ledger.lastScan] added that is still in [unread]. */
    val newsUnread: List<String> = emptyList(),
) {
    val unreadCount: Int get() = unread.size

    /**
     * Inbox items that ask something of you: [toSort], and the bookings an upcoming trip is waiting
     * to be given. A suggested trip asks about its own bookings together, so they are not here.
     */
    val asking: List<InboxItem> get() {
        val open = toSort.toSet()
        val waiting = upcoming.filterNot { it.suggested }.flatMap { it.pending }.map { it.reservationId }.toSet()
        return inbox.filter { it in open || (it is InboxItem.File && it.reservation.reservationId in waiting) }
            .sortedBy { it.firstDay ?: LocalDate.MAX }
    }

    /** Mail you labelled, which waits for you however old it is. */
    val labelled: List<UnreadMail> get() = unread.filter { it.flagged }

    /** What is waiting for an answer. Mail that merely could not be read can be left alone. */
    val answersWanted: Int get() = asking.size + labelled.size

    companion object {
        fun of(ledger: Ledger, today: LocalDate, places: PlaceDirectory): Dashboard {
            val cities = Cities.of(ledger.settings, places)
            val real = ledger.trips.map { trip ->
                val members = ledger.reservations.filter { it.tripId == trip.id && it.filing == Filing.FILED }
                view(trip, members, cities, ledger, trip.suggested)
            }
            val draftTrips = holidayDrafts(ledger, today, real)
            val draftViews = draftTrips.map { trip ->
                view(trip, emptyList(), cities, ledger, suggested = false)
            }
            val inboxTravel = ledger.reservations.filter { r ->
                val effective = r.effective()
                r.filing == Filing.INBOX && r.supersededBy == null &&
                    effective.bookingStatus != BookingStatus.CANCELLED &&
                    (effective.type.isTravel || effective.type == ReservationType.LODGING)
            }
            val proposed = inboxTravel.associateWith {
                Planner.propose(it, ledger.trips + draftTrips, ledger, cities)
            }
            val unproposed = inboxTravel.filter { proposed[it] == null && !it.loose }
            val taken = ledger.trips.map { it.name }.toSet()
            val suggestions = TripClusterer.suggest(unproposed, cities, taken)
                .filterNot { suggestion -> suggestion.members.all { it.isOver(today) } }
            val suggestionOf = suggestions.flatMap { suggestion ->
                suggestion.members.map { it.reservationId to suggestion }
            }.toMap()
            val suggestedViews = suggestions.map { suggestion ->
                view(suggestion.trip, suggestion.members, cities, ledger, suggested = true)
            }
            val cutoff = today.minusDays(7)
            val files = inboxTravel.map { reservation ->
                InboxItem.File(reservation, proposed[reservation] ?: suggestionOf[reservation.reservationId]?.trip)
            }
            val pendingOf = files.filter { it.proposed != null }
                .groupBy({ it.proposed!!.id }, { it.reservation })
            val (past, upcoming) = (real + draftViews + suggestedViews)
                .map { it.copy(pending = pendingOf[it.trip.id].orEmpty()) }
                .partition { isPast(it, cutoff) }
            val upcomingSorted = upcoming.sortedWith(compareBy<TripView, LocalDate?>(nullsLast()) { it.start }.thenBy { it.trip.id })
            val pastSorted = past.sortedWith(compareByDescending<TripView, LocalDate?>(nullsLast()) { it.end }.thenByDescending { it.start })
            val upcomingIds = upcomingSorted.map { it.trip.id }.toSet()
            val changes = changes(ledger, today)
            val ignored = ledger.ignoredSenders
            val byId = ledger.reservations.associateBy { it.reservationId }
            val views = upcomingSorted + pastSorted
            val unread = ledger.unread
                .filter { it.state == UnreadMail.State.NEW }
                .filter { mail ->
                    mail.flagged ||
                        (mail.senderDomain?.lowercase(Locale.ROOT) !in ignored &&
                            !Suppression.isNonTravelSender(mail.senderDomain))
                }
                .sortedWith(compareByDescending<UnreadMail> { it.flagged }.thenByDescending { it.receivedAt })
            val unreadKeys = unread.mapTo(HashSet()) { it.messageKey }
            // A loose booking is never clustered, so hiding it once it is over would leave it nowhere.
            return Dashboard(
                upcoming = upcomingSorted,
                past = pastSorted,
                inbox = files + changes,
                toSort = changes + files.filter { file ->
                    file.proposed?.id !in upcomingIds && (file.reservation.loose || !file.reservation.isOver(today))
                },
                unread = unread,
                news = ledger.lastScan?.reservationIds.orEmpty().distinct().mapNotNull { byId[it] }.map { reservation ->
                    NewsBooking(reservation, whereNews(reservation, files, views, upcomingIds))
                },
                newsUnread = ledger.lastScan?.unreadKeys.orEmpty().filter { it in unreadKeys },
            )
        }

        private fun whereNews(
            reservation: Reservation,
            files: List<InboxItem.File>,
            views: List<TripView>,
            upcomingIds: Set<String>,
        ): String = when {
            reservation.filing == Filing.NOT_MINE -> "not mine"
            reservation.effective().bookingStatus == BookingStatus.CANCELLED -> "cancelled"
            reservation.filing == Filing.FILED -> {
                val name = views.find { it.trip.id == reservation.tripId }?.title
                if (name == null) "to sort" else "on trip $name"
            }
            reservation.filing == Filing.BACKGROUND -> {
                val hosts = views.filter { view ->
                    view.background.any { it.reservationId == reservation.reservationId }
                }
                val host = hosts.firstOrNull { !it.suggested } ?: hosts.firstOrNull()
                if (host == null) "on no trip" else "during trip ${host.title}"
            }
            else -> {
                val proposed = files.find { it.reservation.reservationId == reservation.reservationId }?.proposed
                val title = views.find { it.trip.id == proposed?.id }?.title
                when {
                    proposed == null -> "to sort"
                    proposed.suggested -> "in a suggested trip $title"
                    proposed.id in upcomingIds -> "waiting to be added to trip $title"
                    else -> "to sort"
                }
            }
        }

        private fun isPast(view: TripView, cutoff: LocalDate): Boolean {
            val end = view.end
            if (end != null) return end < cutoff
            val latest = view.members.mapNotNull { it.effective().dateSpan?.endInclusive }.maxOrNull() ?: return false
            return latest < cutoff
        }

        private fun holidayDrafts(ledger: Ledger, today: LocalDate, real: List<TripView>): List<Trip> {
            val claimed = ledger.trips.mapNotNull { it.holiday }.toSet()
            return ledger.settings.holidays.mapNotNull { holiday ->
                if (!holiday.on) return@mapNotNull null
                val next = HolidayDrafts.next(holiday, today) ?: return@mapNotNull null
                if (next.key in ledger.skippedHolidays || next.key in claimed) return@mapNotNull null
                if (real.any { it.containsDate(next.date) }) return@mapNotNull null
                Trip(
                    name = holiday.name,
                    plannedStart = next.block.start,
                    plannedEnd = next.block.endInclusive,
                    destination = holiday.destination,
                    id = "trip_" + slug(next.key),
                    holiday = next.key,
                    draft = true,
                )
            }
        }

        private fun TripView.containsDate(date: LocalDate): Boolean {
            val from = start ?: return false
            // No end means that one day. An open-ended trip would swallow every later holiday.
            val to = end ?: from
            return date in minOf(from, to)..maxOf(from, to)
        }

        private fun view(
            trip: Trip,
            members: List<Reservation>,
            cities: Cities,
            ledger: Ledger,
            suggested: Boolean,
        ): TripView {
            val span = TripDates.of(trip, members, cities)
            val checklist = Checklist.evaluate(trip, members, cities)
            val done = checklist.items.count {
                it.state == ItemResult.State.DONE ||
                    it.state == ItemResult.State.NOT_NEEDED ||
                    it.state == ItemResult.State.HANDLED
            }
            val stops = TripStops.of(members, cities)
            return TripView(
                trip = trip,
                suggested = suggested,
                // A trip begins by its first booking at the latest; an unknown end stays unknown,
                // because a missing way home is what the checklist is there to show.
                start = span.start ?: members.mapNotNull { it.effective().dateSpan?.start }.minOrNull(),
                end = span.end,
                members = members,
                background = backgroundIn(ledger, span),
                checklist = checklist,
                done = done,
                total = checklist.items.size,
                stops = stops,
                title = tripTitle(trip, stops),
                ribbon = Ribbon.of(trip, members, span, checklist, cities),
            )
        }

        private fun backgroundIn(ledger: Ledger, span: TripDates.Span): List<Reservation> {
            val start = span.start ?: return emptyList()
            val end = span.end ?: return emptyList()
            return ledger.reservations.filter { r ->
                if (r.filing != Filing.BACKGROUND || r.supersededBy != null) return@filter false
                val dates = r.effective().dateSpan ?: return@filter false
                dates.start >= start && dates.endInclusive <= end
            }
        }

        /** A change between two bookings that are both over asks nothing of you. */
        private fun changes(ledger: Ledger, today: LocalDate): List<InboxItem.Change> {
            val pool = ledger.reservations.filter {
                it.supersededBy == null && (it.filing == Filing.FILED || it.filing == Filing.INBOX)
            }
            val byId = pool.associateBy { it.reservationId }
            val corrected = pool.map { it.effective() }
            val seen = mutableSetOf<Pair<String, String>>()
            val found = mutableListOf<InboxItem.Change>()
            for (signal in corrected) {
                val others = corrected.filter { it.reservationId != signal.reservationId }
                for (candidate in SoftMatch.candidates(signal, others)) {
                    val ids = candidate.reservationIds
                    if (ids.size < 2) continue
                    val key = ids.sorted().let { it[0] to it[1] }
                    if (!seen.add(key)) continue
                    if (keptApartKey(key.first, key.second) in ledger.keptApart) continue
                    val rows = ids.mapNotNull { byId[it] }
                    if (rows.size < 2) continue
                    if (rows.all { it.isOver(today) }) continue
                    val ordered = rows.sortedWith(
                        compareBy({ it.origin?.receivedAt ?: Instant.EPOCH }, { it.reservationId }),
                    )
                    found += InboxItem.Change(candidate, ordered[0], ordered[1])
                }
            }
            return found
        }
    }
}

/** A booking whose last day is before [today]. One with no date is never over: it still needs a place. */
fun Reservation.isOver(today: LocalDate): Boolean =
    effective().dateSpan?.endInclusive?.let { it < today } == true
