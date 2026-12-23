package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The airport table is the project's only timezone source, so this is where a wall time stops
 * being ambiguous: a train or a hotel resolves to no zone until its place does.
 */
class PlacedReservationTest {

    @Test
    fun `a flight's two ends take their own zones`() {
        val placed = Reservation.of(
            flight(from = "San Francisco (SFO)", to = "Tokyo Narita (NRT)").copy(
                end = WallTime.parse("2026-11-04T14:55"),
            ),
            origin("m1", "2026-09-01T00:00:00Z"),
        )

        assertEquals("America/Los_Angeles", placed.start?.timezone)
        assertEquals("Asia/Tokyo", placed.end?.timezone)
        assertEquals("place_sfo", placed.fromPlaceId)
    }

    @Test
    fun `a zone the vendor stated is never overwritten by the directory`() {
        val stated = flight(from = "San Francisco (SFO)").copy(
            start = WallTime.dateTime(java.time.LocalDateTime.parse("2026-11-03T11:20"), "America/New_York"),
        )
        assertEquals("America/New_York", Reservation.of(stated, null).start?.timezone)
    }

    @Test
    fun `one place in play gives both ends the same zone, which is what a stay has`() {
        val stay = lodging().copy(toName = "Tokyo Haneda (HND)")
        val placed = Reservation.of(stay, null)

        assertEquals("Asia/Tokyo", placed.start?.timezone)
        assertEquals("Asia/Tokyo", placed.end?.timezone)
    }

    @Test
    fun `a place the directory does not hold leaves the zone empty rather than guessing`() {
        val placed = Reservation.of(lodging(), null)

        assertNull(placed.start?.timezone)
        assertNull(placed.fromPlaceId)
        assertNull(placed.toPlaceId)
    }

    @Test
    fun `a place you corrected moves its end's zone and id with it`() {
        val booked = Reservation.of(
            flight(from = "San Francisco (SFO)", to = "Tokyo Narita (NRT)").copy(end = WallTime.parse("2026-11-04T14:55")),
            origin("m1", "2026-09-01T00:00:00Z"),
        )
        val corrected = booked.copy(edits = mapOf(EditableField.TO to "Lisbon (LIS)")).effective()

        assertEquals("place_lis", corrected.toPlaceId)
        assertEquals("Europe/Lisbon", corrected.end?.timezone)
        assertEquals("America/Los_Angeles", corrected.start?.timezone)

        val unknown = booked.copy(edits = mapOf(EditableField.TO to "Somewhere")).effective()
        assertNull(unknown.toPlaceId)
        assertNull(unknown.end?.timezone)
    }
}
