package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Cases the first replay of the real mailbox exposed, rebuilt from synthetic parses. */
class CorpusRegressionsTest {

    private val home = Cities(PlaceDirectory.airports, listOf("Chicago"))

    private fun train(number: String, date: String, from: String?, to: String?, confirmation: String = "R1") =
        flight(carrier = "", number = number, departure = "${date}T08:00", confirmation = confirmation,
            from = from ?: "", to = to ?: "")
            .copy(type = ReservationType.RAIL, carrierCode = null, provider = "Amtrak",
                fromName = from, toName = to)

    @Test
    fun `a later message that omits the origin keeps the origin an earlier one stated`() {
        val confirmation = train("604", "2026-08-03", "New York, NY", "Chicago, IL")
        val boarding = confirmation.copy(fromName = null, toName = "CHI")
        val result = Ingest.run(
            listOf(reservation(confirmation, "m1", "2026-07-01T00:00:00Z")),
            listOf(reservation(boarding, "m2", "2026-08-03T06:00:00Z")),
        )
        val row = result.reservations.single()
        assertEquals("New York, NY", row.parsed.fromName)
        assertEquals("CHI", row.parsed.toName)
    }

    @Test
    fun `an outbound and its return under one reference are not a rebooking`() {
        val out = reservation(train("551", "2025-10-25", "Chicago, IL", "New York, NY"), "m1")
        val back = reservation(train("608", "2025-10-29", "New York, NY", "Chicago, IL"), "m2")
        assertTrue(SoftMatch.candidates(back, listOf(out)).isEmpty())
    }

    @Test
    fun `a same-route change under one reference is still a rebooking`() {
        val was = reservation(flight("WN", "5286", "2026-08-23T09:00", "CHX1", from = "ORD", to = "PDX"), "m1")
        val now = reservation(flight("WN", "5296", "2026-08-23T13:00", "CHX1", from = "ORD", to = "PDX"), "m2")
        assertEquals(MergeReason.REBOOKING, SoftMatch.candidates(now, listOf(was)).single().reason)
    }

    @Test
    fun `a change between two past bookings does not reach the inbox`() {
        val was = reservation(flight("WN", "5286", "2026-08-23T09:00", "CHX1", from = "ORD", to = "PDX"), "m1")
        val now = reservation(flight("WN", "5296", "2026-08-23T13:00", "CHX1", from = "ORD", to = "PDX"), "m2")
        val view = Dashboard.of(Ledger(reservations = listOf(was, now)), LocalDate.parse("2026-09-30"), PlaceDirectory.airports)
        assertTrue(view.inbox.none { it is InboxItem.Change })
    }

    @Test
    fun `a leg with no stated origin still opens a trip, named for where it went`() {
        val out = reservation(train("4161", "2026-07-30", null, "NYP"), "m1")
        val back = reservation(train("604", "2026-08-03", "New York, NY", "Chicago, IL"), "m2")
        val trip = TripClusterer.suggest(listOf(out, back), PlaceDirectory.airports, cities = home).single()
        assertEquals("2026-07 New York", trip.trip.name)
        assertEquals(2, trip.members.size)
    }

    @Test
    fun `a drive between two places in one region is not a missing connection`() {
        val regional = Cities(PlaceDirectory.airports, listOf("Chicago"),
            listOf(Region("Pacific Northwest", listOf("SEA", "PDX", "PAE"))))
        val legs = listOf(
            reservation(flight("WN", "3581", "2026-11-21T09:00", "A", from = "ORD", to = "PDX"), "m1"),
            reservation(flight("DL", "7461", "2026-11-28T15:18", "B", from = "PAE", to = "LGA"), "m2"),
            reservation(train("55", "2026-12-03", "New York, NY", "Chicago, IL", "C"), "m3"),
        )
        val trip = Trip("Thanksgiving", null, null)
        val connections = Checklist.evaluate(trip, legs, regional).items.single { it.item == ChecklistItem.CONNECTIONS }
        assertEquals(ItemResult.State.DONE, connections.state)
    }

