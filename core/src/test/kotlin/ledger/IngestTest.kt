package ledger

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class IngestTest {

    private fun ingest(vararg incoming: Reservation) = Ingest.run(emptyList(), incoming.toList())

    @Test
    fun `a later cancellation replaces the booking it cancels`() {
        val booked = reservation(flight(), "m1", "2026-09-01T10:00:00Z")
        val cancelled = reservation(flight(status = BookingStatus.CANCELLED), "m2", "2026-10-01T10:00:00Z")

        val result = ingest(booked, cancelled)

        assertEquals(1, result.reservations.size)
        assertEquals(BookingStatus.CANCELLED, result.reservations.single().bookingStatus)
    }

    @Test
    fun `message order in the input does not decide the winner, arrival time does`() {
        val booked = reservation(flight(), "m1", "2026-09-01T10:00:00Z")
        val cancelled = reservation(flight(status = BookingStatus.CANCELLED), "m2", "2026-10-01T10:00:00Z")

        assertEquals(
            ingest(booked, cancelled).reservations.map { it.bookingStatus },
            ingest(cancelled, booked).reservations.map { it.bookingStatus },
        )
    }

    @Test
    fun `a resend of the same confirmation does not add a row`() {
        val first = reservation(flight(), "m1", "2026-09-01T10:00:00Z")
        val resend = reservation(flight(), "m2", "2026-09-02T10:00:00Z")

        assertEquals(1, ingest(first, resend).reservations.size)
    }

    @Test
    fun `distinct bookings survive`() {
        val out = reservation(flight(number = "881", departure = "2026-11-03T11:20"))
        val back = reservation(flight(number = "882", departure = "2026-11-14T17:00"))
        val hotel = reservation(lodging())

        assertEquals(3, ingest(out, back, hotel).reservations.size)
    }

    @Test
    fun `output is ordered by start date so the sheet reads as a timeline`() {
        val back = reservation(flight(number = "882", departure = "2026-11-14T17:00"))
        val out = reservation(flight(number = "881", departure = "2026-11-03T11:20"))

        assertEquals(
            listOf("2026-11-03T11:20", "2026-11-14T17:00"),
            ingest(back, out).reservations.map { it.start?.render() },
        )
    }

    @Test
    fun `a row keeps its id across every message that reaches it`() {
        val first = reservation(flight(), "m1", "2026-09-01T10:00:00Z")
        val resend = reservation(flight(), "m2", "2026-09-02T10:00:00Z")

        val once = Ingest.run(emptyList(), listOf(first))
        val twice = Ingest.run(once.reservations, listOf(resend))

        assertEquals(first.reservationId, twice.reservations.single().reservationId)
        assertTrue(twice.createdIds.isEmpty(), "the second message updated a row rather than minting one")
        assertEquals("m2", twice.reservations.single().origin?.messageId)
    }

    @Test
    fun `a calendar invite and the vendor's own confirmation land in one row`() {
        // The defect this fixes: an invite states only a UID and the confirmation states only
        // the flight, so keying on either alone put one booking in two rows.
        val invited = reservation(
            flight().copy(externalId = "itinerary-9f3@united.com"), "m1", "2026-09-01T10:00:00Z",
        )
        val confirmed = reservation(flight(), "m2", "2026-09-02T10:00:00Z")

        val result = Ingest.run(Ingest.run(emptyList(), listOf(invited)).reservations, listOf(confirmed))

        assertEquals(1, result.reservations.size)
        assertEquals(
            invited.naturalKeys.toSet() + confirmed.naturalKeys,
            result.reservations.single().naturalKeys.toSet(),
            "the row answers to both messages' keys after the union",
        )
    }

    @Test
    fun `a parse that reaches two rows lands on the one its vendor UID names`() {
        val byUid = reservation(
            flight(confirmation = null).copy(externalId = "uid-1"), "m1", "2026-09-01T10:00:00Z",
        )
        val byConfirmation = reservation(flight(), "m2", "2026-09-02T10:00:00Z")
        val both = reservation(
            flight(status = BookingStatus.CANCELLED).copy(externalId = "uid-1"), "m3", "2026-09-03T10:00:00Z",
        )

        val seeded = Ingest.run(emptyList(), listOf(byUid, byConfirmation))
        val result = Ingest.run(seeded.reservations, listOf(both))
        val again = Ingest.run(result.reservations, listOf(both))

        for (rows in listOf(result.reservations, again.reservations)) {
            assertEquals(2, rows.size, "the two rows are never merged for you")
            assertEquals(BookingStatus.CANCELLED, rows.single { it.reservationId == byUid.reservationId }.bookingStatus)
            assertEquals(BookingStatus.CONFIRMED, rows.single { it.reservationId == byConfirmation.reservationId }.bookingStatus)
        }
    }

    @Test
    fun `an id is minted once and is not derived from content`() {
        val corrected = reservation(flight(number = "881"), "m1", "2026-09-01T10:00:00Z")
        val same = reservation(flight(number = "881"), "m1", "2026-09-01T10:00:00Z")

        assertNotEquals(corrected.reservationId, same.reservationId)
        assertEquals(corrected.naturalKeys, same.naturalKeys)
    }

    @Test
    fun `two rows the tool wrote for one booking are folded, keeping the older id`() {
        // What a change to key derivation does: the row in the sheet answers to the old key,
        // the next parse produces the new one, and nothing matches — so a copy lands beside it.
        val original = reservation(flight(), "m1", "2026-09-01T10:00:00Z")
            .copy(naturalKeys = listOf("flight|ABC123|UA|881|2026-11-03"))
        val copy = reservation(flight(), "m1", "2026-09-02T10:00:00Z")
            .copy(naturalKeys = listOf("flight|provider_united|ABC123|UA|881|2026-11-03"))

        val result = Ingest.run(listOf(original, copy), emptyList())

        assertEquals(1, result.reservations.size)
        assertEquals(setOf(copy.reservationId), result.foldedInto.keys)
        assertEquals(original.reservationId, result.reservations.single().reservationId)
        assertEquals(
            (original.naturalKeys + copy.naturalKeys).toSet(),
            result.reservations.single().naturalKeys.toSet(),
        )
    }

    @Test
    fun `legs of one itinerary are not folded, however they were keyed`() {
        val out = reservation(flight(number = "881", departure = "2026-11-03T11:20"), "m1")
        val back = reservation(flight(number = "882", departure = "2026-11-14T17:00"), "m1")

        val result = Ingest.run(listOf(out, back), emptyList())

        assertEquals(2, result.reservations.size)
        assertTrue(result.foldedInto.isEmpty())
    }

    @Test
    fun `two rows from different messages are left alone even when they look alike`() {
        val first = reservation(lodging(confirmation = "A"), "m1", "2026-09-01T10:00:00Z")
        val second = reservation(lodging(confirmation = "B"), "m2", "2026-09-02T10:00:00Z")

        assertEquals(2, Ingest.run(listOf(first, second), emptyList()).reservations.size)
    }

    @Test
    fun `a later parse of a flagged message updates the hand-entered row when the type matches`() {
        val manual = flaggedManual()
        val same = reservation(flight(), "m9", RECEIVED)
        val other = reservation(lodging(), "m9", RECEIVED)
        assertTrue(manual.naturalKeys.none { it in same.naturalKeys || it in other.naturalKeys })

        val result = Ingest.run(listOf(manual), listOf(same, other))

        assertEquals(2, result.reservations.size)
        val updated = result.reservations.single { it.reservationId == manual.reservationId }
        assertEquals("ABC123", updated.parsed.confirmation)
        assertEquals(ReservationType.FLIGHT, updated.type)
        assertTrue(MESSAGE in updated.naturalKeys)
        assertTrue(manual.reservationId !in result.createdIds)
        val added = result.reservations.single { it.reservationId != manual.reservationId }
        assertEquals(ReservationType.LODGING, added.type)
        assertTrue(MESSAGE !in added.naturalKeys)
    }

    @Test
    fun `a second booking of the same type in that message stays its own row`() {
        // Both parses arrived with the message, so the earlier one in the batch is first.
        val manual = flaggedManual()
        val first = reservation(flight(), "m9", RECEIVED)
        val second = reservation(
            flight(number = "882", confirmation = "ZZ999", departure = "2026-11-14T17:00"),
            "m9",
            RECEIVED,
        )

        val result = Ingest.run(listOf(manual), listOf(first, second))

        assertEquals(2, result.reservations.size)
        val updated = result.reservations.single { it.reservationId == manual.reservationId }
        assertEquals("ABC123", updated.parsed.confirmation)
        val added = result.reservations.single { it.reservationId != manual.reservationId }
        assertEquals("ZZ999", added.parsed.confirmation)
        assertTrue(MESSAGE !in added.naturalKeys)
    }

    @Test
    fun `two trains on one reference and one day are two bookings`() {
        val out = reservation(train("2151", "New York, NY", "Chicago, IL"), "m1")
        val back = reservation(train("2190", "Chicago, IL", "New York, NY"), "m1")

        assertEquals(2, ingest(out, back).reservations.size)
    }

    @Test
    fun `a booking stored under an older key still takes the notice that follows it`() {
        val stored = reservation(train("2151", "New York, NY", "Chicago, IL"), "m1", "2026-09-01T10:00:00Z")
            .copy(naturalKeys = listOf("rail|provider_amtrak|R1|2026-11-03"))
        val notice = reservation(
            train("2151", "New York, NY", "Chicago, IL").copy(fromName = null, toName = "CHI"),
            "m2", "2026-11-03T06:00:00Z",
        )

        assertEquals(stored.reservationId, Ingest.run(listOf(stored), listOf(notice)).reservations.single().reservationId)
    }

    @Test
    fun `two rooms booked in one email are two bookings on every scan`() {
        val rooms = listOf("A1", "B2").map { reservation(lodging(confirmation = it), "m1") }

        val once = Ingest.run(emptyList(), rooms)
        assertEquals(2, Ingest.run(once.reservations, emptyList()).reservations.size)
    }

    @Test
    fun `folding a copy keeps the trip and the corrections you gave it`() {
        val scanned = reservation(flight(), "m1", "2026-09-01T10:00:00Z")
        val typed = Actions.addManual(Ledger(reservations = listOf(scanned)), flight(), tripId = "trip_1")
        val ledger = Actions.edit(typed, typed.reservations.last().reservationId, EditableField.TITLE, "Outbound")

        val row = Ingest.run(ledger.reservations, emptyList()).reservations.single()

        assertEquals(scanned.reservationId, row.reservationId)
        assertEquals("trip_1", row.tripId)
        assertEquals(Filing.FILED, row.filing)
        assertEquals("Outbound", row.effective().title)
    }

    @Test
    fun `a booking replaced by a copy that is folded away points at the row that is left`() {
        val older = reservation(flight(number = "7", confirmation = "OLD"), "m0", "2026-08-01T10:00:00Z")
        val scanned = reservation(flight(), "m1", "2026-09-01T10:00:00Z")
        val copy = reservation(flight(), "m2", "2026-09-02T10:00:00Z")
        val rows = listOf(older.copy(supersededBy = copy.reservationId), scanned, copy)

        val result = Ingest.run(rows, emptyList())

        assertEquals(scanned.reservationId, result.reservations.single { it.reservationId == older.reservationId }.supersededBy)
        assertEquals(mapOf(copy.reservationId to scanned.reservationId), result.foldedInto)
    }

    private fun train(number: String, from: String, to: String) =
        flight(number = number, confirmation = "R1", from = from, to = to)
            .copy(type = ReservationType.RAIL, carrierCode = null, provider = "Amtrak")

    private fun flaggedManual(): Reservation {
        val mail = UnreadMail(
            messageKey = "someone@example.com|m9",
            subject = "Your booking",
            senderDomain = "united.com",
            receivedAt = Instant.parse(RECEIVED),
            link = "https://mail.google.com/mail/?authuser=someone@example.com#all/m9",
            flagged = true,
        )
        val typed = flight(carrier = "XX", number = "1", departure = "2026-12-01T09:00", confirmation = null)
        return Actions.addManual(Ledger(unread = listOf(mail)), typed, unreadKey = mail.messageKey)
            .reservations.single()
    }

    private companion object {
        const val RECEIVED = "2026-09-01T00:00:00Z"
        val MESSAGE = NaturalKey.forMessage("someone@example.com", "m9")
    }
}
