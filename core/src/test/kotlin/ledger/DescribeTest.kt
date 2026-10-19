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
        assertEquals("4 nights · 11/21–11/23/26, 11/27/26", nightRanges(nights))
    }

    @Test
    fun `a range across a month names both months, and one night is singular`() {
        val nights = generateSequence(day("2026-11-21")) { it.plusDays(1) }.take(12).toList()
        assertEquals("12 nights · 11/21–12/2/26", nightRanges(nights))
        assertEquals("1 night · 11/27/26", nightRanges(listOf(day("2026-11-27"))))
    }

    @Test
    fun `a night range across years names both years`() {
        val nights = generateSequence(day("2026-12-28")) { it.plusDays(1) }.take(7).toList()
        assertEquals("7 nights · 12/28/26–1/3/27", nightRanges(nights))
        assertEquals("12/28/26–1/3/27", usRange(day("2026-12-28"), day("2027-01-03")))
    }

    @Test
    fun `ranges past the second are counted, not listed`() {
        val nights = listOf("2026-11-01", "2026-11-03", "2026-11-05", "2026-11-07").map(::day)
        assertEquals("4 nights · 11/1/26, 11/3/26, +2 more", nightRanges(nights))
    }

    @Test
    fun `a missing bed's brief is its night ranges and any other item's is its detail`() {
        val beds = ItemResult(ChecklistItem.BEDS, ItemResult.State.MISSING, emptyList(), "2026-11-27",
            nights = listOf(day("2026-11-27")))
        assertEquals("1 night · 11/27/26", beds.brief)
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
    fun `the app dates a leg, a stay, and a stay across the new year`() {
        val leg = reservation(flight(departure = "2026-11-21T08:00"))
        assertEquals("11/21/26 08:00", leg.usWhen())
        val stay = reservation(lodging(checkIn = "2026-11-21", checkOut = "2026-11-24"))
        assertEquals("11/21–11/24/26", stay.usWhen())
        val newYear = reservation(lodging(checkIn = "2026-12-30", checkOut = "2027-01-02"))
        assertEquals("12/30/26–1/2/27", newYear.usWhen())
        assertEquals("11/21/26", day("2026-11-21").usDate())
        assertEquals("3/12/27", day("2027-03-12").usDate())
    }

    @Test
    fun `a trip header names the weekday, and a one-ended trip says from or until`() {
        val span = view("2026-11-21", "2026-12-03")
        assertEquals("Sat 11/21/26 – Thu 12/3/26", span.longDateLine())
        assertEquals("11/21–12/3/26", span.usDateLine())
        assertEquals("Sat 11/21/26", view("2026-11-21", "2026-11-21").longDateLine())
        assertEquals("from 11/21/26", view("2026-11-21", null).usDateLine())
        assertEquals("until 12/3/26", view(null, "2026-12-03").usDateLine())
        assertEquals("no dates yet", view(null, null).usDateLine())
        assertEquals("no dates yet", view(null, null).longDateLine())
    }

    @Test
    fun `months out is the start month from today, and a trip under way is this month`() {
        val today = day("2026-10-19")
        assertEquals(0, view("2026-10-28", "2026-11-02").monthsOut(today))
        assertEquals(0, view("2026-09-02", "2026-10-20").monthsOut(today))
        assertEquals(3, view("2027-01-04", "2027-01-09").monthsOut(today))
        assertEquals(6, view("2027-07-01", "2027-07-08").monthsOut(today))
        assertNull(view(null, "2026-12-01").monthsOut(today))
        assertEquals(1, view("2027-01-02", "2027-01-06").monthsOut(day("2026-12-20")))
        assertNull(view("2026-09-02", "2026-10-05").monthsOut(today))
    }

    @Test
    fun `checklist evidence uses the app date, and the report line keeps its iso date`() {
        val leg = reservation(flight("WN", "3581", "2026-11-21T08:00", from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"))
        assertEquals("WN 3581 ORD→PDX 11/21/26", leg.usLine())
        assertEquals("WN 3581 ORD→PDX 2026-11-21", leg.oneLine())
        val done = ItemResult(ChecklistItem.GETTING_THERE, ItemResult.State.DONE, listOf(leg), "")
        assertEquals("WN 3581 ORD→PDX 11/21/26", done.because)
    }

    @Test
    fun `the sheet still names nights as a day and a month`() {
        val nights = listOf("2026-11-21", "2026-11-22", "2026-11-23", "2026-11-27").map(::day)
        assertEquals("4 nights · 21–23 Nov, 27 Nov", sheetNightRanges(nights))
        val across = generateSequence(day("2026-11-21")) { it.plusDays(1) }.take(12).toList()
        assertEquals("12 nights · 21 Nov–2 Dec", sheetNightRanges(across))
    }

    @Test
    fun `a zone abbreviation is the one for that moment, and a missing zone is left off`() {
        val winter = WallTime.dateTime(LocalDateTime.parse("2027-03-12T22:05"), "America/New_York")
        assertEquals("3/12/27 22:05", winter.usText())
        assertEquals("EST", winter.zoneAbbreviation())
        assertEquals("3/12/27 22:05 EST", winter.usTextWithZone())
        val summer = WallTime.dateTime(LocalDateTime.parse("2026-07-04T15:00"), "America/New_York")
        assertEquals("EDT", summer.zoneAbbreviation())
        val dated = WallTime.date(day("2026-11-21"), "America/New_York")
        assertEquals("11/21/26 EST", dated.usTextWithZone())
        assertNull(WallTime.dateTime(LocalDateTime.parse("2027-03-12T22:05")).zoneAbbreviation())
        assertEquals("3/12/27 22:05", WallTime.dateTime(LocalDateTime.parse("2027-03-12T22:05"), "Not/AZone").usTextWithZone())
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
        firstMissing = null,
    )
}
