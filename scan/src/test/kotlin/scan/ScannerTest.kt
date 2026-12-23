package scan

import kotlinx.coroutines.runBlocking
import ledger.BookingStatus
import ledger.Ingest
import ledger.SoftMatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScannerTest {

    private fun scan(mail: FakeMail, max: Int = 100) = runBlocking {
        Scanner(mail).scan("me@example.com", "q", maxMessages = max)
    }

    @Test
    fun `a two-leg itinerary yields two reservations from one message`() {
        val summary = scan(FakeMail.ofFixtures("united-flight-jsonld.eml"))
        assertEquals(1, summary.productive)
        assertEquals(2, summary.reservations.size)
    }

    @Test
    fun `mail that matched the query but yielded nothing is counted, not silently dropped`() {
        val summary = scan(FakeMail.ofFixtures("united-flight-jsonld.eml", "marketing-no-markup.eml"))
        assertEquals(1, summary.unreadable)
        assertEquals(1, summary.productive)
    }

    @Test
    fun `one unfetchable message does not cost the rest of the scan`() {
        val mail = FakeMail.ofFixtures("united-flight-jsonld.eml", "jr-train-jsonld.eml")
        mail.failing += "jr-train-jsonld.eml"

        val summary = scan(mail)

        assertEquals(2, summary.reservations.size)
        assertEquals(1, summary.failures.size)
        assertEquals(0, summary.unreadable, "a fetch failure is not the same as an unreadable message")
    }

    @Test
    fun `a cancellation scanned alongside its booking collapses onto it`() {
        val summary = scan(FakeMail.ofFixtures("united-flight-jsonld.eml", "united-flight-cancelled.eml"))

        val collapsed = Ingest.run(emptyList(), summary.reservations).reservations

        assertEquals(2, collapsed.size, "the outbound leg is cancelled, the return survives")
        val outbound = collapsed.single { it.parsed.serviceNumber == "881" }
        assertEquals(BookingStatus.CANCELLED, outbound.bookingStatus)
    }

    @Test
    fun `maxMessages caps what is fetched, since a get costs twenty quota units`() {
        val mail = FakeMail.ofFixtures(
            "united-flight-jsonld.eml", "jr-train-jsonld.eml", "marketing-no-markup.eml",
        )
        assertEquals(1, scan(mail, max = 1).fetched)
    }

    @Test
    fun `arrival time comes off the message rather than the clock, so dedup order is stable`() {
        val summary = scan(FakeMail.ofFixtures("united-flight-cancelled.eml"))
        assertTrue(summary.reservations.all { it.origin!!.receivedAt.toString() == "2026-10-07T15:12:00Z" })
    }

    @Test
    fun `two real stays from one agency stay two rows and raise nothing`() {
        val summary = scan(FakeMail.ofFixtures("lodging-bookingcom-stay.eml", "lodging-bookingcom-cancelled.eml"))

        val result = Ingest.run(emptyList(), summary.reservations)

        assertEquals(2, result.reservations.size)
        assertEquals(1, result.reservations.count { it.bookingStatus == BookingStatus.CANCELLED })
        assertEquals(
            listOf("provider_booking_com", "provider_booking_com"),
            result.reservations.map { it.providerId },
            "both arrive under the agency's own domain, whatever the property is called",
        )
        val (first, second) = result.reservations
        assertTrue(SoftMatch.candidates(second, listOf(first)).isEmpty())
    }
}
