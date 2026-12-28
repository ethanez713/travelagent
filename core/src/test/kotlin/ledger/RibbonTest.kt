package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RibbonTest {

    private fun TripView.text() = ribbon.map { piece ->
        when (piece) {
            is RibbonPiece.Ride -> piece.legs.joinToString("+") { it.type.wire }
            is RibbonPiece.NoRide -> if (piece.unclear) "${piece.item.shortLabel}?" else "no ${piece.item.shortLabel}"
            is RibbonPiece.Break -> "break"
            is RibbonPiece.Nights -> "${piece.nights.size} ${piece.city} ${piece.stay?.name(chicagoCities) ?: piece.note}"
            is RibbonPiece.NoBed -> "${piece.nights.size} ${if (piece.unclear) "unclear" else "open"} ${piece.city}"
        }
    }

    private fun day(text: String) = LocalDate.parse(text)

    @Test
    fun `a trip is its legs and nights in order, with a hole where no bed is booked`() {
        val view = iberia()
        assertEquals(
            listOf("flight", "2 Lisbon Miradouro", "rail", "2 Porto Ribeira Rooms", "1 open Porto", "flight"),
            view.text(),
        )
        // The first night is spent on the plane.
        assertEquals(5, view.nightCount)
        assertEquals("4 of 5", view.cellText(view.item(ChecklistItem.BEDS)!!))
        assertEquals("no bed Sat 7", view.openWords(view.item(ChecklistItem.BEDS)!!))
    }

    @Test
    fun `a planned trip with nothing booked is all holes, in the place it is for`() {
        val view = tripView(Trip("Lakes", day("2026-11-07"), day("2026-11-10"), destination = "Duluth"))
        assertEquals(listOf("no There", "3 open Duluth", "no Back"), view.text())
        assertEquals("3 nights", view.openWords(view.item(ChecklistItem.BEDS)!!))
        assertNull(view.openWords(view.item(ChecklistItem.CONNECTIONS)!!))
    }

    @Test
    fun `nights you settled carry your note, and only those nights`() {
        val mark = Mark(Mark.Kind.HANDLED, "with family", covers = listOf("2026-11-07", "2026-11-08"))
        val trip = Trip("Lakes", day("2026-11-07"), day("2026-11-10"), marks = mapOf(ChecklistItem.BEDS to mark))
        assertEquals(listOf("no There", "2 null with family", "1 open null", "no Back"), tripView(trip).text())
    }

    @Test
    fun `legs with no night between are one ride, and legs that do not meet show the break`() {
        val view = tripView(
            Trip("Coast"),
            flight("WN", "1", "2026-11-02T08:00", from = "ORD", to = "DEN"),
            flight("WN", "2", "2026-11-02T12:00", from = "DEN", to = "SEA"),
            flight("WN", "3", "2026-11-04T08:00", from = "PDX", to = "ORD"),
        )
        assertEquals(listOf("flight+flight", "2 open Seattle", "break", "flight"), view.text())
        assertEquals("1 break", view.openWords(view.item(ChecklistItem.CONNECTIONS)!!))
    }

    @Test
    fun `every piece answers for one checklist item`() {
        val view = iberia()
        assertEquals(
            listOf(
                ChecklistItem.GETTING_THERE, ChecklistItem.BEDS, ChecklistItem.CONNECTIONS,
                ChecklistItem.BEDS, ChecklistItem.BEDS, ChecklistItem.GETTING_BACK,
            ),
            view.ribbon.map { view.itemOf(it)?.item },
        )
    }

    @Test
    fun `a break you settled stays on the ribbon as settled`() {
        val legs = arrayOf(
            flight("WN", "2", "2026-11-02T12:00", from = "ORD", to = "SEA"),
            flight("WN", "3", "2026-11-04T08:00", from = "PDX", to = "ORD"),
        )
        fun links(trip: Trip) = tripView(trip, *legs).ribbon.filterIsInstance<RibbonPiece.Break>().map { it.link }
        val mark = Mark(Mark.Kind.HANDLED, "driving", covers = tripView(Trip("Coast"), *legs).item(ChecklistItem.CONNECTIONS)!!.gaps)
        assertEquals(listOf(RibbonPiece.Break.Link.OPEN), links(Trip("Coast")))
        assertEquals(listOf(RibbonPiece.Break.Link.SETTLED), links(Trip("Coast", marks = mapOf(ChecklistItem.CONNECTIONS to mark))))
    }

    @Test
    fun `a place with no known city leaves the link before it unclear`() {
        val view = tripView(
            Trip("Coast"),
            flight("WN", "2", "2026-11-02T12:00", from = "ORD", to = "SEA"),
            flight("WN", "3", "2026-11-04T08:00", to = "ORD").copy(fromName = null),
        )
        val links = view.ribbon.filterIsInstance<RibbonPiece.Break>()
        assertEquals(listOf(RibbonPiece.Break.Link.UNCLEAR), links.map { it.link })
        assertTrue(view.days().flatMap { it.rows }.none { it is DayRow.Break })
    }

    @Test
    fun `a stay with no check-out leaves the nights after it unclear, not open`() {
        val view = tripView(
            Trip("Coast", day("2026-11-02"), day("2026-11-05")),
            hotel("Alder Inn", "Seattle", "2026-11-02", "2026-11-05").copy(end = null),
        )
        assertEquals(listOf("no There", "1 Seattle Alder Inn", "2 unclear Seattle", "no Back"), view.text())
    }

    @Test
    fun `a trip with no dates and no bookings has no ribbon`() {
        assertTrue(tripView(Trip("Someday")).ribbon.isEmpty())
    }

    @Test
    fun `a hotel named after a city is still its own name`() {
        val stay = reservation(hotel("Porto Rooms", "Lisbon", "2026-11-03", "2026-11-05"))
        assertEquals("Porto Rooms", stay.name(chicagoCities))
        assertEquals("Lisbon", stay.stayCity(chicagoCities))
        val unnamed = reservation(hotel("Stay in Porto", "Porto", "2026-11-03", "2026-11-05").copy(fromName = "Porto"))
        assertEquals("Booking.com Porto", unnamed.name(chicagoCities))
    }

    @Test
    fun `a title you typed is the name, whatever the mail said`() {
        val leg = reservation(IBERIA.first())
        assertEquals("TP 218, ORD to LIS", leg.name(chicagoCities))
        assertEquals("The long one", leg.copy(edits = mapOf(EditableField.TITLE to "The long one")).name(chicagoCities))
    }
}
