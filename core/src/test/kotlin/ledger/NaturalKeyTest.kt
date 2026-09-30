package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class NaturalKeyTest {

    @Test
    fun `two travellers on one PNR key identically`() {
        val mine = flight(confirmation = "ABC123").copy(travelers = listOf("Jane"))
        val hers = flight(confirmation = "ABC123").copy(travelers = listOf("Robin"))
        assertEquals(NaturalKey.of(mine), NaturalKey.of(hers))
    }

    @Test
    fun `two travellers on separate PNRs key apart`() {
        assertNotEquals(
            NaturalKey.of(flight(confirmation = "ABC123")),
            NaturalKey.of(flight(confirmation = "XYZ789")),
        )
    }

    @Test
    fun `legs of one itinerary key apart, so a multi-leg PNR is not collapsed`() {
        val outbound = flight(number = "881", departure = "2026-11-03T11:20")
        val connection = flight(number = "79", departure = "2026-11-03T18:05")
        assertNotEquals(NaturalKey.of(outbound), NaturalKey.of(connection))
    }

    @Test
    fun `the same flight on two dates keys apart`() {
        assertNotEquals(
            NaturalKey.of(flight(departure = "2026-11-03T11:20")),
            NaturalKey.of(flight(departure = "2026-11-17T11:20")),
        )
    }

    @Test
    fun `a cancellation notice keys onto the booking it cancels`() {
        assertEquals(
            NaturalKey.of(flight()),
            NaturalKey.of(flight(status = BookingStatus.CANCELLED)),
        )
    }

    @Test
    fun `confirmation case and padding do not split a row`() {
        assertEquals(
            NaturalKey.of(flight(confirmation = "abc123")),
            NaturalKey.of(flight(confirmation = " ABC123 ")),
        )
    }

    @Test
    fun `a barcode scan with no PNR uses the confirmation-free flight form`() {
        assertEquals(listOf("flight|UA|881|2026-11-03"), NaturalKey.of(flight(confirmation = null)))
    }

    @Test
    fun `lodging keys on provider and confirmation, not on dates`() {
        assertEquals(
            NaturalKey.of(lodging(checkIn = "2026-11-03")),
            NaturalKey.of(lodging(checkIn = "2026-11-04")),
        )
        assertEquals(listOf("lodging|provider_marriott|H99"), NaturalKey.of(lodging()))
    }

    @Test
    fun `a reservation with nothing to key on falls back to type, provider, time and place`() {
        val bare = ParsedReservation(
            type = ReservationType.EVENT,
            bookingStatus = BookingStatus.CONFIRMED,
            title = "Ghibli Museum",
            provider = "Ghibli Museum",
            start = WallTime.parse("2026-11-05T10:00"),
        )
        assertEquals(listOf("event|provider_ghibli_museum|2026-11-05T10:00|"), NaturalKey.of(bare))
    }

    @Test
    fun `a flight missing its carrier falls back rather than keying on a blank`() {
        // `provider_united`, not `provider_united_airlines`: the fallback key runs through the
        // directory, so the vendor's own spelling of itself cannot split a row.
        val partial = flight().copy(carrierCode = null)
        assertEquals(
            listOf("flight|provider_united|2026-11-03T11:20|san_francisco_sfo"),
            NaturalKey.of(partial),
        )
    }

    @Test
    fun `a vendor UID does not displace the content key, it joins it`() {
        val invited = flight().copy(externalId = "itinerary-9f3@united.com")
        assertEquals(
            listOf("uid|itinerary-9f3@united.com") + NaturalKey.of(flight()),
            NaturalKey.of(invited),
        )
    }

    @Test
    fun `a parse with no reference, time or place has no key at all`() {
        // The row this describes is a stub: a message that scored as travel and yielded
        // nothing. Keying it on type and provider alone made every such message from one
        // vendor the same row.
        val nothing = ParsedReservation(
            type = ReservationType.OTHER,
            bookingStatus = BookingStatus.CONFIRMED,
            title = "Your trip",
            provider = "united.com",
        )
        assertEquals(emptyList(), NaturalKey.of(nothing, "provider_united"))
    }

    @Test
    fun `a stub keys on its message, so two from one vendor stay two rows`() {
        val subject = ParsedReservation(
            type = ReservationType.OTHER,
            bookingStatus = BookingStatus.CONFIRMED,
            title = "Your trip",
            provider = "united.com",
        )
        val first = Reservation.of(subject, origin("m1", "2026-01-01T00:00:00Z"))
        val second = Reservation.of(subject, origin("m2", "2026-01-02T00:00:00Z"))

        assertEquals(listOf("message|someone@example.com|m1"), first.naturalKeys)
        assertNotEquals(first.naturalKeys, second.naturalKeys)
        assertEquals(2, Ingest.run(emptyList(), listOf(first, second)).reservations.size)
    }

    @Test
    fun `a place alone is enough to key on, and so is a time alone`() {
        val placed = ParsedReservation(
            type = ReservationType.EVENT,
            bookingStatus = BookingStatus.CONFIRMED,
            title = "Ghibli Museum",
            toName = "Mitaka",
        )
        assertEquals(listOf("event|||mitaka"), NaturalKey.of(placed, null))
    }
}
