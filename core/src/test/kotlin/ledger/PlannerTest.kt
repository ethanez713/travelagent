package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlannerTest {
    private val cities = Cities(PlaceDirectory.airports, listOf("Chicago"))

    @Test
    fun `a booking inside a trip span proposes that trip`() {
        val planned = trip(name = "Draft", start = "2026-11-01", end = "2026-11-10")
        val booking = reservation(flight(departure = "2026-11-05T08:00", number = "6", confirmation = "IN"), "in")
        val ledger = Ledger(trips = listOf(planned))

        assertEquals(planned.id, Planner.propose(booking, ledger.trips, ledger, cities)?.id)
    }

    @Test
    fun `a draft catches a booking six days outside and a booked trip does not catch one two days outside`() {
        val draft = trip(name = "Draft", start = "2026-11-01", end = "2026-11-10")
        val booked = trip(name = "Booked", start = "2026-12-01", end = "2026-12-10")
        val filed = reservation(
            flight(departure = "2026-12-01T08:00", number = "9", confirmation = "BOOKED",
                from = "Chicago O'Hare (ORD)", to = "Denver (DEN)"),
            "filed",
        ).copy(tripId = booked.id, filing = Filing.FILED)
        val outsideDraft = reservation(flight(departure = "2026-11-16T08:00", number = "8", confirmation = "DRAFT"), "draft")
        val outsideBooked = reservation(flight(departure = "2026-12-12T08:00", number = "7", confirmation = "LATE"), "late")
        val ledger = Ledger(trips = listOf(draft, booked), reservations = listOf(filed))

        assertEquals(draft.id, Planner.propose(outsideDraft, ledger.trips, ledger, cities)?.id)
        assertNull(Planner.propose(outsideBooked, ledger.trips, ledger, cities))
    }

    @Test
    fun `a stored draft catches a booking one day outside and not two`() {
        val draft = trip(name = "Maybe", start = "2026-11-01", end = "2026-11-10").copy(draft = true)
        val ledger = Ledger(trips = listOf(draft))
        val next = reservation(flight(departure = "2026-11-11T08:00", number = "1", confirmation = "ONE"), "one")
        val later = reservation(flight(departure = "2026-11-12T08:00", number = "2", confirmation = "TWO"), "two")

        assertEquals(draft.id, Planner.propose(next, ledger.trips, ledger, cities)?.id)
        assertNull(Planner.propose(later, ledger.trips, ledger, cities))
    }

    @Test
    fun `a past booking filed by a scan turns its draft into a trip`() {
        val draft = trip(name = "Maybe", start = "2026-11-01", end = "2026-11-10").copy(draft = true)
        val booking = reservation(flight(departure = "2026-11-05T08:00", number = "3", confirmation = "PAST"), "past")
        val ledger = Ledger(trips = listOf(draft), reservations = listOf(booking))

        val filed = Absorb.fileThePast(ledger, LocalDate.parse("2026-12-01"), cities)

        assertEquals(draft.id, filed.reservations.single().tripId)
        assertEquals(listOf(draft.copy(draft = false)), filed.trips)
    }

    @Test
    fun `between overlapping trips the one whose destination the booking touches wins`() {
        val denver = trip(name = "Denver", start = "2026-11-01", end = "2026-11-08").copy(destination = "Denver")
        val dallas = trip(name = "Dallas", start = "2026-11-01", end = "2026-11-20").copy(destination = "Dallas")
        val stay = reservation(
            lodging(checkIn = "2026-11-01", checkOut = "2026-11-11", confirmation = "DEN").copy(fromName = "Denver, CO"),
            "stay",
        )
        val ledger = Ledger(trips = listOf(dallas, denver))

        assertEquals(denver.id, Planner.propose(stay, ledger.trips, ledger, cities)?.id)
    }

    @Test
    fun `with home set an outbound and a return a week later are one suggestion`() {
        val outbound = reservation(
            flight(from = "Chicago O'Hare (ORD)", to = "Portland (PDX)",
                departure = "2026-11-21T08:00", number = "1", confirmation = "OUT"),
            "out",
        )
        val returning = reservation(
            flight(from = "Portland (PDX)", to = "Chicago O'Hare (ORD)",
                departure = "2026-11-29T18:00", number = "2", confirmation = "BACK"),
            "back",
        )

        val suggestions = TripClusterer.suggest(listOf(outbound, returning), cities, emptySet())

        assertEquals(1, suggestions.size)
        assertEquals(2, suggestions.single().members.size)
    }

    @Test
    fun `with home set a return home joins the open trip even when the cities do not chain`() {
        val outbound = reservation(
            flight(from = "Chicago O'Hare (ORD)", to = "Denver (DEN)",
                departure = "2026-11-21T08:00", number = "1", confirmation = "OUT"),
            "out",
        )
        val returning = reservation(
            flight(from = "Seattle (SEA)", to = "Chicago O'Hare (ORD)",
                departure = "2026-11-29T18:00", number = "2", confirmation = "BACK"),
            "back",
        )

        val suggestions = TripClusterer.suggest(listOf(outbound, returning), cities, emptySet())

        assertEquals(1, suggestions.size)
        assertEquals(2, suggestions.single().members.size)
    }

    @Test
    fun `an open trip catches its return and a closed trip wins a booking inside its dates`() {
        val open = trip(name = "Portland", start = null, end = null)
        val outbound = reservation(
            flight(from = "Chicago O'Hare (ORD)", to = "Portland (PDX)",
                departure = "2026-11-21T08:00", number = "1", confirmation = "OUT"),
            "out",
        ).copy(tripId = open.id, filing = Filing.FILED)
        val returning = reservation(
            flight(from = "Portland (PDX)", to = "Chicago O'Hare (ORD)",
                departure = "2026-11-29T18:00", number = "2", confirmation = "BACK"),
            "back",
        )
        val closed = trip(name = "December", start = "2026-12-02", end = "2026-12-05")
        val duringClosed = reservation(
            flight(from = "Denver (DEN)", to = "Dallas (DFW)",
                departure = "2026-12-03T08:00", number = "3", confirmation = "MID"),
            "mid",
        )
        val ledger = Ledger(trips = listOf(open), reservations = listOf(outbound))

        assertEquals(open.id, Planner.propose(returning, ledger.trips, ledger, cities)?.id)
        val both = ledger.copy(trips = listOf(open, closed))
        assertEquals(closed.id, Planner.propose(duringClosed, both.trips, both, cities)?.id)
    }

    @Test
    fun `a booking inside the days your flights extend a planned trip to is proposed it`() {
        val planned = trip(name = "Denver", start = "2026-11-03", end = "2026-11-08")
        val returning = reservation(
            flight(from = "Denver (DEN)", to = "Chicago O'Hare (ORD)",
                departure = "2026-11-14T08:00", number = "9", confirmation = "BACK"),
            "back",
        ).copy(tripId = planned.id, filing = Filing.FILED)
        val stay = reservation(lodging(checkIn = "2026-11-11", checkOut = "2026-11-14"), "stay")
        val ledger = Ledger(trips = listOf(planned), reservations = listOf(returning))

        assertEquals(planned.id, Planner.propose(stay, ledger.trips, ledger, cities)?.id)
    }
}
