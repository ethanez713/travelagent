package ledger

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
        assertEquals(java.time.LocalDate.parse("2026-11-14"), trips.single().trip.endDate)
    }

    @Test
    fun `a closed round trip does not swallow the next trip`() {
        val later = flight(number = "5", departure = "2026-12-01T08:00", from = "San Francisco (SFO)", to = "Denver (DEN)")
        val trips = suggest(outbound, back, later)
        assertEquals(2, trips.size)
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
        val claimed = reservation(outbound).copy(tripName = "2026-11 Narita")
        assertTrue(TripClusterer.suggest(listOf(claimed), places).isEmpty())
    }

    @Test
    fun `a name that collides with a real trip gets a suffix`() {
        assertEquals("2026-11 Narita 2", suggest(outbound, taken = setOf("2026-11 Narita")).single().trip.name)
    }
}
