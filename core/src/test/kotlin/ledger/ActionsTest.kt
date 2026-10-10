package ledger

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionsTest {
    @Test
    fun `delete trip sends its members back to the inbox`() {
        val planned = trip()
        val row = reservation(flight(), "m1").copy(tripId = planned.id, filing = Filing.FILED)
        val result = Actions.deleteTrip(Ledger(trips = listOf(planned), reservations = listOf(row)), planned.id)

        assertTrue(result.trips.isEmpty())
        assertNull(result.reservations.single().tripId)
        assertEquals(Filing.INBOX, result.reservations.single().filing)
    }

    @Test
    fun `a booking taken off its trip goes back to be sorted and the trip stops counting it`() {
        val planned = trip()
        val row = reservation(flight(), "m1").copy(tripId = planned.id, filing = Filing.FILED)
        val result = Actions.unfile(Ledger(trips = listOf(planned), reservations = listOf(row)), row.reservationId)

        assertNull(result.reservations.single().tripId)
        assertEquals(Filing.INBOX, result.reservations.single().filing)
        assertEquals(listOf(planned), result.trips)
    }

    @Test
    fun `removing one of your own items leaves the others`() {
        val added = listOf("Renew passport", "Book the ferry")
            .fold(Ledger(trips = listOf(trip()))) { ledger, label -> Actions.addCustomItem(ledger, ledger.trips.single().id, label) }
        val planned = added.trips.single()
        val result = Actions.removeCustomItem(added, planned.id, planned.customItems.first().id)

        assertEquals(listOf("Book the ferry"), result.trips.single().customItems.map { it.label })
    }

    @Test
    fun `an edit survives a later absorb`() {
        val original = reservation(flight(), "m1", "2026-09-01T00:00:00Z")
        val edited = Actions.edit(
            Ledger(reservations = listOf(original)),
            original.reservationId,
            EditableField.TITLE,
            "Hello",
        )
        val reparsed = reservation(flight().copy(title = "UA 881 changed"), "m2", "2026-10-01T00:00:00Z")
        val result = Absorb.absorb(edited, listOf(reparsed), emptyList(), LocalDate.parse("2026-11-01"))

        val row = result.reservations.single()
        assertEquals("Hello", row.edits[EditableField.TITLE])
        assertEquals("UA 881 changed", row.parsed.title)
        assertEquals("Hello", row.effective().title)
    }

    @Test
    fun `add manual from an unread mail marks that mail entered`() {
        val mail = UnreadMail(
            messageKey = "someone@example.com|m9",
            subject = "Your booking",
            senderDomain = "united.com",
            receivedAt = Instant.parse("2026-09-01T00:00:00Z"),
            link = "https://mail.google.com/mail/?authuser=someone@example.com#all/m9",
        )
        val result = Actions.addManual(Ledger(unread = listOf(mail)), flight(), tripId = null, unreadKey = mail.messageKey)

        assertEquals(UnreadMail.State.ENTERED, result.unread.single().state)
        val row = result.reservations.single()
        assertEquals(Filing.INBOX, row.filing)
        assertEquals(ParseConfidence.MANUAL, row.parsed.parseConfidence)
        assertNull(row.origin)
        assertTrue(row.naturalKeys.any { it.startsWith("flight|") })
    }

    @Test
    fun `a manual booking made from flagged mail has an origin and holds the message`() {
        val mail = UnreadMail(
            messageKey = "someone@example.com|m9",
            subject = "Your booking",
            senderDomain = "united.com",
            receivedAt = Instant.parse("2026-09-01T00:00:00Z"),
            link = "https://mail.google.com/mail/?authuser=someone@example.com#all/m9",
            flagged = true,
        )
        val result = Actions.addManual(Ledger(unread = listOf(mail)), flight(), unreadKey = mail.messageKey)

        assertEquals(UnreadMail.State.ENTERED, result.unread.single().state)
        val row = result.reservations.single()
        val message = NaturalKey.forMessage("someone@example.com", "m9")
        assertEquals(
            MessageOrigin("someone@example.com", "m9", mail.receivedAt, "united.com"),
            row.origin,
        )
        assertEquals(mail.link, row.origin?.link)
        assertEquals((NaturalKey.of(row.parsed) + message).distinct(), row.naturalKeys)
        assertTrue(message in row.naturalKeys)
    }
}
