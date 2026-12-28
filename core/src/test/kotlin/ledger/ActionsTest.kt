package ledger

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionsTest {
    @Test
    fun `delete trip sends its members back to the inbox`() {
        val planned = trip()
        val row = reservation(flight(), "m1").copy(tripId = planned.id, filing = Filing.FILED)
        val result = Actions.deleteTrip(Ledger(trips = listOf(planned), reservations = listOf(row)), planned.id)

        assertTrue(result.trips.isEmpty())
        assertTrue(result.skippedHolidays.isEmpty())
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

    @Test
    fun `a booking marked not mine comes back to the inbox on no trip`() {
        val hidden = reservation(flight(), "m1").copy(tripId = "trip_old", filing = Filing.NOT_MINE)
        val other = reservation(flight(number = "2", confirmation = "OTHER"), "m2").copy(filing = Filing.NOT_MINE)
        val result = Actions.restoreNotMine(Ledger(reservations = listOf(hidden, other)), hidden.reservationId)

        val back = result.reservations.single { it.reservationId == hidden.reservationId }
        assertEquals(Filing.INBOX, back.filing)
        assertNull(back.tripId)
        assertEquals(Filing.NOT_MINE, result.reservations.single { it.reservationId == other.reservationId }.filing)
    }

    @Test
    fun `an ignored sender can be listened to again`() {
        val ignored = Actions.ignoreSender(Ledger(), "Spam.Example")
        assertEquals(setOf("spam.example"), ignored.ignoredSenders)

        assertTrue(Actions.unignoreSender(ignored, "SPAM.example").ignoredSenders.isEmpty())
    }

    @Test
    fun `dismissed mail is new again and mail already entered stays entered`() {
        val dismissed = UnreadMail(
            messageKey = "someone@example.com|m9",
            subject = "Your booking",
            senderDomain = "united.com",
            receivedAt = Instant.parse("2026-09-01T00:00:00Z"),
            link = "https://mail.google.com/mail/?authuser=someone@example.com#all/m9",
            state = UnreadMail.State.DISMISSED,
        )
        val entered = dismissed.copy(messageKey = "someone@example.com|m8", state = UnreadMail.State.ENTERED)
        val result = Actions.restoreDismissed(Ledger(unread = listOf(dismissed, entered)), dismissed.messageKey)

        assertEquals(UnreadMail.State.NEW, result.unread.single { it.messageKey == dismissed.messageKey }.state)
        assertEquals(UnreadMail.State.ENTERED, result.unread.single { it.messageKey == entered.messageKey }.state)
    }

    @Test
    fun `deleting a trip leaves its bookings to sort and does not suggest the trip again`() {
        val today = LocalDate.parse("2026-10-02")
        val planned = trip(name = "Portland", start = "2026-11-21", end = "2026-11-23")
        val row = reservation(
            flight(number = "1", departure = "2026-11-21T08:00", confirmation = "OUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "out",
        ).copy(tripId = planned.id, filing = Filing.FILED)
        val deleted = Actions.deleteTrip(
            Ledger(
                settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
                trips = listOf(planned),
                reservations = listOf(row),
            ),
            planned.id,
        )

        assertTrue(deleted.trips.isEmpty())
        val booking = deleted.reservations.single()
        assertTrue(booking.loose)
        assertEquals(Filing.INBOX, booking.filing)
        assertNull(booking.tripId)
        val dashboard = Dashboard.of(deleted, today, PlaceDirectory.airports)
        assertTrue((dashboard.upcoming + dashboard.past).none { it.suggested })
        val file = dashboard.toSort.filterIsInstance<InboxItem.File>().single()
        assertEquals(row.reservationId, file.reservation.reservationId)
        assertNull(file.proposed)
    }

    @Test
    fun `dismissing a suggestion leaves its bookings loose in the inbox`() {
        val row = reservation(flight(), "m1")
        val result = Actions.dismissSuggestion(Ledger(reservations = listOf(row)), listOf(row.reservationId))

        assertTrue(result.reservations.single().loose)
        assertEquals(Filing.INBOX, result.reservations.single().filing)
        assertNull(result.reservations.single().tripId)
    }

    @Test
    fun `filing a booking or marking it not mine clears loose`() {
        val row = reservation(flight(), "m1").copy(loose = true)
        val planned = trip()
        val ledger = Ledger(trips = listOf(planned), reservations = listOf(row))

        assertFalse(Actions.file(ledger, row.reservationId, planned.id).reservations.single().loose)
        assertFalse(Actions.fileAsNewTrip(ledger, listOf(row.reservationId), "Trieste").reservations.single().loose)
        val hidden = Actions.notMine(ledger, row.reservationId).reservations.single()
        assertFalse(hidden.loose)
        assertEquals(Filing.NOT_MINE, hidden.filing)
    }

    @Test
    fun `keeping a suggestion under another name stores that name and clears loose`() {
        val row = reservation(flight(), "m1").copy(loose = true)
        val suggestion = TripClusterer.Suggestion(
            trip(name = "2026-11 Portland", start = "2026-11-21", end = "2026-11-23").copy(suggested = true),
            listOf(row),
        )
        val ledger = Ledger(reservations = listOf(row))

        val kept = Actions.acceptSuggestion(ledger, suggestion, "Thanksgiving")
        assertEquals("Thanksgiving", kept.trips.single().name)
        assertFalse(kept.trips.single().suggested)
        assertEquals(Filing.FILED, kept.reservations.single().filing)
        assertEquals(kept.trips.single().id, kept.reservations.single().tripId)
        assertFalse(kept.reservations.single().loose)
        assertEquals("2026-11 Portland", Actions.acceptSuggestion(ledger, suggestion).trips.single().name)
        assertEquals(kept, Actions.acceptSuggestion(kept, suggestion), "a second tap adds no second trip")
    }

    @Test
    fun `renaming a trip trims the name and ignores a blank, an unknown trip, or the title already shown`() {
        val planned = trip(name = "2026-05 Lisbon", start = "2026-05-02", end = "2026-05-09")
        val other = trip(name = "Tokyo")
        val ledger = Ledger(trips = listOf(planned, other))

        assertEquals(
            ledger.copy(trips = listOf(planned.copy(name = "Spring"), other)),
            Actions.renameTrip(ledger, planned.id, "  Spring  ", shownTitle = "Lisbon"),
        )
        assertEquals(
            ledger.copy(trips = listOf(planned.copy(name = "Lisbon"), other)),
            Actions.renameTrip(ledger, planned.id, "Lisbon"),
        )
        assertEquals(ledger, Actions.renameTrip(ledger, planned.id, "   "))
        assertEquals(ledger, Actions.renameTrip(ledger, "missing", "Spring"))
        assertEquals(ledger, Actions.renameTrip(ledger, planned.id, " Lisbon ", shownTitle = "Lisbon"))
    }

    @Test
    fun `planning a draft stores it once, and planning it again replaces that trip`() {
        val today = LocalDate.parse("2026-11-02")
        val draft = thanksgivingDraft()
        val other = trip(name = "Tokyo")
        val once = Actions.planDraft(Ledger(trips = listOf(other)), draft)
        val twice = Actions.planDraft(once, draft)

        assertEquals(listOf(other, draft.copy(draft = false)), once.trips)
        assertEquals(once, twice)
        val renamed = Actions.planDraft(once, draft.copy(name = "Friendsgiving"))
        assertEquals(listOf(other.id, draft.id), renamed.trips.map { it.id })
        assertEquals("Friendsgiving", renamed.trips.single { it.id == draft.id }.name)

        val shown = Dashboard.of(once, today, PlaceDirectory.airports)
        val stored = shown.upcoming.single { it.trip.id == draft.id }
        assertFalse(stored.draft)
        assertTrue(shown.upcoming.none { it.draft && it.trip.holiday == "thanksgiving:2026" })
    }

    @Test
    fun `deleting a planned holiday trip does not bring the draft back`() {
        val today = LocalDate.parse("2026-11-02")
        val draft = thanksgivingDraft()
        val deleted = Actions.deleteTrip(Actions.planDraft(Ledger(), draft), draft.id)

        assertTrue(deleted.trips.isEmpty())
        assertEquals(setOf("thanksgiving:2026"), deleted.skippedHolidays)
        assertTrue(
            Dashboard.of(deleted, today, PlaceDirectory.airports).upcoming.none { it.trip.holiday == "thanksgiving:2026" },
        )
    }

    @Test
    fun `a draft saved as a draft stays one until it is planned`() {
        val made = Actions.createTrip(Ledger(), "Lisbon", draft = true)
        val moved = made.trips.single().copy(destination = "Lisbon")

        val kept = Actions.planDraft(made, moved, keepDraft = true)
        assertEquals(listOf(moved), kept.trips)
        assertEquals(listOf(moved.copy(draft = false)), Actions.planDraft(kept, moved).trips)
    }

    @Test
    fun `skipping a draft deletes a stored one and skips its holiday`() {
        val manual = Actions.createTrip(Ledger(), "Lisbon", draft = true)
        assertEquals(Ledger(), Actions.skipDraft(manual, manual.trips.single()))

        val holiday = thanksgivingDraft()
        val skipped = Ledger(skippedHolidays = setOf("thanksgiving:2026"))
        assertEquals(skipped, Actions.skipDraft(Ledger(), holiday))
        val stored = Actions.planDraft(Ledger(), holiday, keepDraft = true)
        assertEquals(skipped, Actions.skipDraft(stored, holiday))
    }

    private fun thanksgivingDraft(): Trip = Dashboard.of(Ledger(), LocalDate.parse("2026-11-02"), PlaceDirectory.airports)
        .upcoming.single { it.trip.holiday == "thanksgiving:2026" }
        .trip

    @Test
    fun `undoing a replacement puts both bookings back where they were and keeps later edits`() {
        val trip = Trip("Iberia")
        val before = ledgerWith(trip, IBERIA.first()).let { it.copy(reservations = it.reservations + reservation(IBERIA.last())) }
        val (older, newer) = before.reservations.map { it.reservationId }
        val replaced = Actions.replace(before, older, newer)
        val edited = Actions.edit(replaced, newer, EditableField.TITLE, "Renamed")
        val undone = Actions.refile(edited, before, listOf(older, newer))
        assertEquals(null, undone.reservations[0].supersededBy)
        assertEquals(Filing.INBOX to null, undone.reservations[1].let { it.filing to it.tripId })
        assertEquals("Renamed", undone.reservations[1].edits[EditableField.TITLE])
        assertEquals(null, Actions.unreplace(replaced, older).reservations[0].supersededBy)
    }

    @Test
    fun `undoing a trip change restores that trip alone`() {
        val trip = Trip("Iberia")
        val before = Ledger(trips = listOf(trip, Trip("Other")))
        val gone = Actions.deleteTrip(before, trip.id)
        assertEquals(setOf("Iberia", "Other"), Actions.restoreTrip(gone, before, trip.id).trips.map { it.name }.toSet())
        val added = Actions.createTrip(before, "New")
        assertEquals(before.trips, Actions.restoreTrip(added, before, added.trips.last().id).trips)
    }

    @Test
    fun `resetting a booking drops every edit`() {
        val ledger = ledgerWith(Trip("Iberia"), IBERIA.first())
        val id = ledger.reservations.single().reservationId
        val edited = Actions.edit(Actions.edit(ledger, id, EditableField.TITLE, "A"), id, EditableField.TO, "OPO")
        assertEquals(ledger, Actions.resetEdits(edited, id))
    }

    @Test
    fun `keeping two bookings apart can be undone`() {
        assertEquals(Ledger(), Actions.unkeepApart(Actions.keepApart(Ledger(), "b", "a"), "a", "b"))
    }
}
