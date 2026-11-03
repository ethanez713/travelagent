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
        stops: List<Stop> = emptyList(),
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
            firstMissing = null,
            stops = stops,
            title = title ?: trip.displayName,
        )
    }

    private fun stop(city: String, code: String, arrived: String) = Stop(city, code, LocalDate.parse(arrived))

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

    @Test
    fun `stops split one week into contiguous city segments`() {
        // Mon 2 – Sun 8. Lisbon is reached Tue 3, so Mon 2 still belongs to it.
        val span = TripCalendar.months(
            listOf(
                view(
                    "2026-11 Iberia",
                    "2026-11-02",
                    "2026-11-08",
                    stops = listOf(
                        stop("Lisbon", "LIS", "2026-11-03"),
                        stop("Porto", "OPO", "2026-11-05"),
                        stop("Madrid", "MAD", "2026-11-07"),
                    ),
                    title = "Lisbon → Porto → Madrid",
                ),
            ),
            november,
            november,
        ).single().weeks.flatMap { it.spans }.single()
        assertEquals(0 to 6, span.firstColumn to span.lastColumn)
        assertEquals(
            listOf(
                CalendarSegment(0, 2, "Lisbon"),
                CalendarSegment(3, 4, "Porto"),
                CalendarSegment(5, 6, "Madrid"),
            ),
            span.segments,
        )
    }

    @Test
    fun `a segment cut at the week boundary repeats its label`() {
        val spans = TripCalendar.months(
            listOf(
                view(
                    "2026-11 Coast",
                    "2026-11-04",
                    "2026-11-12",
                    stops = listOf(
                        stop("Eugene", "EUG", "2026-11-04"),
                        stop("Spokane", "GEG", "2026-11-11"),
                    ),
                ),
            ),
            november,
            november,
        ).single().weeks.flatMap { it.spans }
        // Wed 4 – Sun 8, then Mon 9 – Tue 10 still Eugene; Wed 11 – Thu 12 Spokane.
        assertEquals(listOf(CalendarSegment(2, 6, "Eugene")), spans[0].segments)
        assertEquals(
            listOf(CalendarSegment(0, 1, "Eugene"), CalendarSegment(2, 3, "Spokane")),
            spans[1].segments,
        )
    }

    @Test
    fun `a segment one column wide is labelled with the stop code`() {
        val span = TripCalendar.months(
            listOf(
                view(
                    "2026-11 Hop",
                    "2026-11-02",
                    "2026-11-08",
                    stops = listOf(
                        stop("Lisbon", "LIS", "2026-11-02"),
                        stop("Porto", "OPO", "2026-11-05"),
                        stop("Madrid", "MAD", "2026-11-06"),
                    ),
                ),
            ),
            november,
            november,
        ).single().weeks.flatMap { it.spans }.single()
        assertEquals(
            listOf(
                CalendarSegment(0, 2, "Lisbon"),
                CalendarSegment(3, 3, "OPO"),
                CalendarSegment(4, 6, "Madrid"),
            ),
            span.segments,
        )
    }

    @Test
    fun `a typed trip names its first segment with the title`() {
        val span = TripCalendar.months(
            listOf(
                view(
                    "Thanksgiving",
                    "2026-11-23",
                    "2026-11-29",
                    stops = listOf(
                        stop("Seattle", "SEA", "2026-11-23"),
                        stop("Eugene", "EUG", "2026-11-24"),
                        stop("Augusta", "AUG", "2026-11-27"),
                    ),
                    title = "Family week",
                ),
            ),
            november,
            november,
        ).single().weeks.flatMap { it.spans }.single()
        // Mon 23 is one column and still the title, not the city or its code.
        assertEquals(
            listOf(
                CalendarSegment(0, 0, "Family week"),
                CalendarSegment(1, 3, "Eugene"),
                CalendarSegment(4, 6, "Augusta"),
            ),
            span.segments,
        )
    }

    @Test
    fun `a trip with no stops is one segment labelled with its title`() {
        val spans = TripCalendar.months(
            listOf(view("2026-11 Notes", "2026-11-07", "2026-11-10", title = "Loose ends")),
            november,
            november,
        ).single().weeks.flatMap { it.spans }
        assertEquals(
            listOf(
                CalendarSegment(5, 6, "Loose ends"),
                CalendarSegment(0, 1, "Loose ends"),
            ),
            spans.map { it.segments.single() },
        )
    }
}
