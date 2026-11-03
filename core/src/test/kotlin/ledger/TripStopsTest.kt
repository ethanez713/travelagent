package ledger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class TripStopsTest {
    private val cities = Cities(PlaceDirectory.airports, listOf("Chicago"))

    @Test
    fun `stops follow the away cities in leg order`() {
        val home = leg("Porto (OPO)", "Chicago O'Hare (ORD)", "2026-11-12", "4")
        val lisbon = leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-11-01", "1")
        val porto = leg("Lisbon (LIS)", "Porto (OPO)", "2026-11-04", "2")
        val madrid = leg("Porto (OPO)", "Madrid (MAD)", "2026-11-08", "3")

        assertEquals(
            listOf(
                Stop("Lisbon", "LIS", day("2026-11-01")),
                Stop("Porto", "OPO", day("2026-11-04")),
                Stop("Madrid", "MAD", day("2026-11-08")),
            ),
            TripStops.of(listOf(home, madrid, lisbon, porto), cities),
        )
    }

    @Test
    fun `a same-day connection is not a stop`() {
        val redEye = reservation(
            flight(
                from = "Chicago O'Hare (ORD)", to = "Lisbon (LIS)", departure = "2026-11-01T22:00",
                confirmation = "1", number = "1",
            ).copy(end = WallTime.dateTime(LocalDateTime.parse("2026-11-02T10:00"))),
            "1",
        )
        val hop = leg("Lisbon (LIS)", "Porto (OPO)", "2026-11-02", "2")
        val home = leg("Porto (OPO)", "Chicago O'Hare (ORD)", "2026-11-06", "3")

        assertEquals(
            listOf(Stop("Porto", "OPO", day("2026-11-02"))),
            TripStops.of(listOf(redEye, hop, home), cities),
        )
    }

    @Test
    fun `home is not a stop`() {
        val out = leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-11-01", "1")
        val back = leg("Lisbon (LIS)", "Chicago O'Hare (ORD)", "2026-11-08", "2")

        assertEquals(listOf(Stop("Lisbon", "LIS", day("2026-11-01"))), TripStops.of(listOf(out, back), cities))
    }

    @Test
    fun `an open trip keeps its last stop`() {
        val toLisbon = reservation(
            flight(
                from = "Chicago O'Hare (ORD)", to = "Lisbon (LIS)", departure = "2026-11-01T22:00",
                confirmation = "1", number = "1",
            ).copy(end = WallTime.dateTime(LocalDateTime.parse("2026-11-02T10:00"))),
            "1",
        )
        val toPorto = leg("Lisbon (LIS)", "Porto (OPO)", "2026-11-05", "2")

        assertEquals(
            listOf(
                Stop("Lisbon", "LIS", day("2026-11-02")),
                Stop("Porto", "OPO", day("2026-11-05")),
            ),
            TripStops.of(listOf(toLisbon, toPorto), cities),
        )
    }

    @Test
    fun `a city visited again later is a second stop`() {
        val stops = TripStops.of(
            listOf(
                leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-11-01", "1"),
                leg("Lisbon (LIS)", "Porto (OPO)", "2026-11-04", "2"),
                leg("Porto (OPO)", "Lisbon (LIS)", "2026-11-08", "3"),
                leg("Lisbon (LIS)", "Chicago O'Hare (ORD)", "2026-11-12", "4"),
            ),
            cities,
        )

        assertEquals(listOf("Lisbon", "Porto", "Lisbon"), stops.map { it.city })
        assertEquals(listOf(day("2026-11-01"), day("2026-11-08")), stops.filter { it.city == "Lisbon" }.map { it.arrived })
    }

    @Test
    fun `consecutive nights in one city are one stop`() {
        val stops = TripStops.of(
            listOf(
                leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-11-01", "1"),
                leg("Porto (OPO)", "Lisbon (LIS)", "2026-11-04", "2"),
                leg("Lisbon (LIS)", "Chicago O'Hare (ORD)", "2026-11-08", "3"),
            ),
            cities,
        )

        assertEquals(listOf(Stop("Lisbon", "LIS", day("2026-11-01"))), stops)
    }

    @Test
    fun `with no home the last arrival is still a stop`() {
        val noHome = Cities(PlaceDirectory.airports, emptyList())
        val stops = TripStops.of(
            listOf(
                leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-11-01", "1"),
                leg("Lisbon (LIS)", "Porto (OPO)", "2026-11-04", "2"),
                leg("Porto (OPO)", "Chicago O'Hare (ORD)", "2026-11-08", "3"),
            ),
            noHome,
        )

        assertEquals(listOf("Lisbon", "Porto", "Chicago"), stops.map { it.city })
    }

    @Test
    fun `an arrow title joins the stop cities`() {
        val planned = trip(name = "2026-11 Portugal", start = null, end = null)
        val members = listOf(
            leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-11-01", "1"),
            leg("Lisbon (LIS)", "Porto (OPO)", "2026-11-04", "2"),
            leg("Porto (OPO)", "Chicago O'Hare (ORD)", "2026-11-08", "3"),
        )
        val stops = TripStops.of(members, cities)
        assertEquals("Lisbon → Porto", tripTitle(planned, stops))

        val filed = members.map { it.copy(tripId = planned.id, filing = Filing.FILED) }
        val dinner = reservation(
            lodging(provider = "Cafe", confirmation = "D", checkIn = "2026-11-03", checkOut = "2026-11-04"),
            "dinner",
        ).copy(filing = Filing.BACKGROUND)
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            trips = listOf(planned),
            reservations = filed + dinner,
            lastScan = ScanNews(Instant.parse("2026-10-01T00:00:00Z"), (filed + dinner).map { it.reservationId }),
        )
        val dashboard = Dashboard.of(ledger, day("2026-10-01"), PlaceDirectory.airports)
        val view = dashboard.upcoming.single { it.trip.id == planned.id }

        assertEquals(stops, view.stops)
        assertEquals("Lisbon → Porto", view.title)
        assertEquals(
            listOf("on trip Lisbon → Porto", "on trip Lisbon → Porto", "on trip Lisbon → Porto", "during trip Lisbon → Porto"),
            dashboard.news.map { it.where },
        )
    }

    @Test
    fun `codes stand in once the city title passes 24 characters`() {
        val stops = TripStops.of(
            listOf(
                leg("Chicago O'Hare (ORD)", "Buenos Aires (EZE)", "2026-04-01", "1"),
                leg("Buenos Aires (EZE)", "San Jose del Cabo (SJD)", "2026-04-06", "2"),
                leg("San Jose del Cabo (SJD)", "Chicago O'Hare (ORD)", "2026-04-12", "3"),
            ),
            cities,
        )

        assertEquals(listOf("Buenos Aires", "San Jose Del Cabo"), stops.map { it.city })
        assertEquals("EZE → SJD", tripTitle(trip(name = "2026-04 Mexico", start = null, end = null), stops))
    }

    @Test
    fun `a code title shows four stops and counts the rest`() {
        val stops = TripStops.of(
            listOf(
                leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-05-01", "1"),
                leg("Lisbon (LIS)", "Porto (OPO)", "2026-05-03", "2"),
                leg("Porto (OPO)", "Madrid (MAD)", "2026-05-05", "3"),
                leg("Madrid (MAD)", "Barcelona (BCN)", "2026-05-07", "4"),
                leg("Barcelona (BCN)", "Venice (VCE)", "2026-05-09", "5"),
                leg("Venice (VCE)", "Rome (FCO)", "2026-05-11", "6"),
                leg("Rome (FCO)", "Chicago O'Hare (ORD)", "2026-05-14", "7"),
            ),
            cities,
        )

        assertEquals(listOf("Lisbon", "Porto", "Madrid", "Barcelona", "Venice", "Rome"), stops.map { it.city })
        assertEquals("LIS → OPO → MAD → BCN +2", tripTitle(trip(name = "2026-05 Iberia", start = null, end = null), stops))
    }

    @Test
    fun `a stop code is the place code, or else three letters of the city`() {
        val named = reservation(
            flight(
                from = "Chicago O'Hare (ORD)", to = "Portland", departure = "2026-11-01T08:00",
                confirmation = "P", number = "1",
            ),
            "p",
        )
        val placed = named.copy(toPlaceId = "${PlaceDirectory.PREFIX}pdx")

        assertEquals("PDX", TripStops.of(listOf(placed), cities).single().code)
        assertEquals("POR", TripStops.of(listOf(named), cities).single().code)
    }

    @Test
    fun `a typed name stands`() {
        val stops = TripStops.of(
            listOf(
                leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-11-01", "1"),
                leg("Lisbon (LIS)", "Porto (OPO)", "2026-11-04", "2"),
                leg("Porto (OPO)", "Chicago O'Hare (ORD)", "2026-11-08", "3"),
            ),
            cities,
        )

        assertEquals("Wedding", tripTitle(trip(name = "Wedding", start = null, end = null), stops))
        assertEquals("Thanksgiving", tripTitle(trip(name = "Thanksgiving", start = null, end = null), stops))
    }

    @Test
    fun `a prefixed name with no stops falls back to the display name`() {
        val cancelled = reservation(
            flight(
                from = "Chicago O'Hare (ORD)", to = "Lisbon (LIS)", departure = "2026-11-01T08:00",
                status = BookingStatus.CANCELLED, confirmation = "X", number = "9",
            ),
            "x",
        )
        val replaced = leg("Chicago O'Hare (ORD)", "Lisbon (LIS)", "2026-11-02", "y").copy(supersededBy = "later")
        val stay = reservation(lodging(), "stay")
        val none = TripStops.of(listOf(cancelled, replaced, stay), cities)

        assertEquals(emptyList(), none)
        assertEquals("Pacific Northwest", tripTitle(trip(name = "2026-11 Pacific Northwest", start = null, end = null), none))
        assertEquals("2026-11 ", tripTitle(Trip("2026-11 "), none))
    }

    private fun leg(from: String, to: String, day: String, id: String) = reservation(
        flight(from = from, to = to, departure = "${day}T08:00", number = id, confirmation = id),
        messageId = id,
    )

    private fun day(text: String) = LocalDate.parse(text)
}
