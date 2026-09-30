package extract

import ledger.BookingStatus
import ledger.NaturalKey
import ledger.ParseConfidence
import ledger.Precision
import ledger.ReservationType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CalendarInvitesTest {

    @Test
    fun `an ics attachment becomes a reservation with its zone intact`() {
        val trip = Fixtures.reservations("rail-ics-attachment.eml").single()

        assertEquals(ReservationType.RAIL, trip.type)
        assertEquals("Train NE 172 Chicago IL to New York Penn", trip.title)
        assertEquals("2026-08-21T09:15", trip.start!!.render())
        assertEquals("America/New_York", trip.start!!.timezone)
        assertEquals("Chicago Union Station", trip.fromName)
    }

    @Test
    fun `a labelled confirmation is taken out of the description`() {
        assertEquals("7A2B9C", Fixtures.reservations("rail-ics-attachment.eml").single().confirmation)
    }

    @Test
    fun `a calendar-derived row is never confirmed, because its type is read from prose`() {
        assertEquals(
            ParseConfidence.REVIEW,
            Fixtures.reservations("rail-ics-attachment.eml").single().parseConfidence,
        )
    }

    @Test
    fun `the layer is reported as L2`() {
        assertEquals("L2", Fixtures.extract("rail-ics-attachment.eml").layer)
    }

    @Test
    fun `an inline text-calendar body is read, not just an attachment`() {
        val stay = Fixtures.reservations("lodging-ics-cancelled.eml").single()
        assertEquals(ReservationType.LODGING, stay.type)
        assertEquals(Precision.DATE, stay.start!!.precision)
        assertEquals("2026-09-01", stay.start!!.render())
    }

    @Test
    fun `a cancelled invite reads as cancelled`() {
        assertEquals(
            BookingStatus.CANCELLED,
            Fixtures.reservations("lodging-ics-cancelled.eml").single().bookingStatus,
        )
    }

    @Test
    fun `a retimed resend answers to the vendor's UID, so it cannot mint a second row`() {
        val first = Fixtures.reservations("rail-ics-attachment.eml").single()
        val moved = first.copy(start = ledger.WallTime.parse("2026-08-22T10:00"), title = "retimed")

        assertTrue(NaturalKey.of(first).any { it.startsWith("uid|") })
        assertEquals(
            NaturalKey.of(first).first { it.startsWith("uid|") },
            NaturalKey.of(moved).first { it.startsWith("uid|") },
            "a change to the time moves the content key; only the UID survives it",
        )
    }

    @Test
    fun `two different invites keep separate identities`() {
        assertNotEquals(
            NaturalKey.of(Fixtures.reservations("rail-ics-attachment.eml").single()),
            NaturalKey.of(Fixtures.reservations("lodging-ics-cancelled.eml").single()),
        )
    }

    @Test
    fun `L1 markup still wins over a calendar attachment in the same message`() {
        assertEquals("L1", Fixtures.extract("flight-with-pdf-attachment.eml").layer)
    }
}
