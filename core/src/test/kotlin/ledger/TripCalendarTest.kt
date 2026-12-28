package ledger

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripCalendarTest {

    private fun view(
        name: String,
        start: String?,
        end: String?,
        title: String? = null,
    ): TripView {
        val trip = Trip(name)
        return TripView(
            trip = trip,
            suggested = false,
            start = start?.let(LocalDate::parse),
            end = end?.let(LocalDate::parse),
            members = emptyList(),
            background = emptyList(),
            checklist = TripChecklist(emptyList()),
            done = 0,
            total = 0,
            title = title ?: trip.displayName,
        )
    }

    private val november = YearMonth.of(2026, 11)
    private val december = YearMonth.of(2026, 12)

    @Test
    fun `weeks run Monday to Sunday with the days outside the month left empty`() {
        val weeks = TripCalendar.months(emptyList(), november, november).single().weeks
        assertEquals(6, weeks.size)
        assertEquals(listOf(null, null, null, null, null, null, LocalDate.parse("2026-11-01")), weeks.first().days)
        assertEquals(LocalDate.parse("2026-11-30"), weeks.last().days.first())
        assertNull(weeks.last().days[1])
    }

    @Test
    fun `a trip across a month boundary is cut at each week and at the month`() {
        val months = TripCalendar.months(listOf(view("Pacific Northwest", "2026-11-21", "2026-12-03")), november, december)
        val inNovember = months[0].weeks.flatMap { it.spans }
        // Sat 21–Sun 22, Mon 23–Sun 29, Mon 30.
        assertEquals(listOf(5 to 6, 0 to 6, 0 to 0), inNovember.map { it.firstColumn to it.lastColumn })
        assertEquals(listOf(true, false, false), inNovember.map { it.startsHere })
        assertTrue(inNovember.none { it.endsHere })
        val inDecember = months[1].weeks.flatMap { it.spans }.single()
        // Tue 1–Thu 3.
        assertEquals(1 to 3, inDecember.firstColumn to inDecember.lastColumn)
        assertFalse(inDecember.startsHere)
        assertTrue(inDecember.endsHere)
    }

    @Test
    fun `overlapping trips take separate lanes and a later one reuses the first`() {
        val spans = TripCalendar.months(
            listOf(
                view("B", "2026-11-04", "2026-11-06"),
                view("A", "2026-11-02", "2026-11-05"),
                view("C", "2026-11-10", "2026-11-11"),
            ),
            november,
            november,
        ).single().weeks.flatMap { it.spans }
        assertEquals(mapOf("A" to 0, "B" to 1, "C" to 0), spans.associate { it.trip.trip.name to it.lane })
    }

    @Test
    fun `a trip with only a start is one day and one with no start is left out`() {
        val spans = TripCalendar.months(
            listOf(view("One way", "2026-11-10", null), view("Idea", null, null), view("Open end", null, "2026-11-12")),
            november,
            november,
        ).single().weeks.flatMap { it.spans }
        val only = spans.single()
        assertEquals("One way", only.trip.trip.name)
        assertEquals(1 to 1, only.firstColumn to only.lastColumn)
        assertTrue(only.startsHere && only.endsHere)
    }

    private fun barsIn(view: TripView) =
        TripCalendar.months(listOf(view), november, november).single().weeks.flatMap { it.spans }.flatMap { it.bars }

    private fun CalendarBar.text() = "$firstColumn-$lastColumn " + when (val shown = piece) {
        is RibbonPiece.Ride -> shown.type.wire
        is RibbonPiece.NoRide -> "no ride"
        is RibbonPiece.NoBed -> "no bed $label"
        else -> label
    }

    @Test
    fun `a trip's ends are its legs and the days between are where you sleep`() {
        val view = iberia()
        // Mon 2 out, Tue 3 to Wed 4 Lisbon, Thu 5 to Fri 6 Porto, Sat 7 with no bed, Sun 8 back.
        assertEquals(
            listOf("0-0 flight", "1-2 Lisbon", "3-4 Porto", "5-5 no bed Porto", "6-6 flight"),
            barsIn(view).map { it.text() },
        )
    }

    @Test
    fun `a stay opens where it is first drawn, under its flight or not, and not again next week`() {
        val long = tripView(
            Trip("Long"),
            flight(departure = "2026-11-05T08:00", from = "ORD", to = "PDX"),
            hotel("Fern", "Portland", "2026-11-05", "2026-11-11"),
            flight(number = "2", departure = "2026-11-11T08:00", from = "PDX", to = "ORD"),
        )
        assertEquals(
            listOf("3-3 flight" to true, "4-6 Portland" to true, "0-1 Portland" to false, "2-2 flight" to true),
            barsIn(long).map { it.text() to it.opens },
        )
    }

    @Test
    fun `a trip with no day between keeps its first day for the night`() {
        val overnight = tripView(
            Trip("Overnight"),
            flight(departure = "2026-11-10T08:00", from = "ORD", to = "PDX"),
            flight(number = "2", departure = "2026-11-11T08:00", from = "PDX", to = "ORD"),
        )
        assertEquals(listOf("1-1 no bed Portland", "2-2 flight"), barsIn(overnight).map { it.text() })
    }

    @Test
    fun `a draft and a trip with nothing to lay out are one bar under the title`() {
        val draft = view("Thanksgiving", "2026-11-23", "2026-11-29").let { it.copy(trip = it.trip.copy(draft = true)) }
        assertEquals(listOf("0-6 Thanksgiving"), barsIn(draft).map { it.text() })
        assertEquals(
            listOf("5-6 Loose ends", "0-1 Loose ends"),
            barsIn(view("2026-11 Notes", "2026-11-07", "2026-11-10", title = "Loose ends")).map { it.text() },
        )
    }
}
