package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
            flight(number = "100", departure = "2026-10-02T09:00", confirmation = "PAST1",
                from = "Chicago O'Hare (ORD)", to = "Denver (DEN)"),
            "old",
            "2026-09-01T00:00:00Z",
        ).copy(tripId = past.id, filing = Filing.FILED)
        val newer = reservation(
            flight(number = "100", departure = "2026-10-03T09:00", confirmation = "PAST1",
                from = "Chicago O'Hare (ORD)", to = "Denver (DEN)"),
            "new",
            "2026-09-15T00:00:00Z",
        ).copy(tripId = past.id, filing = Filing.FILED)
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
}
