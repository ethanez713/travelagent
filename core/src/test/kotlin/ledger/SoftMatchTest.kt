package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoftMatchTest {

    private class Raised(val reservations: List<Reservation>, val candidates: List<MergeCandidate>)

    private fun ingest(earlier: Reservation, later: Reservation): Raised {
        val rows = Ingest.run(listOf(earlier), listOf(later)).reservations
        val newer = rows.find { it.reservationId == later.reservationId } ?: return Raised(rows, emptyList())
        return Raised(rows, SoftMatch.candidates(newer, rows - newer))
    }

    @Test
    fun `an airline moving your flight raises a rebooking, and keeps both rows`() {
        val booked = reservation(
            flight(number = "3604", departure = "2026-03-08T17:40", confirmation = "U97678"),
            "m1", "2026-02-01T10:00:00Z",
        )
        val moved = reservation(
            flight(number = "3604", departure = "2026-03-09T17:40", confirmation = "U97678"),
            "m2", "2026-03-01T10:00:00Z",
        )

        val result = ingest(booked, moved)

        assertEquals(2, result.reservations.size, "the new flight is written; the human merges")
        val candidate = result.candidates.single()
        assertEquals(MergeReason.REBOOKING, candidate.reason)
        assertEquals(
            listOf(booked.reservationId, moved.reservationId),
            candidate.reservationIds,
        )
        assertTrue(candidate.evidence.contains("U97678"), candidate.evidence)
    }

    @Test
    fun `a stay that arrives confirmed then cancelled under one reference is not a soft match`() {
        val booked = reservation(lodging(confirmation = "5269935934"), "m1", "2026-02-01T10:00:00Z")
        val cancelled = reservation(
            lodging(confirmation = "5269935934", checkIn = "2026-11-04").copy(
                bookingStatus = BookingStatus.CANCELLED,
            ),
            "m2", "2026-03-01T10:00:00Z",
        )

        val result = ingest(booked, cancelled)

        assertEquals(1, result.reservations.size)
        assertEquals(BookingStatus.CANCELLED, result.reservations.single().bookingStatus)
        assertTrue(result.candidates.isEmpty(), "a lodging key holds no date, so this matched exactly")
    }

    @Test
    fun `legs of one itinerary arrive together and are not each other's rebooking`() {
        val out = reservation(flight(number = "881", departure = "2026-11-03T11:20"), "m1")
        val back = reservation(flight(number = "882", departure = "2026-11-14T17:00"), "m1")

        val result = ingest(out, back)

        assertEquals(2, result.reservations.size)
        assertTrue(result.candidates.isEmpty(), "one message, one reference, two legs — by design")
    }

    @Test
    fun `a barcode scan with no PNR is raised against the confirmation email for that flight`() {
        val confirmed = reservation(flight(), "m1", "2026-09-01T10:00:00Z")
        val scanned = reservation(flight(confirmation = null), "m2", "2026-11-03T09:00:00Z")

        val result = ingest(confirmed, scanned)

        assertEquals(MergeReason.DIFFERENT_EVIDENCE, result.candidates.single().reason)
        assertEquals(2, result.reservations.size)
    }

    @Test
    fun `two travellers on separate PNRs stay two rows and raise nothing`() {
        val mine = reservation(flight(confirmation = "ABC123"), "m1", "2026-09-01T10:00:00Z")
        val hers = reservation(flight(confirmation = "XYZ789"), "m2", "2026-09-02T10:00:00Z")

        val result = ingest(mine, hers)

        assertEquals(2, result.reservations.size)
        assertTrue(result.candidates.isEmpty(), "each reference is its own booking")
    }

    @Test
    fun `named travellers that do not intersect are two people, not one booking`() {
        val mine = reservation(
            flight(confirmation = "ABC123").copy(travelers = listOf("Alex")), "m1", "2026-09-01T10:00:00Z",
        )
        val hers = reservation(
            flight(confirmation = null).copy(travelers = listOf("Robin")), "m2", "2026-09-02T10:00:00Z",
        )

        assertTrue(ingest(mine, hers).candidates.isEmpty())
    }

    @Test
    fun `two live bookings of one route under different references are not a replacement`() {
        val booked = reservation(
            flight(number = "3604", departure = "2026-03-08T17:40", confirmation = "U97678"),
            "m1", "2026-02-01T10:00:00Z",
        )
        val other = reservation(
            flight(number = "3604", departure = "2026-03-09T17:40", confirmation = "Q40011"),
            "m2", "2026-02-02T10:00:00Z",
        )

        assertTrue(
            ingest(booked, other).candidates.isEmpty(),
            "neither is cancelled, so these are two bookings, not one replacing the other",
        )
    }

    @Test
    fun `a cancel-and-rebuy under a new reference is raised as a replacement`() {
        val cancelled = reservation(
            flight(number = "3604", departure = "2026-03-08T17:40", confirmation = "U97678")
                .copy(bookingStatus = BookingStatus.CANCELLED),
            "m1", "2026-02-01T10:00:00Z",
        )
        val rebought = reservation(
            flight(number = "744", departure = "2026-03-11T09:15", confirmation = "Q40011"),
            "m2", "2026-02-02T10:00:00Z",
        )

        val result = ingest(cancelled, rebought)

        assertEquals(2, result.reservations.size, "raised, never applied — the human merges")
        assertEquals(MergeReason.REPLACEMENT, result.candidates.single().reason)
    }

    @Test
    fun `a replacement bought before the cancellation arrived is not one`() {
        val cancelled = reservation(
            flight(number = "3604", departure = "2026-03-08T17:40", confirmation = "U97678")
                .copy(bookingStatus = BookingStatus.CANCELLED),
            "m1", "2026-02-05T10:00:00Z",
        )
        val earlier = reservation(
            flight(number = "744", departure = "2026-03-11T09:15", confirmation = "Q40011"),
            "m2", "2026-02-01T10:00:00Z",
        )

        assertTrue(ingest(cancelled, earlier).candidates.isEmpty())
    }

    @Test
    fun `a flight a month after the cancelled one is a different trip, not a replacement`() {
        val cancelled = reservation(
            flight(number = "3604", departure = "2026-03-08T17:40", confirmation = "U97678")
                .copy(bookingStatus = BookingStatus.CANCELLED),
            "m1", "2026-02-01T10:00:00Z",
        )
        val later = reservation(
            flight(number = "744", departure = "2026-04-20T09:15", confirmation = "Q40011"),
            "m2", "2026-02-02T10:00:00Z",
        )

        assertTrue(ingest(cancelled, later).candidates.isEmpty())
    }

    @Test
    fun `a replacement to somewhere else is not a replacement`() {
        val cancelled = reservation(
            flight(confirmation = "U97678", to = "Tokyo Narita (NRT)")
                .copy(bookingStatus = BookingStatus.CANCELLED),
            "m1", "2026-02-01T10:00:00Z",
        )
        val elsewhere = reservation(
            flight(number = "744", confirmation = "Q40011", from = "Seattle (SEA)", to = "Denver (DEN)"),
            "m2", "2026-02-02T10:00:00Z",
        )

        assertTrue(ingest(cancelled, elsewhere).candidates.isEmpty())
    }
}
