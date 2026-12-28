package ledger

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DescribeTest {
    private fun day(text: String) = LocalDate.parse(text)

    @Test
    fun `a display name drops the month the date line already carries`() {
        assertEquals("Pacific Northwest", Trip("2026-11 Pacific Northwest").displayName)
        assertEquals("New York 2", Trip("2026-07 New York 2").displayName)
        assertEquals("Wedding", Trip("Wedding").displayName)
        assertEquals("2026-11 ", Trip("2026-11 ").displayName)
    }

    @Test
    fun `a booking entered by hand is named by its title, with its route only when that is two codes`() {
        fun manual(title: String, from: String, to: String) = Reservation.of(
            ParsedReservation(
                ReservationType.FERRY, BookingStatus.CONFIRMED, title,
                fromName = from, toName = to, parseConfidence = ParseConfidence.MANUAL,
            ),
            origin = null,
        )
        assertEquals("Douro valley day cruise", manual("Douro valley day cruise", "Porto", "Porto").headline())
        assertEquals("WN 3581 ORD→PDX", manual("WN 3581", "ord", "PDX").headline())
    }

    @Test
    fun `consecutive nights collapse into ranges`() {
        val nights = listOf("2026-11-21", "2026-11-22", "2026-11-23", "2026-11-27").map(::day)
        assertEquals("4 nights, 21 to 23 Nov, Fri 27 Nov", nightsText(nights))
    }

    @Test
    fun `a range across a month names both months, and one night is singular`() {
        val nights = generateSequence(day("2026-11-21")) { it.plusDays(1) }.take(12).toList()
        assertEquals("12 nights, 21 Nov to 2 Dec", nightsText(nights))
        assertEquals("1 night, Fri 27 Nov", nightsText(listOf(day("2026-11-27"))))
    }

    @Test
    fun `ranges past the second are counted, not listed`() {
        val nights = listOf("2026-11-01", "2026-11-03", "2026-11-05", "2026-11-07").map(::day)
        assertEquals("4 nights, Sun 1 Nov, Tue 3 Nov, +2 more", nightsText(nights))
    }

    @Test
    fun `a missing bed's brief is its night ranges and any other item's is its detail`() {
        val beds = ItemResult(ChecklistItem.BEDS, ItemResult.State.MISSING, emptyList(), "2026-11-27",
            nights = listOf(day("2026-11-27")))
        assertEquals("1 night, Fri 27 Nov", beds.brief)
        val car = ItemResult(ChecklistItem.GETTING_AROUND, ItemResult.State.MISSING, emptyList(), "no car rental")
        assertEquals("no car rental", car.brief)
    }

    @Test
    fun `a countdown counts to the start, then through the trip, then stops`() {
        val start = day("2026-11-21")
        val end = day("2026-12-02")
        assertEquals("in 50 days", countdown(start, end, day("2026-10-02")))
        assertEquals("tomorrow", countdown(start, end, day("2026-11-20")))
        assertEquals("today", countdown(start, end, start))
        assertEquals("day 3 of 12", countdown(start, end, day("2026-11-23")))
        assertNull(countdown(start, end, day("2026-12-03")))
        assertNull(countdown(start, null, day("2026-11-23")))
        assertNull(countdown(null, end, day("2026-10-02")))
    }

    @Test
    fun `a headline is the one-line name without its date, falling back to the title`() {
        val leg = reservation(flight("WN", "3581", "2026-11-21T08:00", from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"))
        assertEquals("WN 3581 ORD→PDX 2026-11-21", leg.oneLine())
        assertEquals("WN 3581 ORD→PDX", leg.headline())
        val bare = reservation(lodging().copy(provider = null, title = "Studio by the park"))
        assertEquals("Studio by the park", bare.headline())
    }

    @Test
    fun `a place that already starts with the provider is not named twice`() {
        val venue = reservation(
            lodging(provider = "Corner Bistro").copy(fromName = "Corner Bistro, Chicago"),
        )
        assertEquals("Corner Bistro, Chicago", venue.headline())
        val other = reservation(lodging(provider = "Hyatt").copy(fromName = "Hyatt Regency Seattle"))
        assertEquals("Hyatt Regency Seattle", other.headline())
        val flight = reservation(flight(carrier = "AA", number = "1", from = "AAA", to = "BBB"))
        assertEquals("AA 1 AAA→BBB", flight.headline())
    }

    @Test
    fun `a year goes on every date when asked for, and a stay across New Year names both`() {
        val leg = reservation(flight(departure = "2026-11-21T08:00"))
        assertEquals("21 Nov 08:00", leg.whenLine())
        assertEquals("21 Nov 2026 08:00", leg.whenLine(withYear = true))
        val stay = reservation(lodging(checkIn = "2026-11-21", checkOut = "2026-11-24"))
        assertEquals("21–24 Nov 2026", stay.whenLine(withYear = true))
        val newYear = reservation(lodging(checkIn = "2026-12-30", checkOut = "2027-01-02"))
        assertEquals("30 Dec 2026–2 Jan 2027", newYear.whenLine(withYear = true))
        assertEquals("30 Dec–2 Jan", newYear.whenLine())
    }

    @Test
    fun `checklist evidence is named without a date, and the report line has an iso one`() {
        val leg = reservation(flight("WN", "3581", "2026-11-21T08:00", from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"))
        assertEquals("WN 3581 ORD→PDX 2026-11-21", leg.oneLine())
        val done = ItemResult(ChecklistItem.GETTING_THERE, ItemResult.State.DONE, listOf(leg), "")
        assertEquals("WN 3581 ORD→PDX", done.because)
    }

    @Test
    fun `the sheet still names nights as a day and a month`() {
        val nights = listOf("2026-11-21", "2026-11-22", "2026-11-23", "2026-11-27").map(::day)
        assertEquals("4 nights · 21–23 Nov, 27 Nov", sheetNightRanges(nights))
        val across = generateSequence(day("2026-11-21")) { it.plusDays(1) }.take(12).toList()
        assertEquals("12 nights · 21 Nov–2 Dec", sheetNightRanges(across))
    }

    @Test
    fun `an offset is said without its zeros`() {
        assertEquals(
            listOf("GMT", "GMT+1", "GMT-3", "GMT+10", "GMT+5:30", "CET"),
            listOf("GMT+00:00", "GMT+01:00", "GMT-03:00", "GMT+10:00", "GMT+05:30", "CET").map(::shortOffset),
        )
    }

    @Test
    fun `a zone abbreviation is the one for that moment, and a missing zone is left off`() {
        val winter = WallTime.dateTime(LocalDateTime.parse("2027-03-12T22:05"), "America/New_York")
        assertEquals("EST", winter.zoneAbbreviation())
        assertEquals("Fri 12 Mar, 22:05 EST", winter.textWithZone(day("2027-01-05")))
        val summer = WallTime.dateTime(LocalDateTime.parse("2026-07-04T15:00"), "America/New_York")
        assertEquals("EDT", summer.zoneAbbreviation())
        val dated = WallTime.date(day("2026-11-21"), "America/New_York")
        assertEquals("Sat 21 Nov EST", dated.textWithZone(day("2026-11-01")))
        assertNull(WallTime.dateTime(LocalDateTime.parse("2027-03-12T22:05")).zoneAbbreviation())
        assertEquals("Fri 12 Mar, 22:05", WallTime.dateTime(LocalDateTime.parse("2027-03-12T22:05"), "Not/AZone").textWithZone(day("2027-01-05")))
    }

    @Test
    fun `a live booking wholly outside the trip, widened by a day, is outside it`() {
        val start = day("2026-11-21")
        val end = day("2026-12-03")
        val before = reservation(flight(departure = "2026-11-19T08:00"))
        val after = reservation(lodging(checkIn = "2026-12-05", checkOut = "2026-12-08"))
        assertTrue(before.outsideTrip(start, end))
        assertTrue(after.outsideTrip(start, end))
        val eve = reservation(flight(departure = "2026-11-20T08:00"))
        val morningAfter = reservation(flight(departure = "2026-12-04T08:00"))
        val overlapping = reservation(lodging(checkIn = "2026-11-19", checkOut = "2026-11-22"))
        assertFalse(eve.outsideTrip(start, end))
        assertFalse(morningAfter.outsideTrip(start, end))
        assertFalse(overlapping.outsideTrip(start, end))
    }

    @Test
    fun `a cancelled or replaced booking is not outside, and a trip needs both ends`() {
        val start = day("2026-11-21")
        val end = day("2026-12-03")
        val cancelled = reservation(flight(departure = "2026-11-19T08:00", status = BookingStatus.CANCELLED))
        val replaced = reservation(flight(departure = "2026-12-05T08:00")).copy(supersededBy = "later")
        val undated = reservation(flight().copy(start = null, end = null))
        val away = reservation(flight(departure = "2026-11-19T08:00"))
        assertFalse(cancelled.outsideTrip(start, end))
        assertFalse(replaced.outsideTrip(start, end))
        assertFalse(undated.outsideTrip(start, end))
        assertFalse(away.outsideTrip(null, end))
        assertFalse(away.outsideTrip(start, null))
    }

    private fun view(start: String?, end: String?) = TripView(
        trip = trip(start = start, end = end),
        suggested = false,
        start = start?.let(::day),
        end = end?.let(::day),
        members = emptyList(),
        background = emptyList(),
        checklist = TripChecklist(emptyList()),
        done = 0,
        total = 0,
    )
}
