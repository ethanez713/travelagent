package extract

import ledger.Precision
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ICalendarTest {

    private fun event(body: String) = ICalendar.events(
        "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\n$body\r\nEND:VEVENT\r\nEND:VCALENDAR"
    ).single()

    @Test
    fun `a folded line is rejoined before it is parsed`() {
        val folded = "DESCRIPTION:Northeast Regional. Confirmation: 7A2B9C and more te\r\n xt here"
        assertEquals(
            "Northeast Regional. Confirmation: 7A2B9C and more text here",
            event(folded).text("DESCRIPTION"),
        )
    }

    @Test
    fun `escaped commas, semicolons and newlines are decoded`() {
        val raw = """DESCRIPTION:one\, two\; three\nfour"""
        assertEquals("one, two; three\nfour", event(raw).text("DESCRIPTION"))
    }

    @Test
    fun `a TZID parameter yields a real IANA zone, which L1 cannot`() {
        val time = ICalendar.time(event("DTSTART;TZID=America/New_York:20260821T091500").property("DTSTART"))!!
        assertEquals("America/New_York", time.timezone)
        assertEquals("2026-08-21T09:15", time.render())
        assertEquals(Precision.DATETIME, time.precision)
    }

    @Test
    fun `a Z timestamp is UTC and a VALUE=DATE stays a date`() {
        val utc = ICalendar.time(event("DTSTART:20260821T134500Z").property("DTSTART"))!!
        assertEquals("UTC", utc.timezone)

        val date = ICalendar.time(event("DTSTART;VALUE=DATE:20260901").property("DTSTART"))!!
        assertEquals(Precision.DATE, date.precision)
        assertEquals("2026-09-01", date.render())
    }

    @Test
    fun `a bare local time claims no zone rather than guessing one`() {
        assertNull(ICalendar.time(event("DTSTART:20260821T091500").property("DTSTART"))!!.timezone)
    }

    @Test
    fun `a quoted parameter containing a colon does not split the value`() {
        val property = event("""DTSTART;X-NOTE="gate: B4";TZID="Europe/Lisbon":20260821T091500""").property("DTSTART")!!
        assertEquals("gate: B4", property.parameters["X-NOTE"])
        assertEquals("Europe/Lisbon", property.parameters["TZID"])
        assertEquals("20260821T091500", property.value)
    }

    @Test
    fun `several events in one calendar are all returned`() {
        val calendar = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:a
            SUMMARY:First
            END:VEVENT
            BEGIN:VEVENT
            UID:b
            SUMMARY:Second
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        assertEquals(listOf("First", "Second"), ICalendar.events(calendar).map { it.text("SUMMARY") })
    }

    @Test
    fun `an unreadable date yields nothing rather than a wrong instant`() {
        assertNull(ICalendar.time(event("DTSTART:not-a-date").property("DTSTART")))
        assertNull(ICalendar.time(null))
    }

    @Test
    fun `text outside a VEVENT is ignored`() {
        assertTrue(ICalendar.events("BEGIN:VCALENDAR\r\nPRODID:-//x//EN\r\nEND:VCALENDAR").isEmpty())
    }

    @Test
    fun `an alarm inside an event does not lend it a description`() {
        val event = event("BEGIN:VALARM\r\nDESCRIPTION:Reminder\r\nEND:VALARM\r\nDESCRIPTION:Confirmation: 7QK2LM")
        assertEquals("Confirmation: 7QK2LM", event.text("DESCRIPTION"))
    }

    @Test
    fun `a time without seconds is read, and a duration gives the end`() {
        val event = event("DTSTART:20261001T0900\r\nDURATION:PT2H30M")
        val start = ICalendar.time(event.property("DTSTART"))!!
        assertEquals("2026-10-01T09:00", start.render())
        assertEquals("2026-10-01T11:30", ICalendar.end(event, start)!!.render())
    }

    @Test
    fun `a Windows zone name names no zone`() {
        assertNull(ICalendar.time(event("DTSTART;TZID=Eastern Standard Time:20260821T091500").property("DTSTART"))!!.timezone)
    }

    @Test
    fun `a calendar that withdraws its events cancels them`() {
        val calendar = "BEGIN:VCALENDAR\r\nMETHOD:CANCEL\r\nBEGIN:VEVENT\r\nSUMMARY:Stay\r\nEND:VEVENT\r\nEND:VCALENDAR"
        assertTrue(ICalendar.events(calendar).single().isCancelled)
    }
}
