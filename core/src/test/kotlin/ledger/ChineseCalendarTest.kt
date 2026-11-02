package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChineseCalendarTest {

    @Test
    fun `each year reaches the next new year in months of 29 or 30 days`() {
        val years = ChineseCalendar.years
        assertEquals((2020..2099).toList(), years.keys.sorted())
        for (year in 2020..2099) {
            val row = years.getValue(year)
            assertTrue(row.lengths.all { it == 29 || it == 30 }, "$year")
            assertTrue(row.leap in 0..12, "$year")
            assertEquals(if (row.leap == 0) 12 else 13, row.lengths.size, "$year")
            assertEquals(row.newYear, ChineseCalendar.toGregorian(year, 1, 1), "$year")
        }
        for (year in 2020 until 2099) {
            val row = years.getValue(year)
            val span = row.lengths.sum().toLong()
            assertEquals(years.getValue(year + 1).newYear, row.newYear.plusDays(span), "$year")
        }
    }

    @Test
    fun `lunar new year falls on the published day`() {
        assertEquals(LocalDate.parse("2026-02-17"), ChineseCalendar.toGregorian(2026, 1, 1))
        assertEquals(LocalDate.parse("2027-02-06"), ChineseCalendar.toGregorian(2027, 1, 1))
        assertEquals(LocalDate.parse("2028-01-26"), ChineseCalendar.toGregorian(2028, 1, 1))
        assertEquals(LocalDate.parse("2030-02-03"), ChineseCalendar.toGregorian(2030, 1, 1))
    }

    @Test
    fun `the fifteenth of the eighth month falls on the published day`() {
        assertEquals(LocalDate.parse("2026-09-25"), ChineseCalendar.toGregorian(2026, 8, 15))
        assertEquals(LocalDate.parse("2027-09-15"), ChineseCalendar.toGregorian(2027, 8, 15))
        assertEquals(LocalDate.parse("2028-10-03"), ChineseCalendar.toGregorian(2028, 8, 15))
    }

    @Test
    fun `2025's sixth month is the first of the two, and the leap one is not used`() {
        val year = ChineseCalendar.years.getValue(2025)
        assertEquals(6, year.leap)
        assertEquals(13, year.lengths.size)
        assertEquals(LocalDate.parse("2025-06-25"), ChineseCalendar.toGregorian(2025, 6, 1))
        assertEquals(LocalDate.parse("2025-08-23"), ChineseCalendar.toGregorian(2025, 7, 1))
    }

    @Test
    fun `a day past the month is its last day, so a short twelfth month's 30th is new year's eve`() {
        assertEquals(LocalDate.parse("2026-03-18"), ChineseCalendar.toGregorian(2026, 1, 30))
        assertEquals(LocalDate.parse("2026-03-17"), ChineseCalendar.toGregorian(2026, 1, 29))
        assertEquals(LocalDate.parse("2027-02-05"), ChineseCalendar.toGregorian(2026, 12, 30))
        assertEquals(LocalDate.parse("2027-02-05"), ChineseCalendar.toGregorian(2026, 12, 29))
    }

    @Test
    fun `a year or a month outside the table is absent`() {
        assertNull(ChineseCalendar.toGregorian(2019, 1, 1))
        assertNull(ChineseCalendar.toGregorian(2100, 1, 1))
        assertNull(ChineseCalendar.toGregorian(2026, 0, 1))
        assertNull(ChineseCalendar.toGregorian(2026, 13, 1))
    }
}
