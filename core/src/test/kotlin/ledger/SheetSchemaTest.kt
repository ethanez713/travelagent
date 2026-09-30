package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SheetSchemaTest {

    private fun roundTrip(reservation: Reservation): Reservation {
        val rows = listOf(ReservationsTab.headers, ReservationsTab.toRow(reservation))
        return ReservationsTab.read(rows).single()
    }

    @Test
    fun `a flight survives a write and read-back`() {
        val original = TripAttachment
            .attach(listOf(reservation(flight())), listOf(trip()))
            .single()
        assertEquals(original, roundTrip(original))
    }

    @Test
    fun `a date-precision stay does not come back as midnight`() {
        val stay = roundTrip(reservation(lodging()))
        assertEquals(Precision.DATE, stay.start!!.precision)
        assertEquals("2026-11-03", stay.start!!.render())
    }

    @Test
    fun `a row written with a reordered header block still reads`() {
        val original = reservation(flight())
        val row = ReservationsTab.toRow(original)
        val reversedHeaders = ReservationsTab.headers.reversed()
        val reversedRow = row.reversed()

        assertEquals(original, ReservationsTab.read(listOf(reversedHeaders, reversedRow)).single())
    }

    @Test
    fun `a renamed required header is reported rather than read by position`() {
        val headers = ReservationsTab.headers.map { if (it == ReservationsTab.TYPE) "kind" else it }
        val failure = assertFailsWith<MissingHeaders> {
            ReservationsTab.read(listOf(headers, ReservationsTab.toRow(reservation(flight()))))
        }
        assertEquals(listOf("type"), failure.headers)
    }

    @Test
    fun `an unrecognised column is ignored rather than shifting the others`() {
        val original = reservation(flight())
        val headers = ReservationsTab.headers + "my_own_column"
        val row = ReservationsTab.toRow(original) + "a note to self"

        assertEquals(original, ReservationsTab.read(listOf(headers, row)).single())
    }

    @Test
    fun `an empty tab reads as no rows rather than failing`() {
        assertTrue(ReservationsTab.read(emptyList()).isEmpty())
        assertTrue(TripsTab.read(emptyList()).isEmpty())
    }

    @Test
    fun `trips read their dates and the travel_handled override`() {
        val rows = listOf(
            TripsTab.headers,
            listOf("2026-11 Tokyo", "2026-11-03", "2026-11-14", "TRUE", "with Robin"),
            listOf("someday", "", "", "", ""),
        )
        val trips = TripsTab.read(rows)

        assertEquals(2, trips.size)
        assertTrue(trips[0].travelHandled)
        assertEquals("2026-11-03", trips[0].startDate.toString())
        assertNull(trips[1].startDate)
    }

    @Test
    fun `a trip row with no name is skipped rather than becoming a nameless trip`() {
        val rows = listOf(TripsTab.headers, listOf("", "2026-11-03", "2026-11-14", "", ""))
        assertTrue(TripsTab.read(rows).isEmpty())
    }

    @Test
    fun `every column the tool writes has a header`() {
        assertEquals(
            ReservationsTab.headers.size,
            ReservationsTab.toRow(reservation(flight())).size,
        )
    }

    @Test
    fun `the frozen block ends at booking_status, so the glance view carries both zones`() {
        val glance = ReservationsTab.headers.take(ReservationsTab.FROZEN_COLUMNS)
        assertEquals(ReservationsTab.TRIAGE_STATE, glance.last())
        assertTrue(ReservationsTab.START_TIMEZONE in glance)
        assertTrue(ReservationsTab.END_TIMEZONE in glance)
    }

    @Test
    fun `a row read back answers to the key its own columns imply, not only the stored one`() {
        val header = ReservationsTab.headers
        fun cell(row: MutableList<String>, name: String, value: String) {
            row[header.indexOf(name)] = value
        }

        val row = MutableList(header.size) { "" }
        cell(row, ReservationsTab.RESERVATION_ID, "reservation_01TEST")
        cell(row, ReservationsTab.TYPE, "lodging")
        cell(row, ReservationsTab.BOOKING_STATUS, "confirmed")
        cell(row, ReservationsTab.TITLE_COLUMN, "Marriott Tokyo")
        cell(row, ReservationsTab.PROVIDER_ID, "provider_marriott")
        cell(row, ReservationsTab.CONFIRMATION, "H99")
        // Written before `provider_id` was part of the key, so the stored key has no provider.
        cell(row, ReservationsTab.NATURAL_KEYS, """["lodging||H99"]""")

        val read = ReservationsTab.read(listOf(header, row)).single()

        assertEquals(
            listOf("lodging||H99", "lodging|provider_marriott|H99"),
            read.naturalKeys,
            "a re-keyed row must stay matchable, or the next scan writes a copy beside it",
        )
    }

    @Test
    fun `the sender domain survives a round trip, since the key is derived from it`() {
        val written = ReservationsTab.toRow(
            Reservation.of(lodging(), origin("m1", "2026-09-01T00:00:00Z").copy(senderDomain = "e.marriott.com"))
        )
        val read = ReservationsTab.read(listOf(ReservationsTab.headers, written)).single()

        assertEquals("e.marriott.com", read.origin?.senderDomain)
        assertEquals("provider_marriott", read.providerId)
    }

    @Test
    fun `a stub written before keys named the mailbox is re-keyed in place`() {
        val header = ReservationsTab.headers
        val row = MutableList(header.size) { "" }
        fun set(name: String, value: String) { row[header.indexOf(name)] = value }

        set(ReservationsTab.RESERVATION_ID, "reservation_01STUB")
        set(ReservationsTab.TYPE, "other")
        set(ReservationsTab.BOOKING_STATUS, "confirmed")
        set(ReservationsTab.TITLE_COLUMN, "Your trip")
        set(ReservationsTab.PARSE_CONFIDENCE, "unparsed")
        set(ReservationsTab.SOURCE_ACCOUNT, "me@example.com")
        set(ReservationsTab.SOURCE_MESSAGE_ID, "m1")
        set(ReservationsTab.NATURAL_KEYS, """["message|m1"]""")

        val read = ReservationsTab.read(listOf(header, row)).single()

        assertEquals(listOf("message|m1", "message|me@example.com|m1"), read.naturalKeys)

        // The scan that follows must update this row, not add a second one beside it.
        val incoming = Reservation.stub(
            MessageOrigin("me@example.com", "m1", java.time.Instant.parse("2026-01-01T00:00:00Z")),
            "Your trip",
        )
        val result = Ingest.run(listOf(read), listOf(incoming))
        assertEquals(1, result.reservations.size)
        assertEquals("reservation_01STUB", result.reservations.single().reservationId)
    }

    @Test
    fun `two mailboxes reusing a message id keep their own stubs`() {
        val mine = Reservation.stub(
            MessageOrigin("me@example.com", "1a2b", java.time.Instant.parse("2026-01-01T00:00:00Z")),
            "Your trip",
        )
        val theirs = Reservation.stub(
            MessageOrigin("other@example.com", "1a2b", java.time.Instant.parse("2026-01-02T00:00:00Z")),
            "Your trip",
        )

        assertEquals(2, Ingest.run(emptyList(), listOf(mine, theirs)).reservations.size)
    }
}
