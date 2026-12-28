package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DayTextTest {
    private fun day(text: String) = LocalDate.parse(text)
    private val today = day("2026-12-27")

    @Test
    fun `a day names its weekday, and its year only when it could be another year's`() {
        assertEquals("Sat 20 Mar", day("2027-03-20").dayText(today))
        assertEquals("Sat 4 Sep", day("2027-09-04").dayText(today))
        assertEquals("Sat 27 Nov 2027", day("2027-11-27").dayText(today))
        assertEquals("Tue 2 Dec 2025", day("2025-12-02").dayText(today))
        assertEquals("Wed 2 Dec", day("2026-12-02").dayText(today))
    }

    @Test
    fun `a span says its month once, and both years only where they differ`() {
        assertEquals("Fri 15 to Mon 18 Jan", spanText(day("2027-01-15"), day("2027-01-18"), today))
        assertEquals("Sat 30 Jan to Sun 7 Feb", spanText(day("2027-01-30"), day("2027-02-07"), today))
        assertEquals("30 Jan to 7 Feb", spanText(day("2027-01-30"), day("2027-02-07"), today, weekdays = false))
        assertEquals("Tue 29 Dec to Sat 2 Jan", spanText(day("2026-12-29"), day("2027-01-02"), today))
        assertEquals("Mon 30 Dec 2024 to Thu 2 Jan 2025", spanText(day("2024-12-30"), day("2025-01-02"), today))
        assertEquals("Fri 12 to Sun 21 Mar 2027", spanText(day("2027-03-12"), day("2027-03-21"), day("2026-01-01")))
        assertEquals("Fri 15 Jan", spanText(day("2027-01-15"), day("2027-01-15"), today))
    }

    @Test
    fun `a leg is dated by its departure and a stay by both ends`() {
        val overnight = reservation(IBERIA.first())
        assertEquals("Mon 2 Nov, 17:20", overnight.whenText(firstOfOctober))
        assertEquals("Tue 3 to Thu 5 Nov", reservation(IBERIA[1]).whenText(firstOfOctober))
        assertEquals("no date", reservation(IBERIA[1].copy(start = null, end = null)).whenText(firstOfOctober))
    }

    @Test
    fun `a trip with one end says from or until`() {
        fun view(start: String?, end: String?) =
            tripView(Trip("One end", start?.let(LocalDate::parse), end?.let(LocalDate::parse))).spanText(firstOfOctober)
        assertEquals("from Sat 21 Nov", view("2026-11-21", null))
        assertEquals("until Thu 3 Dec", view(null, "2026-12-03"))
        assertEquals("no dates", view(null, null))
    }
}
