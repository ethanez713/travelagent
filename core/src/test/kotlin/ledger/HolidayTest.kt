package ledger

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HolidayTest {
    @Test
    fun `thanksgiving 2026 is the fourth thursday, in the week around it`() {
        val thanksgiving = builtIn("thanksgiving")
        val date = thanksgiving.occurrence(2026)
        assertEquals(LocalDate.parse("2026-11-26"), date)
        assertEquals("thanksgiving:2026", thanksgiving.key(2026))
        assertEquals(
            LocalDate.parse("2026-11-21")..LocalDate.parse("2026-11-29"),
            holidayBlock(date!!, WeekendSide.BEFORE),
        )
    }

    @Test
    fun `a friday christmas has one block, and a weekend christmas follows the side`() {
        val christmas = builtIn("christmas")
        val friday = christmas.occurrence(2026)
        assertEquals(LocalDate.parse("2026-12-25"), friday)
        val week = LocalDate.parse("2026-12-19")..LocalDate.parse("2026-12-27")
        assertEquals(week, holidayBlock(friday!!, WeekendSide.BEFORE))
        assertEquals(week, holidayBlock(friday, WeekendSide.AFTER))

        val saturday = christmas.occurrence(2027)
        assertEquals(LocalDate.parse("2027-12-25"), saturday)
        assertEquals(
            LocalDate.parse("2027-12-18")..LocalDate.parse("2027-12-26"),
            holidayBlock(saturday!!, WeekendSide.BEFORE),
        )
        assertEquals(
            LocalDate.parse("2027-12-25")..LocalDate.parse("2028-01-02"),
            holidayBlock(saturday, WeekendSide.AFTER),
        )

        val sunday = christmas.occurrence(2022)
        assertEquals(LocalDate.parse("2022-12-25"), sunday)
        assertEquals(
            LocalDate.parse("2022-12-17")..LocalDate.parse("2022-12-25"),
            holidayBlock(sunday!!, WeekendSide.BEFORE),
        )
        assertEquals(
            LocalDate.parse("2022-12-24")..LocalDate.parse("2023-01-01"),
            holidayBlock(sunday, WeekendSide.AFTER),
        )
    }

    @Test
    fun `lunar new year 2027 is a saturday and the side picks the block`() {
        val date = builtIn("lunar-new-year").occurrence(2027)
        assertEquals(LocalDate.parse("2027-02-06"), date)
        assertEquals(
            LocalDate.parse("2027-01-30")..LocalDate.parse("2027-02-07"),
            holidayBlock(date!!, WeekendSide.BEFORE),
        )
        assertEquals(
            LocalDate.parse("2027-02-06")..LocalDate.parse("2027-02-14"),
            holidayBlock(date, WeekendSide.AFTER),
        )
    }

    @Test
    fun `a date the year does not have is absent`() {
        val leap = Holiday("leap", "Leap day", HolidayDate.Fixed(2, 29))
        assertNull(leap.occurrence(2026))
        assertEquals(LocalDate.parse("2028-02-29"), leap.occurrence(2028))
        assertNull(builtIn("lunar-new-year").occurrence(2019))
        assertNull(builtIn("lunar-new-year").occurrence(2100))
    }

    @Test
    fun `next is the earliest block still open, inside a year`() {
        val midAutumn = HolidayDrafts.next(builtIn("mid-autumn"), LocalDate.parse("2026-11-02"))
        assertEquals("mid-autumn:2027", midAutumn?.key)
        assertEquals(LocalDate.parse("2027-09-15"), midAutumn?.date)

        val thanksgiving = HolidayDrafts.next(builtIn("thanksgiving"), LocalDate.parse("2026-11-30"))
        assertEquals("thanksgiving:2027", thanksgiving?.key)
        assertEquals(LocalDate.parse("2027-11-25"), thanksgiving?.date)

        // Christmas 2026's block ends December 27, so the 28th has moved on.
        val christmas = HolidayDrafts.next(builtIn("christmas"), LocalDate.parse("2026-12-28"))
        assertEquals("christmas:2027", christmas?.key)
        assertEquals(LocalDate.parse("2027-12-25"), christmas?.date)
        assertEquals("christmas:2026", HolidayDrafts.next(builtIn("christmas"), LocalDate.parse("2026-12-27"))?.key)
    }

    @Test
    fun `a lunar date that falls in the next calendar year is still found`() {
        val yearEnd = Holiday("year-end", "Year end", HolidayDate.Lunar(12, 1))
        val next = HolidayDrafts.next(yearEnd, LocalDate.parse("2027-01-03"))
        assertEquals(LocalDate.parse("2027-01-08"), next?.date)
        assertEquals("year-end:2026", next?.key)
    }

    @Test
    fun `a date on the one year horizon is next and a date past it is not`() {
        val firstSunday = Holiday("first-sunday", "First Sunday", HolidayDate.NthWeekday(11, DayOfWeek.SUNDAY.value, 1))
        assertEquals(LocalDate.parse("2026-11-01"), firstSunday.occurrence(2026))
        assertEquals(LocalDate.parse("2027-11-07"), firstSunday.occurrence(2027))

        // November 1 2026 is a Sunday, so the block ends that day. A week later the next
        // one, November 7 2027, lands on the horizon of November 7 2026.
        val onHorizon = HolidayDrafts.next(firstSunday, LocalDate.parse("2026-11-07"))
        assertEquals("first-sunday:2027", onHorizon?.key)
        assertEquals(LocalDate.parse("2027-11-07"), onHorizon?.date)

        // The day after the 2026 block, that same 2027 date is past a year out.
        assertNull(HolidayDrafts.next(firstSunday, LocalDate.parse("2026-11-02")))
    }

    @Test
    fun `only a monday to friday rule is pinned off the weekend`() {
        assertFalse(builtIn("thanksgiving").canFallOnWeekend)
        assertTrue(builtIn("christmas").canFallOnWeekend)
        assertTrue(builtIn("lunar-new-year").canFallOnWeekend)
        assertTrue(builtIn("mid-autumn").canFallOnWeekend)
        assertTrue(Holiday("sat", "Sat", HolidayDate.NthWeekday(1, DayOfWeek.SATURDAY.value, 1)).canFallOnWeekend)
        assertTrue(Holiday("sun", "Sun", HolidayDate.NthWeekday(1, DayOfWeek.SUNDAY.value, 1)).canFallOnWeekend)
        assertFalse(Holiday("mon", "Mon", HolidayDate.NthWeekday(1, DayOfWeek.MONDAY.value, 1)).canFallOnWeekend)
    }

    @Test
    fun `a date rule reads as a phrase`() {
        assertEquals("4th Thursday of November", builtIn("thanksgiving").date.describe())
        assertEquals("December 25", builtIn("christmas").date.describe())
        assertEquals("Lunar 1/1", builtIn("lunar-new-year").date.describe())
        assertEquals("Lunar 8/15", builtIn("mid-autumn").date.describe())
        assertEquals("Last Monday of May", HolidayDate.NthWeekday(5, DayOfWeek.MONDAY.value, -1).describe())
        assertEquals("1st Friday of January", HolidayDate.NthWeekday(1, DayOfWeek.FRIDAY.value, 1).describe())
        assertEquals("2nd Saturday of July", HolidayDate.NthWeekday(7, DayOfWeek.SATURDAY.value, 2).describe())
        assertEquals("3rd Sunday of March", HolidayDate.NthWeekday(3, DayOfWeek.SUNDAY.value, 3).describe())
    }

    @Test
    fun `occurrences are the open blocks ahead, in date order, with no horizon`() {
        val christmas = builtIn("christmas")
        val open = HolidayDrafts.occurrences(christmas, LocalDate.parse("2026-12-27"), 3)
        assertEquals(listOf("christmas:2026", "christmas:2027", "christmas:2028"), open.map { it.key })
        assertEquals(LocalDate.parse("2026-12-19")..LocalDate.parse("2026-12-27"), open[0].block)

        assertEquals(
            listOf("christmas:2027", "christmas:2028"),
            HolidayDrafts.occurrences(christmas, LocalDate.parse("2026-12-28"), 2).map { it.key },
        )

        // A Saturday christmas: the side decides whether December 27 is still inside the block.
        val before = christmas.copy(weekendSide = WeekendSide.BEFORE)
        val after = christmas.copy(weekendSide = WeekendSide.AFTER)
        assertEquals("christmas:2028", HolidayDrafts.occurrences(before, LocalDate.parse("2027-12-27"), 1).single().key)
        val kept = HolidayDrafts.occurrences(after, LocalDate.parse("2027-12-27"), 1).single()
        assertEquals("christmas:2027", kept.key)
        assertEquals(LocalDate.parse("2027-12-25")..LocalDate.parse("2028-01-02"), kept.block)

        // next() has a one-year horizon; occurrences does not.
        val firstSunday = Holiday("first-sunday", "First Sunday", HolidayDate.NthWeekday(11, DayOfWeek.SUNDAY.value, 1))
        assertNull(HolidayDrafts.next(firstSunday, LocalDate.parse("2026-11-02")))
        assertEquals(
            listOf(LocalDate.parse("2027-11-07"), LocalDate.parse("2028-11-05")),
            HolidayDrafts.occurrences(firstSunday, LocalDate.parse("2026-11-02"), 2).map { it.date },
        )
    }

    @Test
    fun `occurrences start the year before and skip a year a rule does not have`() {
        val yearEnd = Holiday("year-end", "Year end", HolidayDate.Lunar(12, 1))
        val spanning = HolidayDrafts.occurrences(yearEnd, LocalDate.parse("2027-01-03"), 2)
        assertEquals("year-end:2026", spanning[0].key)
        assertEquals(LocalDate.parse("2027-01-08"), spanning[0].date)
        assertTrue(spanning[1].date > spanning[0].date)

        val leap = Holiday("leap", "Leap day", HolidayDate.Fixed(2, 29))
        assertEquals(
            listOf(LocalDate.parse("2028-02-29"), LocalDate.parse("2032-02-29")),
            HolidayDrafts.occurrences(leap, LocalDate.parse("2026-03-01"), 2).map { it.date },
        )
        // 2100 is not a leap year, so the next February 29 after 2096 is 2104.
        assertEquals(
            LocalDate.parse("2104-02-29"),
            HolidayDrafts.occurrences(leap, LocalDate.parse("2097-03-01"), 1).single().date,
        )
    }

    @Test
    fun `skipped lists open blocks by date and ignores a key it cannot place`() {
        val leap = Holiday("leap", "Leap day", HolidayDate.Fixed(2, 29))
        val today = LocalDate.parse("2026-12-28")
        val listed = HolidayDrafts.skipped(
            Holiday.builtIns + leap,
            setOf(
                "christmas:2026",
                "christmas:2027",
                "mid-autumn:2027",
                "thanksgiving:2026",
                "no-such:2026",
                "thanksgiving",
                "leap:2026",
            ),
            today,
        )
        assertEquals(listOf("mid-autumn:2027", "christmas:2027"), listed.map { it.key })
        assertEquals(
            listOf(LocalDate.parse("2027-09-15"), LocalDate.parse("2027-12-25")),
            listed.map { it.date },
        )
        assertEquals("Christmas", listed.last().holiday.name)

        // December 27 is the last day of Christmas 2026's block, so the key still belongs here.
        assertEquals(
            "christmas:2026",
            HolidayDrafts.skipped(Holiday.builtIns, setOf("christmas:2026"), LocalDate.parse("2026-12-27")).single().key,
        )

        // The year is the segment after the last colon, so an id may itself contain one.
        val odd = Holiday("a:b", "Odd", HolidayDate.Fixed(1, 1))
        val placed = HolidayDrafts.skipped(listOf(odd), setOf("a:b:2026"), LocalDate.parse("2026-01-01"))
        assertEquals("a:b:2026", placed.single().key)
        assertEquals("Odd", placed.single().holiday.name)
        assertEquals(LocalDate.parse("2026-01-01"), placed.single().date)
    }

    @Test
    fun `skipped uses the block's end, so the weekend side can keep a day that has passed`() {
        val today = LocalDate.parse("2027-12-27")
        val after = builtIn("christmas").copy(weekendSide = WeekendSide.AFTER)
        assertEquals(
            "christmas:2027",
            HolidayDrafts.skipped(listOf(after), setOf("christmas:2027"), today).single().key,
        )
        val before = after.copy(weekendSide = WeekendSide.BEFORE)
        assertTrue(HolidayDrafts.skipped(listOf(before), setOf("christmas:2027"), today).isEmpty())
    }

    @Test
    fun `a new holiday id is a ulid with the holiday prefix`() {
        val id = Holiday.newId()
        assertTrue(id.matches(Regex("holiday_[0-9A-HJ-KMNP-TV-Z]{26}")))
        assertTrue(Holiday.newId() != id)
    }

    private fun builtIn(id: String) = Holiday.builtIns.single { it.id == id }
}
