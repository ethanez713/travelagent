package ledger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
        assertEquals(once.copy(lastScan = null), twice.copy(lastScan = null))
    }

    @Test
    fun `an absorb records what it created, and a repeat of it records the time and nothing new`() {
        val today = LocalDate.parse("2026-10-10")
        val at = Instant.parse("2026-10-10T06:00:00Z")
        val outbound = reservation(flight(), "m1", "2026-10-01T00:00:00Z")
        val stub = Reservation.stub(
            MessageOrigin("a@example.com", "m3", Instant.parse("2026-10-03T00:00:00Z"), "hotel.example"),
            "Please confirm",
        )

        val once = Absorb.absorb(Ledger(), listOf(outbound), listOf(stub), today, at = at)
        val twice = Absorb.absorb(once, listOf(outbound), listOf(stub), today, at = at.plusSeconds(60))

        assertEquals(ScanNews(at, once.reservations.map { it.reservationId }, listOf("a@example.com|m3")), once.lastScan)
        assertEquals(ScanNews(at.plusSeconds(60)), twice.lastScan)
    }

    @Test
    fun `a scan arriving in passes reports all its news and files the past once, at the end`() {
        val today = LocalDate.parse("2027-06-01")
        val at = Instant.parse("2027-06-01T06:00:00Z")
        val first = reservation(flight(), "m1", "2026-10-01T00:00:00Z")
        val second = reservation(flight().copy(serviceNumber = "2", confirmation = "OTHER1"), "m2", "2026-10-01T00:00:00Z")

        val partial = Absorb.absorb(Ledger(), listOf(first), emptyList(), today, at = at, isLast = false)
        assertEquals(Filing.INBOX, partial.reservations.single().filing)

        val whole = Absorb.absorb(partial, listOf(second), emptyList(), today, at = at, isFirst = false)
        assertEquals(whole.reservations.map { it.reservationId }.toSet(), whole.lastScan!!.reservationIds.toSet())
        assertEquals(2, whole.reservations.size)
        assertTrue(whole.reservations.all { it.filing == Filing.FILED })
    }

    @Test
    fun `mail a new rule can read stops being unread, and mail you dealt with is left alone`() {
        fun unread(id: String, state: UnreadMail.State) = UnreadMail(
            "someone@example.com|$id", "Trip", "hotel.example", Instant.parse("2026-10-03T00:00:00Z"), "https://example.com", state,
        )
        val ledger = Ledger(unread = listOf(unread("m1", UnreadMail.State.NEW), unread("m2", UnreadMail.State.DISMISSED)))
        val parsed = listOf(
            reservation(flight(), "m1", "2026-10-01T00:00:00Z"),
            reservation(flight().copy(serviceNumber = "2"), "m2", "2026-10-01T00:00:00Z"),
        )
        val result = Absorb.absorb(ledger, parsed, emptyList(), LocalDate.parse("2026-10-10"))
        assertEquals(listOf("someone@example.com|m2"), result.unread.map { it.messageKey })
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

        assertEquals(ledger, result.copy(lastScan = null))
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
        assertEquals(once.copy(lastScan = null), twice.copy(lastScan = null))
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

    @Test
    fun `a loose past booking joins a proposed trip and is not clustered into a new one`() {
        val today = LocalDate.parse("2026-12-01")
        val cities = Cities(PlaceDirectory.airports, emptyList())
        val planned = trip(name = "Tokyo", start = "2026-11-01", end = "2026-11-20")
        val matching = reservation(flight(departure = "2026-11-03T11:20"), "m1", "2026-10-01T00:00:00Z").copy(loose = true)
        val alone = reservation(
            flight(number = "9", departure = "2026-08-02T11:20", confirmation = "SOLO",
                from = "Denver (DEN)", to = "Dallas (DFW)"),
            "m2",
            "2026-07-01T00:00:00Z",
        ).copy(loose = true)

        val result = Absorb.fileThePast(
            Ledger(trips = listOf(planned), reservations = listOf(matching, alone)),
            today,
            cities,
        )

        val filed = result.reservations.single { it.reservationId == matching.reservationId }
        assertEquals(Filing.FILED, filed.filing)
        assertEquals(planned.id, filed.tripId)
        val left = result.reservations.single { it.reservationId == alone.reservationId }
        assertEquals(Filing.INBOX, left.filing)
        assertNull(left.tripId)
        assertEquals(listOf(planned), result.trips)

        val clustered = Absorb.fileThePast(Ledger(reservations = listOf(alone.copy(loose = false))), today, cities)
        assertEquals(Filing.FILED, clustered.reservations.single().filing)
        assertEquals(1, clustered.trips.size)
    }

    @Test
    fun `a past car rental on its own is not filed into a trip`() {
        val rental = reservation(
            car(pickup = "2026-08-02T10:00", dropoff = "2026-08-05T10:00"),
            "m1",
            "2026-07-01T00:00:00Z",
        )
        val result = Absorb.fileThePast(
            Ledger(reservations = listOf(rental)),
            LocalDate.parse("2026-12-01"),
            Cities(PlaceDirectory.airports, emptyList()),
        )

        assertTrue(result.trips.isEmpty())
        assertEquals(Filing.INBOX, result.reservations.single().filing)
    }

    @Test
    fun `a cancelled booking that is confirmed again comes back to the inbox`() {
        val today = LocalDate.parse("2026-10-10")
        val cancelled = reservation(flight(status = BookingStatus.CANCELLED), "m1", "2026-09-01T00:00:00Z")
        val once = Absorb.absorb(Ledger(), listOf(cancelled), emptyList(), today)
        assertEquals(Filing.BACKGROUND, once.reservations.single().filing)

        val confirmed = reservation(flight(), "m2", "2026-09-05T00:00:00Z")
        val twice = Absorb.absorb(once, listOf(confirmed), emptyList(), today)

        assertEquals(Filing.INBOX, twice.reservations.single().filing)
    }

    @Test
    fun `a pair you kept apart stays apart when one of them is folded into its copy`() {
        val other = reservation(flight(number = "7", confirmation = "OTHER"), "m0", "2026-08-01T00:00:00Z")
        val scanned = reservation(flight(), "m1", "2026-09-01T00:00:00Z")
        val copy = reservation(flight(), "m2", "2026-09-02T00:00:00Z")
        val ledger = Actions.keepApart(
            Ledger(reservations = listOf(other, scanned, copy)), other.reservationId, copy.reservationId,
        )

        val result = Absorb.absorb(ledger, emptyList(), emptyList(), LocalDate.parse("2026-10-10"))

        assertEquals(setOf(keptApartKey(other.reservationId, scanned.reservationId)), result.keptApart)
    }
}
