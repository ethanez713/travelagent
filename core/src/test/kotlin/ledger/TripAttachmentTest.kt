package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TripAttachmentTest {

    private val tokyo = trip("2026-11 Tokyo", "2026-11-03", "2026-11-14")
    private val denver = trip("2026-12 Denver", "2026-12-20", "2026-12-27")

    @Test
    fun `a reservation inside the trip window attaches`() {
        val attached = TripAttachment.attach(listOf(reservation(flight())), listOf(tokyo, denver))
        assertEquals("2026-11 Tokyo", attached.single().tripName)
    }

    @Test
    fun `a red-eye leaving the day before the trip starts still attaches`() {
        val redEye = reservation(flight(departure = "2026-11-02T23:40"))
        assertEquals("2026-11 Tokyo", TripAttachment.attach(listOf(redEye), listOf(tokyo)).single().tripName)
    }

    @Test
    fun `a reservation outside every window stays unassigned`() {
        val unrelated = reservation(flight(departure = "2026-07-04T09:00"))
        assertNull(TripAttachment.attach(listOf(unrelated), listOf(tokyo, denver)).single().tripName)
    }

    @Test
    fun `a reservation with no dates stays unassigned rather than guessing`() {
        val dateless = reservation(lodging().copy(start = null, end = null))
        assertNull(TripAttachment.attach(listOf(dateless), listOf(tokyo)).single().tripName)
    }

    @Test
    fun `a stay spanning two trips goes to the one it overlaps most`() {
        val early = trip("early", "2026-11-01", "2026-11-04")
        val stay = reservation(lodging(checkIn = "2026-11-03", checkOut = "2026-11-08"))

        assertEquals("2026-11 Tokyo", TripAttachment.attach(listOf(stay), listOf(early, tokyo)).single().tripName)
    }

    @Test
    fun `a trip with no dates attaches nothing`() {
        val undated = trip("someday", start = null, end = null)
        assertNull(TripAttachment.attach(listOf(reservation(flight())), listOf(undated)).single().tripName)
    }
}
