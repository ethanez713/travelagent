package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
        assertEquals("4 nights · 21–23 Nov, 27 Nov", nightRanges(nights))
    }

    @Test
    fun `a range across a month names both months, and one night is singular`() {
        val nights = generateSequence(day("2026-11-21")) { it.plusDays(1) }.take(12).toList()
        assertEquals("12 nights · 21 Nov–2 Dec", nightRanges(nights))
        assertEquals("1 night · 27 Nov", nightRanges(listOf(day("2026-11-27"))))
    }

    @Test
    fun `ranges past the second are counted, not listed`() {
        val nights = listOf("2026-11-01", "2026-11-03", "2026-11-05", "2026-11-07").map(::day)
        assertEquals("4 nights · 1 Nov, 3 Nov, +2 more", nightRanges(nights))
    }

    @Test
    fun `a missing bed's brief is its night ranges and any other item's is its detail`() {
        val beds = ItemResult(ChecklistItem.BEDS, ItemResult.State.MISSING, emptyList(), "2026-11-27",
            nights = listOf(day("2026-11-27")))
        assertEquals("1 night · 27 Nov", beds.brief)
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
}
