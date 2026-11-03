package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TripClustererTest {

    private val places = PlaceDirectory.airports

    private fun suggest(vararg parsed: ParsedReservation, taken: Set<String> = emptySet()) =
        TripClusterer.suggest(
            parsed.mapIndexed { i, p -> reservation(p, messageId = "m$i") },
            places,
            takenNames = taken,
        )

    private val home = Cities(PlaceDirectory.airports, listOf("Chicago"))

    private fun suggestHome(vararg parsed: ParsedReservation) =
        TripClusterer.suggest(
            parsed.mapIndexed { i, p -> reservation(p, messageId = "m$i") },
            places,
            cities = home,
        )

    private val outbound = flight(departure = "2026-11-03T11:20")
    private val back = flight(number = "882", departure = "2026-11-14T09:00",
        from = "Tokyo Narita (NRT)", to = "San Francisco (SFO)")

    @Test
    fun `lodging bridges an outbound and return flight into one trip`() {
        val trips = suggest(outbound, lodging(checkIn = "2026-11-03", checkOut = "2026-11-14"), back)
        assertEquals(1, trips.size)
        assertEquals(3, trips.single().members.size)
        assertEquals("2026-11 Narita", trips.single().trip.name)
        assertTrue(trips.single().trip.suggested)
    }

    @Test
    fun `a round trip with no lodging joins by leg matching`() {
        val trips = suggest(outbound, back)
        assertEquals(1, trips.size)
        assertEquals(java.time.LocalDate.parse("2026-11-14"), trips.single().trip.plannedEnd)
    }

    @Test
    fun `a closed round trip does not swallow the next trip`() {
        val later = flight(number = "5", departure = "2026-12-01T08:00", from = "San Francisco (SFO)", to = "Denver (DEN)")
        val trips = suggest(outbound, back, later)
        assertEquals(2, trips.size)
    }

    @Test
    fun `car rentals on their own are not a trip`() {
        val first = car(confirmation = "A", pickup = "2026-11-03T10:00", dropoff = "2026-11-06T10:00")
        val second = car(confirmation = "B", pickup = "2026-11-04T10:00", dropoff = "2026-11-07T10:00", place = "Portland (PDX)")
        assertTrue(suggest(first, second).isEmpty())
    }

    @Test
    fun `a rental travelling with a flight joins that trip`() {
        val rental = car(confirmation = "A", pickup = "2026-11-03T10:00", dropoff = "2026-11-06T10:00")
        val trips = suggest(outbound, rental)
        assertEquals(1, trips.size)
        assertEquals(2, trips.single().members.size)
    }

    @Test
    fun `dining and events alone are not a trip`() {
        val dinner = ParsedReservation(ReservationType.DINING, BookingStatus.CONFIRMED, "Dinner",
            start = WallTime.dateTime(java.time.LocalDateTime.parse("2026-11-05T19:00")))
        assertTrue(suggest(dinner).isEmpty())
    }

    @Test
    fun `cancelled reservations do not make a trip`() {
        assertTrue(suggest(flight(status = BookingStatus.CANCELLED)).isEmpty())
    }

    @Test
    fun `reservations already on a trip are left alone`() {
        val claimed = reservation(outbound).copy(tripId = "trip_narita")
        assertTrue(TripClusterer.suggest(listOf(claimed), places).isEmpty())
    }

    @Test
    fun `a name that collides with a real trip gets a suffix`() {
        assertEquals("2026-11 Narita 2", suggest(outbound, taken = setOf("2026-11 Narita")).single().trip.name)
    }

    @Test
    fun `a ORD same-day connection gives one trip`() {
        val out = flight(number = "1", departure = "2026-11-01T08:00", confirmation = "OUT",
            from = "Chicago O'Hare (ORD)", to = "Portland (PDX)")
        val land = flight(number = "2", departure = "2026-11-03T10:00", confirmation = "IN",
            from = "Portland (PDX)", to = "Chicago O'Hare (ORD)")
        val onward = flight(number = "3", departure = "2026-11-03T14:00", confirmation = "ON",
            from = "Chicago O'Hare (ORD)", to = "Denver (DEN)")
        val back = flight(number = "4", departure = "2026-11-10T09:00", confirmation = "BACK",
            from = "Denver (DEN)", to = "Chicago O'Hare (ORD)")

        val trips = suggestHome(out, land, onward, back)

        assertEquals(1, trips.size)
        assertEquals(4, trips.single().members.size)
        assertEquals(LocalDate.parse("2026-11-10"), trips.single().trip.plannedEnd)
    }

    @Test
    fun `an overnight in Chicago gives two trips`() {
        val out = flight(number = "1", departure = "2026-11-01T08:00", confirmation = "OUT",
            from = "Chicago O'Hare (ORD)", to = "Portland (PDX)")
        val land = flight(number = "2", departure = "2026-11-03T10:00", confirmation = "IN",
            from = "Portland (PDX)", to = "Chicago O'Hare (ORD)")
        val onward = flight(number = "3", departure = "2026-11-04T14:00", confirmation = "ON",
            from = "Chicago O'Hare (ORD)", to = "Denver (DEN)")
        val back = flight(number = "4", departure = "2026-11-10T09:00", confirmation = "BACK",
            from = "Denver (DEN)", to = "Chicago O'Hare (ORD)")

        val trips = suggestHome(out, land, onward, back)

        assertEquals(2, trips.size)
        assertEquals(LocalDate.parse("2026-11-03"), trips[0].trip.plannedEnd)
        assertEquals(LocalDate.parse("2026-11-04"), trips[1].trip.plannedStart)
    }

    @Test
    fun `a pass-through with the departing leg sorted first gives one trip`() {
        val out = flight(number = "1", departure = "2026-11-01T08:00", confirmation = "OUT",
            from = "Chicago O'Hare (ORD)", to = "Portland (PDX)")
        val onward = flight(number = "3", departure = "2026-11-03T00:00", confirmation = "ON",
            from = "Chicago O'Hare (ORD)", to = "Denver (DEN)")
        val land = flight(number = "2", departure = "2026-11-03T00:00", confirmation = "IN",
            from = "Portland (PDX)", to = "Chicago O'Hare (ORD)")
        val back = flight(number = "4", departure = "2026-11-10T09:00", confirmation = "BACK",
            from = "Denver (DEN)", to = "Chicago O'Hare (ORD)")

        val trips = suggestHome(out, onward, land, back)

        assertEquals(1, trips.size)
        assertEquals(4, trips.single().members.size)
        assertEquals(LocalDate.parse("2026-11-01"), trips.single().trip.plannedStart)
        assertEquals(LocalDate.parse("2026-11-10"), trips.single().trip.plannedEnd)
    }
}
