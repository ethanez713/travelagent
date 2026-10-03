package ledger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AbsorbTest {
    @Test
    fun `absorbing the same scan twice leaves the ledger equal`() {
        val today = LocalDate.parse("2026-12-01")
        val outbound = reservation(flight(), "m1", "2026-10-01T00:00:00Z")
        val dinner = reservation(
            ParsedReservation(
                type = ReservationType.DINING,
                bookingStatus = BookingStatus.CONFIRMED,
                title = "Dinner",
                start = WallTime.dateTime(LocalDateTime.parse("2026-11-05T19:00")),
            ),
            "m2",
            "2026-10-01T00:00:00Z",
        )
        val stubOrigin = MessageOrigin(
            "a@example.com",
            "m3",
            Instant.parse("2026-10-03T00:00:00Z"),
            "hotel.example",
        )
        val parsed = listOf(outbound, dinner)
        val stubs = listOf(Reservation.stub(stubOrigin, "Please confirm"))

        val once = Absorb.absorb(Ledger(), parsed, stubs, today)
        val twice = Absorb.absorb(once, parsed, stubs, today)

        assertEquals("a@example.com|m3", once.unread.single().messageKey)
        assertEquals(stubOrigin.link, once.unread.single().link)
        assertEquals(once, twice)
    }

    @Test
    fun `a reparse of a filed reservation keeps its trip id filing and edits`() {
        val original = reservation(flight(), "m1", "2026-09-01T00:00:00Z")
        val planned = trip(name = "Tokyo", start = "2026-11-03", end = "2026-11-14")
        val filed = original.copy(
            tripId = planned.id,
            filing = Filing.FILED,
            edits = mapOf(EditableField.TITLE to "My flight"),
        )
        val reparsed = reservation(flight().copy(title = "UA 881 changed"), "m9", "2026-10-01T00:00:00Z")

        val result = Absorb.absorb(
            Ledger(trips = listOf(planned), reservations = listOf(filed)),
            listOf(reparsed),
            emptyList(),
            LocalDate.parse("2026-11-01"),
        )

        val row = result.reservations.single()
        assertEquals(planned.id, row.tripId)
        assertEquals(Filing.FILED, row.filing)
        assertEquals("My flight", row.edits[EditableField.TITLE])
        assertEquals("My flight", row.effective().title)
    }

    @Test
    fun `a dining parse lands in the background`() {
        val dinner = reservation(
            ParsedReservation(
                type = ReservationType.DINING,
                bookingStatus = BookingStatus.CONFIRMED,
                title = "Dinner",
                start = WallTime.date(LocalDate.parse("2026-12-01")),
            ),
            "m1",
        )

        val result = Absorb.absorb(Ledger(), listOf(dinner), emptyList(), LocalDate.parse("2026-11-01"))

        assertEquals(Filing.BACKGROUND, result.reservations.single().filing)
    }

    @Test
    fun `a stub from an ignored sender adds nothing`() {
        val origin = MessageOrigin(
            "a@example.com",
            "m1",
            Instant.parse("2026-10-01T00:00:00Z"),
            "spam.example",
        )
        val ledger = Ledger(ignoredSenders = setOf("spam.example"))

        val result = Absorb.absorb(ledger, emptyList(), listOf(Reservation.stub(origin, "Sale")), LocalDate.parse("2026-11-01"))

        assertEquals(ledger, result)
    }

    @Test
    fun `a flagged stub is kept from an ignored sender and from a non-travel sender`() {
        val ignored = MessageOrigin("a@example.com", "m1", Instant.parse("2026-10-01T00:00:00Z"), "spam.example")
        val card = MessageOrigin(
            "a@example.com", "m2", Instant.parse("2026-10-02T00:00:00Z"), "notification.capitalone.com",
        )
        val plain = MessageOrigin("a@example.com", "m3", Instant.parse("2026-10-03T00:00:00Z"), "spam.example")
        val ledger = Ledger(ignoredSenders = setOf("spam.example"))
        val stubs = listOf(
            Reservation.stub(ignored, "Labelled"),
            Reservation.stub(card, "Statement"),
            Reservation.stub(plain, "Sale"),
        )
        val flagged = setOf("a@example.com|m1", "a@example.com|m2")

        val once = Absorb.absorb(ledger, emptyList(), stubs, LocalDate.parse("2026-11-01"), flagged)
        val twice = Absorb.absorb(once, emptyList(), stubs, LocalDate.parse("2026-11-01"), flagged)

        assertEquals(listOf("a@example.com|m1", "a@example.com|m2"), once.unread.map { it.messageKey })
        assertTrue(once.unread.all { it.flagged })
        assertEquals(once, twice)
    }

    @Test
    fun `labelling mail already unread marks that row flagged`() {
        val origin = MessageOrigin("a@example.com", "m1", Instant.parse("2026-10-01T00:00:00Z"), "hotel.example")
        val stub = Reservation.stub(origin, "Confirm")
        val once = Absorb.absorb(Ledger(), emptyList(), listOf(stub), LocalDate.parse("2026-11-01"))
        assertFalse(once.unread.single().flagged)

        val twice = Absorb.absorb(
            once, emptyList(), listOf(stub), LocalDate.parse("2026-11-01"), setOf("a@example.com|m1"),
        )

        assertEquals(1, twice.unread.size)
        assertTrue(twice.unread.single().flagged)
    }

    @Test
    fun `two past round trip flights with no trip become one filed trip`() {
        val outbound = reservation(flight(departure = "2026-11-03T11:20"), "m1", "2026-10-01T00:00:00Z")
        val returning = reservation(
            flight(number = "882", departure = "2026-11-14T09:00", from = "Tokyo Narita (NRT)", to = "San Francisco (SFO)"),
            "m2",
            "2026-10-02T00:00:00Z",
        )

        val ledger = Absorb.absorb(Ledger(), listOf(outbound, returning), emptyList(), LocalDate.parse("2026-12-01"))

        val filed = ledger.trips.single()
        assertEquals("2026-11 Narita", filed.name)
        assertEquals(null, filed.plannedStart)
        val span = TripDates.of(filed, ledger.reservations, Cities(PlaceDirectory.airports, emptyList()))
        assertEquals(LocalDate.parse("2026-11-03"), span.start)
        assertEquals(LocalDate.parse("2026-11-14"), span.end)
        assertFalse(filed.suggested)
        assertTrue(ledger.reservations.all { it.filing == Filing.FILED && it.tripId == filed.id })
    }
}