    @Test
    fun `flying out of home again ends a trip whose way back was never booked`() {
        val spain = reservation(flight("TP", "263", "2026-08-09T10:55", "S", from = "MDW", to = "LIS"), "m1")
        val stay = reservation(lodging(checkIn = "2026-08-13", checkOut = "2026-08-15"), "m2")
        val nextTrip = reservation(flight("WN", "5286", "2026-08-23T10:55", "N", from = "ORD", to = "PDX"), "m3")
        val trips = TripClusterer.suggest(listOf(spain, stay, nextTrip), PlaceDirectory.airports, cities = home)
        assertEquals(listOf(2, 1), trips.map { it.members.size })
    }

    @Test
    fun `same-day legs in any order, or duplicated, stay one trip`() {
        val onward = reservation(flight("TP", "7435", "2026-08-09T00:00", "S", from = "LIS", to = "MAD"), "m1")
        val outbound = reservation(flight("TP", "263", "2026-08-09T00:00", "S", from = "MDW", to = "LIS"), "m2")
        val copy = reservation(flight("TP", "263", "2026-08-09T00:00", "T", from = "MDW", to = "LIS"), "m3")
        val stay = reservation(lodging(checkIn = "2026-08-13", checkOut = "2026-08-15"), "m4")
        val trips = TripClusterer.suggest(listOf(onward, outbound, copy, stay), PlaceDirectory.airports, cities = home)
        assertEquals(listOf(4), trips.map { it.members.size })
    }

    @Test
    fun `a past trip filed from its bookings still catches its return from the inbox`() {
        val out = reservation(flight("WN", "5286", "2026-08-23T10:55", "N", from = "ORD", to = "PDX"), "m1")
        val back = reservation(flight("WN", "3283", "2026-09-28T17:20", "B", from = "PDX", to = "ORD"), "m2")
        val filed = Absorb.absorb(Ledger(settings = Settings(homePlaces = listOf("Chicago"))),
            listOf(out, back), emptyList(), LocalDate.parse("2026-10-01"))
        val item = Dashboard.of(filed, LocalDate.parse("2026-10-01"), PlaceDirectory.airports)
            .inbox.filterIsInstance<InboxItem.File>().single()
        assertEquals(filed.trips.single().id, item.proposed?.id)
    }

    @Test
    fun `a trip whose only leg comes home is named for where it left from`() {
        val back = reservation(flight("WN", "3283", "2026-09-28T18:00", "X", from = "PDX", to = "ORD"))
        assertEquals("2026-09 Portland",
            TripClusterer.suggest(listOf(back), PlaceDirectory.airports, cities = home).single().trip.name)
    }

    @Test
    fun `a trip is named for where its nights fall, not the city it passes through twice`() {
        val legs = listOf(
            reservation(train("2150", "2027-01-27", "CHI", "NYP", "A1"), "m1"),
            reservation(flight("WN", "410", "2027-01-28T09:00", "B1", from = "LGA", to = "DEN"), "m2"),
            reservation(flight("WN", "411", "2027-02-01T09:00", "B2", from = "DEN", to = "LGA"), "m3"),
            reservation(train("2151", "2027-02-03", "NYP", "CHI", "A2"), "m4"),
        )
        assertEquals("2027-01 Denver",
            TripClusterer.suggest(legs, PlaceDirectory.airports, cities = home).single().trip.name)
    }

    @Test
    fun `a past booking whose date you corrected is filed by that date`() {
        val row = reservation(flight(departure = "2026-11-03T11:20"), "m1")
            .copy(edits = mapOf(EditableField.START to "2026-08-03T11:20"))
        val result = Absorb.fileThePast(
            Ledger(reservations = listOf(row)),
            LocalDate.parse("2026-10-01"),
            Cities(PlaceDirectory.airports, emptyList()),
        )

        assertEquals("2026-08 Narita", result.trips.single().name)
    }
}
