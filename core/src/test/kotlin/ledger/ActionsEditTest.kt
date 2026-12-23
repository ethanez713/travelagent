package ledger

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActionsEditTest {

    private val booking = reservation(flight())
    private val ledger = Ledger(reservations = listOf(booking))

    private fun Ledger.edited(field: EditableField, value: String) = Actions.edit(this, booking.reservationId, field, value)
    private val Ledger.edits get() = reservations.single().edits

    @Test
    fun `saving a value unchanged is not an edit, so a later email can still correct it`() {
        assertTrue(ledger.edited(EditableField.TITLE, booking.title).edits.isEmpty())
        assertTrue(ledger.edited(EditableField.START, booking.start!!.render()).edits.isEmpty())
        assertTrue(ledger.edited(EditableField.TYPE, booking.type.name).edits.isEmpty())
    }

    @Test
    fun `typing the email's value back undoes the edit`() {
        val changed = ledger.edited(EditableField.TITLE, "Red eye")
        assertEquals(mapOf(EditableField.TITLE to "Red eye"), changed.edits)
        assertTrue(changed.edited(EditableField.TITLE, booking.title).edits.isEmpty())
    }

    @Test
    fun `filing onto a holiday draft that is not stored yet stores it as a trip`() {
        val draft = Trip("Thanksgiving", LocalDate.parse("2026-11-21"), LocalDate.parse("2026-11-29"), draft = true)
        val filed = Actions.addTo(ledger, draft, listOf(booking.reservationId))
        assertFalse(filed.trips.single().draft)
        assertEquals(draft.id, filed.reservations.single().tripId)
    }

    @Test
    fun `filing onto a stored draft keeps what was saved on it since the screen was drawn`() {
        val shown = Trip("Thanksgiving", draft = true)
        val stored = ledger.copy(trips = listOf(shown.copy(destination = "Portland")))
        val filed = Actions.addTo(stored, shown, listOf(booking.reservationId))
        assertEquals("Portland", filed.trips.single().destination)
        assertFalse(filed.trips.single().draft)
    }

    @Test
    fun `filing one booking onto a suggested trip stores the trip it names`() {
        val suggested = Trip("2026-11 Narita", LocalDate.parse("2026-11-03"), suggested = true)
        val filed = Actions.addTo(ledger, suggested, listOf(booking.reservationId))
        assertEquals(suggested.copy(suggested = false), filed.trips.single())
        assertEquals(suggested.id, filed.reservations.single().tripId)
    }

    @Test
    fun `a leg may land before it left by the clock, and across the date line by the date`() {
        fun wrong(type: ReservationType, start: String, end: String) = endsBeforeStart(
            type, WallTime.dateTime(LocalDateTime.parse(start)), WallTime.dateTime(LocalDateTime.parse(end)),
        )
        assertFalse(wrong(ReservationType.FLIGHT, "2026-11-14T17:00", "2026-11-14T10:00"), "Tokyo to San Francisco")
        assertFalse(wrong(ReservationType.FLIGHT, "2026-11-14T00:30", "2026-11-13T18:00"), "Auckland to Los Angeles")
        assertTrue(wrong(ReservationType.FLIGHT, "2026-11-14T17:00", "2026-11-12T10:00"))
        assertTrue(wrong(ReservationType.CAR, "2026-11-14T17:00", "2026-11-14T10:00"))
        assertFalse(endsBeforeStart(ReservationType.LODGING, null, WallTime.date(LocalDate.parse("2026-11-14"))))
    }
}
