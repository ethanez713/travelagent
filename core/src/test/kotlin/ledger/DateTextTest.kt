package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DateTextTest {
    private val today = LocalDate.parse("2026-10-10")
    private fun day(text: String) = DateText.date(text, today)?.toString()
    private fun time(text: String) = DateText.wallTime(text, today)?.render()

    @Test
    fun `a date reads the ways a person types it, month first when slashed`() {
        listOf("2027-03-12", "3/12/2027", "03/12/27", "Mar 12 2027", "March 12, 2027", "12 Mar 2027", "12th march 2027")
            .forEach { assertEquals("2027-03-12", day(it), it) }
    }

    @Test
    fun `a date with no year is its next occurrence`() {
        assertEquals("2027-03-12", day("Mar 12"))
        assertEquals("2026-11-21", day("11/21"))
        assertEquals("2026-10-10", day("10 Oct"))
        assertEquals("2027-10-09", day("Oct 9"))
    }

    @Test
    fun `a day the month does not have is refused rather than moved`() {
        assertNull(day("2027-02-31"))
        assertNull(day("2/31/2027"))
        assertNull(day("2027-13-45"))
        assertNull(day("banana"))
        assertNull(day("Mar"))
        assertNull(day(""))
    }

    @Test
    fun `a time follows its date in either clock`() {
        assertEquals("2027-03-19T09:30", time("2027-03-19T09:30"))
        assertEquals("2027-03-19T09:30", time("3/19/2027 9:30am"))
        assertEquals("2027-03-19T18:00", time("Mar 19 6pm"))
        assertEquals("2027-03-19T18:05", time("19 Mar 2027, 18:05"))
        assertEquals("2027-03-19T00:15", time("Mar 19 at 12:15 am"))
        assertEquals("2026-11-21T12:00", time("Nov 21 12pm"))
    }

    @Test
    fun `picking a day rewrites the date and keeps a time already typed`() {
        val picked = LocalDate.parse("2027-06-01")
        assertEquals("6/1/27 8:00am", DateText.keepingTime("3/12/27 8:00am", picked))
        assertEquals("6/1/27 12:15 am", DateText.keepingTime("Mar 19 at 12:15 am", picked))
        assertEquals("6/1/27 09:30", DateText.keepingTime("2027-03-19T09:30", picked))
        assertEquals("6/1/27 18:05", DateText.keepingTime("19 Mar 2027, 18:05", picked))
        assertEquals("6/1/27 9pm", DateText.keepingTime("9pm", picked))
    }

    @Test
    fun `picking a day on text with no time writes just the date`() {
        val picked = LocalDate.parse("2027-03-12")
        assertEquals("3/12/27", DateText.keepingTime("Mar 12", picked))
        assertEquals("3/12/27", DateText.keepingTime("", picked))
        assertEquals("3/12/27", DateText.keepingTime("banana", picked))
    }

    @Test
    fun `a date alone stays a date, and the day of the month is never taken for an hour`() {
        assertEquals("2027-03-12", time("Mar 12"))
        assertEquals("2027-03-12", time("12 Mar 2027"))
        assertNull(time("Mar 12 25:00"))
        assertNull(time("Mar 12 13pm"))
    }
}
