package ledger

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FixesTest {
    private val trip = Trip("2026-11 Iberia")

    private fun mail(key: String, subject: String, received: String = "2026-09-20T09:00:00Z") =
        UnreadMail(key, subject, "stays.example", Instant.parse(received), "https://example.com/$key")

    private fun inbox(vararg parsed: ParsedReservation) = parsed.map { reservation(it) }

    private fun fixes(item: ChecklistItem, ledger: Ledger): Fixes {
        val dashboard = dashboardOf(ledger)
        val view = dashboard.upcoming.first { it.trip.id == trip.id }
        return Fixes.of(view.item(item)!!, view, dashboard, chicagoCities)
    }

    @Test
    fun `an open night is offered the unfiled stay that covers it, and the stay beside it a night longer`() {
        val filed = ledgerWith(trip, *IBERIA)
        val found = fixes(
            ChecklistItem.BEDS,
            filed.copy(
                reservations = filed.reservations + inbox(
                    hotel("Hotel Douro", "Porto", "2026-11-07", "2026-11-08"),
                    hotel("Too Early", "Porto", "2026-11-04", "2026-11-06"),
                    flight("TP", "9", "2026-11-07T10:00", confirmation = "Q", from = "OPO", to = "LIS"),
                ),
            ),
        )
        assertEquals(listOf("Hotel Douro"), found.bookings.map { it.name(chicagoCities) })
        val longer = found.extensions.single()
        assertEquals("Ribeira Rooms", longer.stay.name(chicagoCities))
        assertEquals(LocalDate.parse("2026-11-08"), longer.checkOut.date)
        val extended = Actions.edit(filed, longer.stay.reservationId, EditableField.END, longer.checkOut.render())
        assertEquals(ItemResult.State.DONE, dashboardOf(extended).upcoming.single().item(ChecklistItem.BEDS)?.state)
    }

    @Test
    fun `unread mail fits by a day, a city or a stay its subject names`() {
        val ledger = ledgerWith(trip, *IBERIA).copy(
            unread = listOf(
                mail("day", "Your stay on 7 Nov"),
                mail("stay", "Ribeira Rooms: change request"),
                mail("city", "Things to do in Pôrto"),
                mail("other", "Your trip to Oslo on 12 Nov"),
                mail("part", "Portofino awaits"),
                mail("late", "Porto photos", received = "2026-12-20T09:00:00Z"),
            ),
        )
        assertEquals(setOf("day", "stay", "city"), fixes(ChecklistItem.BEDS, ledger).mail.map { it.messageKey }.toSet())
    }

    @Test
    fun `a way home is only a leg that reaches home near the last day`() {
        val oneWay = Trip("One way", LocalDate.parse("2026-11-02"), LocalDate.parse("2026-11-08"), id = trip.id)
        val filed = ledgerWith(oneWay, IBERIA.first())
        val found = fixes(
            ChecklistItem.GETTING_BACK,
            filed.copy(
                reservations = filed.reservations + inbox(
                    IBERIA.last(),
                    flight("TP", "7", "2026-11-08T09:00", confirmation = "R", from = "LIS", to = "OPO"),
                ),
            ),
        )
        assertEquals(listOf("TP 215, OPO to ORD"), found.bookings.map { it.name(chicagoCities) })
        assertTrue(found.extensions.isEmpty())
    }

    @Test
    fun `an offered booking says which hole it fills`() {
        val view = iberia()
        fun fit(parsed: ParsedReservation) = view.fitText(reservation(parsed), chicagoCities)
        assertEquals("Fits Lisbon → Porto, 1 open night", fit(hotel("Hotel Douro", "Porto", "2026-11-07", "2026-11-08")))
        assertEquals("Fits Lisbon → Porto, no car yet", fit(car(pickup = "2026-11-03T10:00", dropoff = "2026-11-04T10:00")))
        assertEquals("Inside Lisbon → Porto", fit(train("2026-11-04T09:00", "Lisbon", "Sintra")))
        assertEquals("Next to Lisbon → Porto", fit(train("2026-11-09T09:00", "Chicago", "Milwaukee")))
    }

    @Test
    fun `what asks for an answer is unfiled bookings and labelled mail, not mail that can be ignored`() {
        val filed = ledgerWith(trip, *IBERIA)
        val dashboard = dashboardOf(
            filed.copy(
                reservations = filed.reservations + inbox(hotel("Hotel Douro", "Porto", "2026-11-07", "2026-11-08")),
                unread = listOf(mail("a", "News"), mail("b", "Cabin").copy(flagged = true)),
            ),
        )
        assertEquals(0, dashboard.toSort.size)
        assertEquals(1, dashboard.asking.size)
        assertEquals(2, dashboard.answersWanted)
    }
}
