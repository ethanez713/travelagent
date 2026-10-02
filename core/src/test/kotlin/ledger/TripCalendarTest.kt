package ledger

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripCalendarTest {

    private fun view(name: String, start: String?, end: String?) = TripView(
        trip = Trip(name),
        suggested = false,
        start = start?.let(LocalDate::parse),
        end = end?.let(LocalDate::parse),
        members = emptyList(),
        background = emptyList(),
        checklist = TripChecklist(emptyList()),
        done = 0,
        total = 0,
        firstMissing = null,
    )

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
}
