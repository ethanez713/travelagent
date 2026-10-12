package ledger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DashboardTest {
    @Test
    fun `upcoming past inbox and a rebooking then replace`() {
        val today = LocalDate.parse("2026-11-01")
        val upcoming = trip(name = "Portland", start = "2026-11-10", end = "2026-11-20")
        val past = trip(name = "October", start = "2026-10-01", end = "2026-10-05")
        val going = reservation(
            flight(number = "200", departure = "2026-11-10T08:00", confirmation = "UP1",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "up",
            "2026-08-01T00:00:00Z",
        ).copy(tripId = upcoming.id, filing = Filing.FILED)
        val older = reservation(
            flight(number = "100", departure = "2026-11-12T09:00", confirmation = "CHG1",
                from = "Portland (PDX)", to = "Denver (DEN)"),
            "old",
            "2026-09-01T00:00:00Z",
        ).copy(tripId = upcoming.id, filing = Filing.FILED)
        val newer = reservation(
            flight(number = "100", departure = "2026-11-13T09:00", confirmation = "CHG1",
                from = "Portland (PDX)", to = "Denver (DEN)"),
            "new",
            "2026-09-15T00:00:00Z",
        ).copy(tripId = upcoming.id, filing = Filing.FILED)
        val inbox = reservation(
            flight(number = "300", departure = "2026-11-15T08:00", confirmation = "IN1",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "in",
            "2026-08-02T00:00:00Z",
        )
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago")),
            trips = listOf(upcoming, past),
            reservations = listOf(going, older, newer, inbox),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertEquals(1, dashboard.upcoming.size)
        assertEquals(upcoming.id, dashboard.upcoming.single().trip.id)
        assertEquals(ChecklistItem.GETTING_BACK, dashboard.upcoming.single().firstMissing?.item)
        assertEquals(1, dashboard.past.size)
        assertEquals(past.id, dashboard.past.single().trip.id)
        val file = dashboard.inbox.filterIsInstance<InboxItem.File>().single()
        assertEquals(inbox.reservationId, file.reservation.reservationId)
        assertEquals(upcoming.id, file.proposed?.id)
        assertFalse(file.proposedIsSuggested)
        assertEquals(listOf(inbox.reservationId), dashboard.upcoming.single().pending.map { it.reservationId })
        assertTrue(dashboard.toSort.all { it is InboxItem.Change })
        val change = dashboard.inbox.filterIsInstance<InboxItem.Change>().single()
        assertEquals(older.reservationId, change.older.reservationId)
        assertEquals(newer.reservationId, change.newer.reservationId)

        val replaced = Dashboard.of(
            Actions.replace(ledger, older.reservationId, newer.reservationId),
            today,
            PlaceDirectory.airports,
        )
        assertTrue(replaced.inbox.none { it is InboxItem.Change })
        val evidence = (replaced.upcoming + replaced.past).flatMap { view -> view.checklist.items.flatMap { it.evidence } }
        assertTrue(evidence.none { it.reservationId == older.reservationId })
    }

    @Test
    fun `a one way trip is past from its flight date when it has no end`() {
        val today = LocalDate.parse("2026-09-30")
        val march = trip(name = "March", start = null, end = null)
        val november = trip(name = "November", start = null, end = null)
        val oldFlight = reservation(
            flight(from = "Chicago O'Hare (ORD)", to = "Denver (DEN)",
                departure = "2026-03-05T08:00", number = "1", confirmation = "OLD"),
            "old",
        ).copy(tripId = march.id, filing = Filing.FILED)
        val laterFlight = reservation(
            flight(from = "Chicago O'Hare (ORD)", to = "Portland (PDX)",
                departure = "2026-11-21T08:00", number = "2", confirmation = "LATER"),
            "later",
        ).copy(tripId = november.id, filing = Filing.FILED)
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago")),
            trips = listOf(march, november),
            reservations = listOf(oldFlight, laterFlight),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertEquals(listOf(march.id), dashboard.past.map { it.trip.id })
        assertEquals(listOf(november.id), dashboard.upcoming.map { it.trip.id })
    }

    @Test
    fun `a booking proposed for a past trip, or for none, is left to sort`() {
        val today = LocalDate.parse("2026-09-28")
        val august = trip(name = "August", start = null, end = null)
        val out = reservation(
            flight(number = "1", departure = "2026-08-23T08:00", confirmation = "OUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "out",
        ).copy(tripId = august.id, filing = Filing.FILED)
        val back = reservation(
            flight(number = "2", departure = "2026-09-28T18:00", confirmation = "BACK",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "back",
        )
        val undated = reservation(
            flight(number = "3", confirmation = "UNDATED", from = "Verona", to = "Trieste").copy(start = null),
            "undated",
        )
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago")),
            trips = listOf(august),
            reservations = listOf(out, back, undated),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertTrue(dashboard.upcoming.isEmpty())
        val sorted = dashboard.toSort.filterIsInstance<InboxItem.File>()
        assertEquals(setOf(back.reservationId, undated.reservationId), sorted.map { it.reservation.reservationId }.toSet())
        assertEquals(august.id, sorted.single { it.reservation.reservationId == back.reservationId }.proposed?.id)
        assertEquals(listOf(back.reservationId), dashboard.past.single().pending.map { it.reservationId })
    }

    @Test
    fun `a finished booking is not surfaced, but one ending today or with no date is`() {
        val today = LocalDate.parse("2026-10-02")
        fun inbox(number: String, departure: String) = reservation(
            flight(number = number, departure = departure, confirmation = "C$number",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "m$number",
        )
        val yesterday = inbox("1", "2026-08-01T18:00")
        val ending = inbox("2", "2026-10-02T18:00")
        val undated = reservation(
            flight(number = "3", confirmation = "C3", from = "Verona", to = "Trieste").copy(start = null),
            "m3",
        )
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago")),
            reservations = listOf(yesterday, ending, undated),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        val sorted = dashboard.toSort.filterIsInstance<InboxItem.File>().map { it.reservation.reservationId }.toSet()
        val suggested = dashboard.upcoming.flatMap { it.pending }.map { it.reservationId }.toSet()
        assertFalse(yesterday.reservationId in sorted + suggested)
        assertTrue(ending.reservationId in suggested)
        assertTrue(undated.reservationId in sorted)
    }

    @Test
    fun `a suggestion made only of finished bookings is shown nowhere`() {
        val today = LocalDate.parse("2026-10-02")
        val out = reservation(
            flight(number = "1", departure = "2026-09-10T08:00", confirmation = "OUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "out",
        )
        val back = reservation(
            flight(number = "2", departure = "2026-09-14T08:00", confirmation = "BACK",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "back",
        )
        val ledger = Ledger(settings = Settings(homePlaces = listOf("Chicago")), reservations = listOf(out, back))

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertTrue(dashboard.upcoming.isEmpty())
        assertTrue(dashboard.past.isEmpty())
        assertTrue(dashboard.toSort.isEmpty())
    }

    @Test
    fun `a change between two bookings that are both over is not left to sort`() {
        val today = LocalDate.parse("2026-10-02")
        fun filed(departure: String, message: String, received: String) = reservation(
            flight(number = "100", departure = departure, confirmation = "CHG1",
                from = "Portland (PDX)", to = "Denver (DEN)"),
            message,
            received,
        )
        val older = filed("2026-10-01T09:00", "old", "2026-08-01T00:00:00Z")
        val newer = filed("2026-10-01T10:00", "new", "2026-09-01T00:00:00Z")
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago")),
            reservations = listOf(older, newer),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertTrue(dashboard.toSort.none { it is InboxItem.Change })
    }

    @Test
    fun `a suggested trip's members are its pending bookings and are not left to sort`() {
        val today = LocalDate.parse("2026-10-02")
        val out = reservation(
            flight(number = "1", departure = "2026-11-21T08:00", confirmation = "OUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "out",
        )
        val ledger = Ledger(settings = Settings(homePlaces = listOf("Chicago")), reservations = listOf(out))

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        val suggested = dashboard.upcoming.single()
        assertTrue(suggested.suggested)
        assertEquals(listOf(out.reservationId), suggested.pending.map { it.reservationId })
        assertTrue(dashboard.toSort.isEmpty())
    }

    @Test
    fun `unread mail is new, from a sender not ignored, newest first`() {
        fun mail(key: String, sender: String, at: String, state: UnreadMail.State = UnreadMail.State.NEW) =
            UnreadMail(key, "subject $key", sender, java.time.Instant.parse(at), "link", state)
        val ledger = Actions.ignoreSender(
            Ledger(unread = listOf(
                mail("a", "airline.example", "2026-09-01T00:00:00Z"),
                mail("b", "Noise.example", "2026-09-02T00:00:00Z"),
                mail("c", "airline.example", "2026-09-03T00:00:00Z"),
                mail("d", "airline.example", "2026-09-04T00:00:00Z", UnreadMail.State.DISMISSED),
                mail("e", "notification.capitalone.com", "2026-09-05T00:00:00Z"),
            )),
            "noise.example",
        )

        val dashboard = Dashboard.of(ledger, LocalDate.parse("2026-10-02"), PlaceDirectory.airports)

        assertEquals(listOf("c", "a"), dashboard.unread.map { it.messageKey })
        assertEquals(2, dashboard.unreadCount)
    }

    @Test
    fun `flagged mail is listed first and is not hidden by an ignored or non-travel sender`() {
        fun mail(key: String, sender: String, at: String, flagged: Boolean = false, state: UnreadMail.State = UnreadMail.State.NEW) =
            UnreadMail(key, "subject $key", sender, java.time.Instant.parse(at), "link", state, flagged)
        val ledger = Actions.ignoreSender(
            Ledger(unread = listOf(
                mail("plain-new", "airline.example", "2026-09-03T00:00:00Z"),
                mail("plain-old", "airline.example", "2026-09-01T00:00:00Z"),
                mail("flagged-old", "noise.example", "2026-08-01T00:00:00Z", flagged = true),
                mail("flagged-card", "notification.capitalone.com", "2026-08-02T00:00:00Z", flagged = true),
                mail("card", "notification.capitalone.com", "2026-09-05T00:00:00Z"),
                mail("dismissed", "airline.example", "2026-09-06T00:00:00Z", flagged = true, state = UnreadMail.State.DISMISSED),
            )),
            "noise.example",
        )

        val dashboard = Dashboard.of(ledger, LocalDate.parse("2026-10-02"), PlaceDirectory.airports)

        assertEquals(
            listOf("flagged-card", "flagged-old", "plain-new", "plain-old"),
            dashboard.unread.map { it.messageKey },
        )
    }

    @Test
    fun `a missing bed carries the nights it leaves uncovered`() {
        val planned = trip(name = "Portland", start = "2026-11-10", end = "2026-11-13")
        val dashboard = Dashboard.of(Ledger(trips = listOf(planned)), LocalDate.parse("2026-10-02"), PlaceDirectory.airports)
        val beds = dashboard.upcoming.single().checklist.items.single { it.item == ChecklistItem.BEDS }
        assertEquals(listOf("2026-11-10", "2026-11-11", "2026-11-12").map(LocalDate::parse), beds.nights)
    }

    @Test
    fun `a loose booking is not suggested, and one already over still waits to be sorted`() {
        val today = LocalDate.parse("2026-10-02")
        val future = reservation(
            flight(number = "1", departure = "2026-11-21T08:00", confirmation = "FUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "future",
        ).copy(loose = true)
        val over = reservation(
            flight(number = "2", departure = "2026-09-01T08:00", confirmation = "OLD",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "over",
        ).copy(loose = true)
        val dashboard = Dashboard.of(
            Ledger(settings = Settings(homePlaces = listOf("Chicago")), reservations = listOf(future, over)),
            today,
            PlaceDirectory.airports,
        )

        assertTrue((dashboard.upcoming + dashboard.past).none { it.suggested })
        val sorted = dashboard.toSort.filterIsInstance<InboxItem.File>()
        assertEquals(setOf(future.reservationId, over.reservationId), sorted.map { it.reservation.reservationId }.toSet())
        assertTrue(sorted.all { it.proposed == null })
    }

    @Test
    fun `a loose booking is still proposed to an existing trip`() {
        val today = LocalDate.parse("2026-10-02")
        val planned = trip(name = "Portland", start = "2026-11-10", end = "2026-11-20")
        val row = reservation(
            flight(number = "200", departure = "2026-11-10T08:00", confirmation = "UP1",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "up",
        ).copy(loose = true)
        val dashboard = Dashboard.of(
            Ledger(
                settings = Settings(homePlaces = listOf("Chicago")),
                trips = listOf(planned),
                reservations = listOf(row),
            ),
            today,
            PlaceDirectory.airports,
        )

        assertTrue((dashboard.upcoming + dashboard.past).none { it.suggested })
        val file = dashboard.inbox.filterIsInstance<InboxItem.File>().single()
        assertEquals(planned.id, file.proposed?.id)
        assertFalse(file.proposedIsSuggested)
        assertEquals(listOf(row.reservationId), dashboard.upcoming.single().pending.map { it.reservationId })
    }

    @Test
    fun `a car rental on its own is left to sort with no proposed trip`() {
        val today = LocalDate.parse("2026-10-02")
        val rental = reservation(car(), "car")
        val dashboard = Dashboard.of(
            Ledger(settings = Settings(homePlaces = listOf("Chicago")), reservations = listOf(rental)),
            today,
            PlaceDirectory.airports,
        )

        assertTrue((dashboard.upcoming + dashboard.past).none { it.suggested })
        val file = dashboard.toSort.filterIsInstance<InboxItem.File>().single()
        assertEquals(rental.reservationId, file.reservation.reservationId)
        assertNull(file.proposed)
    }

    @Test
    fun `news from the last scan says where each new booking stands, and clearing it empties the list`() {
        val today = LocalDate.parse("2026-11-01")
        val at = Instant.parse("2026-11-01T06:00:00Z")
        val planned = trip(name = "Portland", start = "2026-11-10", end = "2026-11-20")
        val filed = reservation(
            flight(number = "200", departure = "2026-11-10T08:00", confirmation = "UP1",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "filed",
        ).copy(tripId = planned.id, filing = Filing.FILED)
        val proposed = reservation(
            flight(number = "300", departure = "2026-11-20T08:00", confirmation = "IN1",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "proposed",
        )
        val unplaced = reservation(flight(number = "9", confirmation = "NOPE").copy(start = null), "undated")
        val dinner = reservation(
            ParsedReservation(
                ReservationType.DINING, BookingStatus.CONFIRMED, "Al Forno",
                start = WallTime.dateTime(LocalDateTime.parse("2026-11-12T19:30")),
            ),
            "dinner",
        ).copy(filing = Filing.BACKGROUND)
        val rows = listOf(filed, proposed, unplaced, dinner)
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago")),
            trips = listOf(planned),
            reservations = rows,
            lastScan = ScanNews(at, rows.map { it.reservationId } + "gone", listOf("a@example.com|m9")),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertEquals(
            listOf("on trip Portland", "waiting to be added to trip Portland", "to sort", "during trip Portland"),
            dashboard.news.map { it.where },
        )
        assertEquals(listOf("a@example.com|m9"), dashboard.newsUnread)

        val cleared = Actions.clearScanNews(ledger)
        assertEquals(ScanNews(at), cleared.lastScan)
        assertTrue(Dashboard.of(cleared, today, PlaceDirectory.airports).news.isEmpty())
    }
}
