package ledger

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChecklistTest {
    private val cities = Cities(PlaceDirectory.airports, listOf("Chicago"))

    @Test
    fun `a one way out of home leaves the return missing and the nights unknown`() {
        val outbound = booked("Chicago O'Hare (ORD)", "Portland (PDX)", "2026-11-21T08:00", "1", "OUT")
        val result = Checklist.evaluate(trip(name = "Portland", start = null, end = null), listOf(outbound), cities)

        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.GETTING_THERE).state)
        assertEquals(ItemResult.State.MISSING, result.item(ChecklistItem.GETTING_BACK).state)
        assertEquals(ItemResult.State.UNKNOWN, result.item(ChecklistItem.BEDS).state)
        assertEquals(ItemResult.State.MISSING, result.item(ChecklistItem.GETTING_AROUND).state)
    }

    @Test
    fun `a round trip with no stay is missing the eight nights away`() {
        val outbound = booked("Chicago O'Hare (ORD)", "Portland (PDX)", "2026-11-21T08:00", "1", "OUT")
        val returning = booked("Portland (PDX)", "Chicago O'Hare (ORD)", "2026-11-29T18:00", "2", "BACK")
        val beds = Checklist.evaluate(
            trip(name = "Portland", start = null, end = null),
            listOf(outbound, returning),
            cities,
        ).item(ChecklistItem.BEDS)

        assertEquals(ItemResult.State.MISSING, beds.state)
        val nights = (0L..7L).map { LocalDate.parse("2026-11-21").plusDays(it).toString() }
        assertEquals(nights.joinToString(", "), beds.detail)
    }

    @Test
    fun `a covered trip is done except getting around until it is marked`() {
        val outbound = booked("Chicago Midway (MDW)", "Buenos Aires (EZE)", "2026-03-05T08:00", "1", "OUT")
        val stay = reservation(lodging(checkIn = "2026-03-05", checkOut = "2026-03-08", confirmation = "STAY"), "stay")
        val returning = booked("Buenos Aires (EZE)", "Chicago Midway (MDW)", "2026-03-08T18:00", "2", "BACK")
        val members = listOf(outbound, stay, returning)
        val planned = trip(name = "Mexico", start = null, end = null)
        val result = Checklist.evaluate(planned, members, cities)

        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.GETTING_THERE).state)
        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.GETTING_BACK).state)
        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.BEDS).state)
        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.CONNECTIONS).state)
        assertEquals(ItemResult.State.MISSING, result.item(ChecklistItem.GETTING_AROUND).state)

        val marked = planned.copy(marks = mapOf(ChecklistItem.GETTING_AROUND to Mark(Mark.Kind.NOT_NEEDED)))
        assertEquals(
            ItemResult.State.NOT_NEEDED,
            Checklist.evaluate(marked, members, cities).item(ChecklistItem.GETTING_AROUND).state,
        )
    }

    @Test
    fun `a gap between stays names that night`() {
        val first = reservation(lodging(checkIn = "2026-12-10", checkOut = "2026-12-12", confirmation = "A"), "a")
        val second = reservation(lodging(checkIn = "2026-12-13", checkOut = "2026-12-14", confirmation = "B"), "b")
        val beds = Checklist.evaluate(
            trip(name = "December", start = "2026-12-10", end = "2026-12-14"),
            listOf(first, second),
            cities,
        ).item(ChecklistItem.BEDS)

        assertEquals(ItemResult.State.MISSING, beds.state)
        assertEquals("2026-12-12", beds.detail)
    }

    @Test
    fun `an overnight leg covers the night of its departure`() {
        val leg = reservation(
            flight(
                from = "Denver (DEN)",
                to = "San Francisco (SFO)",
                departure = "2026-12-12T22:00",
                number = "77",
                confirmation = "NIGHT",
            ).copy(end = WallTime.dateTime(LocalDateTime.parse("2026-12-13T06:00"))),
            "night",
        )
        val beds = Checklist.evaluate(
            trip(name = "Overnight", start = "2026-12-12", end = "2026-12-13"),
            listOf(leg),
            cities,
        ).item(ChecklistItem.BEDS)

        assertEquals(ItemResult.State.DONE, beds.state)
        assertTrue(beds.evidence.contains(leg))
    }

    @Test
    fun `connections are done along a chain missing across a city break and unknown when a city does not resolve`() {
        val connected = Checklist.evaluate(
            trip(name = "Boise", start = null, end = null),
            listOf(
                booked("Chicago O'Hare (ORD)", "Denver (DEN)", "2026-12-01T08:00", "1", "C1"),
                booked("Denver (DEN)", "Boise (BOI)", "2026-12-01T14:00", "2", "C2"),
            ),
            cities,
        )
        assertEquals(ItemResult.State.DONE, connected.item(ChecklistItem.CONNECTIONS).state)

        val broken = Checklist.evaluate(
            trip(name = "Mexico", start = null, end = null),
            listOf(
                booked("Chicago Midway (MDW)", "Buenos Aires (EZE)", "2026-03-05T08:00", "3", "C3"),
                booked("Cancun (CUN)", "Chicago Midway (MDW)", "2026-03-08T18:00", "4", "C4"),
            ),
            cities,
        ).item(ChecklistItem.CONNECTIONS)
        assertEquals(ItemResult.State.MISSING, broken.state)
        assertTrue("EZE" in broken.detail, broken.detail)
        assertTrue("CUN" in broken.detail, broken.detail)

        val unresolved = Checklist.evaluate(
            trip(name = "Unknown", start = null, end = null),
            listOf(
                booked("Chicago O'Hare (ORD)", "XQZ", "2026-12-01T08:00", "5", "C5"),
                booked("XQZ", "Denver (DEN)", "2026-12-01T18:00", "6", "C6"),
            ),
            cities,
        ).item(ChecklistItem.CONNECTIONS)
        assertEquals(ItemResult.State.UNKNOWN, unresolved.state)
    }

    @Test
    fun `a rail leg from Lisboa Santa Apolonia after a flight into LIS is a done connection`() {
        val into = booked("Chicago O'Hare (ORD)", "LIS", "2026-06-01T08:00", "1", "IN")
        val onward = reservation(
            flight(
                from = "Lisboa Santa Apolonia",
                to = "Porto Campanha",
                departure = "2026-06-02T09:00",
                number = "2",
                confirmation = "RAIL",
            ).copy(type = ReservationType.RAIL, provider = "CP", title = "CP 2"),
            messageId = "RAIL",
        )
        val connections = Checklist.evaluate(
            trip(name = "Portugal", start = null, end = null),
            listOf(into, onward),
            cities,
        ).item(ChecklistItem.CONNECTIONS)
        assertEquals(ItemResult.State.DONE, connections.state)
    }

    @Test
    fun `a train into home is the return and not the outbound`() {
        val rail = reservation(
            ParsedReservation(
                type = ReservationType.RAIL,
                bookingStatus = BookingStatus.CONFIRMED,
                title = "Amtrak",
                provider = "Amtrak",
                confirmation = "AM1",
                start = WallTime.dateTime(LocalDateTime.parse("2026-11-21T12:00")),
                fromName = "New York, NY",
                toName = "Chicago, IL",
            ),
            "am",
        )
        val result = Checklist.evaluate(trip(name = "Train", start = null, end = null), listOf(rail), cities)

        assertEquals(ItemResult.State.MISSING, result.item(ChecklistItem.GETTING_THERE).state)
        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.GETTING_BACK).state)
        assertEquals(ItemResult.State.UNKNOWN, result.item(ChecklistItem.BEDS).state)
    }

    @Test
    fun `with home unset a round trip covers there and back`() {
        val open = Cities(PlaceDirectory.airports, emptyList())
        val result = Checklist.evaluate(
            trip(name = "Coast", start = null, end = null),
            listOf(
                booked("Denver (DEN)", "San Francisco (SFO)", "2026-11-03T08:00", "1", "A"),
                booked("San Francisco (SFO)", "Denver (DEN)", "2026-11-10T18:00", "2", "B"),
            ),
            open,
        )

        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.GETTING_THERE).state)
        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.GETTING_BACK).state)
    }

    @Test
    fun `a cancelled return and a superseded return both leave the way back missing`() {
        val outbound = booked("Chicago O'Hare (ORD)", "Portland (PDX)", "2026-11-21T08:00", "1", "OUT")
        val cancelled = booked(
            "Portland (PDX)", "Chicago O'Hare (ORD)", "2026-11-29T18:00", "2", "CAN",
            status = BookingStatus.CANCELLED,
        )
        val superseded = booked(
            "Portland (PDX)", "Chicago O'Hare (ORD)", "2026-11-29T18:00", "3", "SUP",
        ).copy(supersededBy = "replaced")

        val cancelledResult = Checklist.evaluate(
            trip(name = "Portland", start = null, end = null),
            listOf(outbound, cancelled),
            cities,
        )
        val supersededResult = Checklist.evaluate(
            trip(name = "Portland", start = null, end = null),
            listOf(outbound, superseded),
            cities,
        )

        assertEquals(ItemResult.State.MISSING, cancelledResult.item(ChecklistItem.GETTING_BACK).state)
        assertEquals(ItemResult.State.MISSING, supersededResult.item(ChecklistItem.GETTING_BACK).state)
    }

    @Test
    fun `a car rental is getting around and does not cover the nights`() {
        val outbound = booked("Chicago O'Hare (ORD)", "Denver (DEN)", "2026-03-14T08:00", "1", "OUT")
        val car = reservation(
            ParsedReservation(
                type = ReservationType.CAR,
                bookingStatus = BookingStatus.CONFIRMED,
                title = "Avis DEN",
                provider = "Avis",
                confirmation = "CAR",
                start = WallTime.date(LocalDate.parse("2026-03-14")),
                end = WallTime.date(LocalDate.parse("2026-03-22")),
                fromName = "Denver (DEN)",
                toName = "Denver (DEN)",
            ),
            "car",
        )
        val returning = booked("Denver (DEN)", "Chicago Midway (MDW)", "2026-03-22T18:00", "2", "BACK")
        val result = Checklist.evaluate(
            trip(name = "Denver", start = null, end = null),
            listOf(outbound, car, returning),
            cities,
        )

        val beds = result.item(ChecklistItem.BEDS)
        assertEquals(ItemResult.State.MISSING, beds.state)
        val nights = (0L..7L).map { LocalDate.parse("2026-03-14").plusDays(it).toString() }
        assertEquals(nights.joinToString(", "), beds.detail)
        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.CONNECTIONS).state)
        assertEquals(ItemResult.State.DONE, result.item(ChecklistItem.GETTING_AROUND).state)
    }

    @Test
    fun `planned dates and no reservations are missing and name every night`() {
        val result = Checklist.evaluate(trip(name = "Idea", start = "2026-11-21", end = "2026-11-24"), emptyList(), cities)

        assertEquals(ChecklistItem.entries.size, result.items.size)
        assertTrue(result.items.all { it.state == ItemResult.State.MISSING })
        assertEquals(
            listOf("2026-11-21", "2026-11-22", "2026-11-23").joinToString(", "),
            result.item(ChecklistItem.BEDS).detail,
        )
    }

    @Test
    fun `a mark on beds settles the nights it names and leaves a night that goes missing later`() {
        val planned = trip(name = "Idea", start = "2026-11-21", end = "2026-11-24")
        fun beds(covers: List<String>) = Checklist.evaluate(
            planned.copy(marks = mapOf(ChecklistItem.BEDS to Mark(Mark.Kind.HANDLED, "with a friend", covers))),
            emptyList(),
            cities,
        ).item(ChecklistItem.BEDS)

        val partly = beds(listOf("2026-11-21", "2026-11-22"))
        assertEquals(ItemResult.State.MISSING, partly.state)
        assertEquals(listOf(LocalDate.parse("2026-11-23")), partly.nights)

        val wholly = beds(listOf("2026-11-21", "2026-11-22", "2026-11-23"))
        assertEquals(ItemResult.State.HANDLED, wholly.state)
        assertEquals("with a friend", wholly.detail)
    }

    @Test
    fun `a mark that names nothing settles the whole item whatever is missing`() {
        val planned = trip(name = "Idea", start = "2026-11-21", end = "2026-11-24")
            .copy(marks = mapOf(ChecklistItem.BEDS to Mark(Mark.Kind.NOT_NEEDED)))

        assertEquals(ItemResult.State.NOT_NEEDED, Checklist.evaluate(planned, emptyList(), cities).item(ChecklistItem.BEDS).state)
    }

    @Test
    fun `a mark on connections settles the break it names and not another`() {
        val out = booked("Chicago O'Hare (ORD)", "Buenos Aires (EZE)", "2026-03-05T08:00", "1", "A1")
        val back = booked("Cancun (CUN)", "Chicago O'Hare (ORD)", "2026-03-09T08:00", "2", "A2")
        val open = Checklist.evaluate(trip(), listOf(out, back), cities).item(ChecklistItem.CONNECTIONS)
        fun marked(covers: List<String>) = Checklist.evaluate(
            trip().copy(marks = mapOf(ChecklistItem.CONNECTIONS to Mark(Mark.Kind.NOT_NEEDED, covers = covers))),
            listOf(out, back),
            cities,
        ).item(ChecklistItem.CONNECTIONS)

        assertEquals(1, open.gaps.size)
        assertEquals(ItemResult.State.NOT_NEEDED, marked(open.gaps).state)
        assertEquals(ItemResult.State.MISSING, marked(listOf("arrive PDX, leave from ORD")).state)
        assertEquals(open.gaps, marked(listOf("arrive PDX, leave from ORD")).gaps)
        assertEquals(
            listOf("x") + open.gaps,
            coversFor(ChecklistItem.CONNECTIONS, open, Mark(Mark.Kind.HANDLED, covers = listOf("x"))),
        )
    }

    private fun booked(
        from: String,
        to: String,
        departure: String,
        number: String,
        confirmation: String,
        status: BookingStatus = BookingStatus.CONFIRMED,
    ) = reservation(
        flight(
            from = from,
            to = to,
            departure = departure,
            number = number,
            confirmation = confirmation,
            status = status,
        ),
        messageId = confirmation,
    )

    private fun TripChecklist.item(item: ChecklistItem) = items.first { it.item == item }
}
