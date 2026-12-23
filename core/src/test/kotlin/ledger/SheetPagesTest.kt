package ledger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SheetPagesTest {
    private val today = LocalDate.parse("2026-10-02")
    private val places = PlaceDirectory.airports

    @Test
    fun `rows use the same words as the app and carry no ids or codes`() {
        val portland = trip(name = "2026-11 Portland", start = "2026-11-21", end = "2026-11-29").copy(
            marks = mapOf(ChecklistItem.GETTING_AROUND to Mark(Mark.Kind.NOT_NEEDED, "walking")),
            customItems = listOf(CustomItem("item_secret", "Book the ferry")),
        )
        val formula = trip(name = "=1+1", start = "2026-11-30", end = "2026-12-02")
        val someday = trip(name = "Someday", start = null, end = null)
        val march = trip(name = "2026-03 March", start = "2026-03-01", end = "2026-03-04")
        val going = filed(
            portland,
            flight(
                carrier = "WN", number = "3581", departure = "2026-11-21T08:00", confirmation = "FLIGHTSECRET",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)",
            ),
            "out",
        )
        val stay = filed(
            portland,
            lodging(confirmation = "STAYSECRET", checkIn = "2026-11-21", checkOut = "2026-11-29"),
            "stay",
        )
        val cancelled = filed(
            portland,
            flight(
                carrier = "DL", number = "1", departure = "2026-11-22T09:00", confirmation = "CANCELSECRET",
                status = BookingStatus.CANCELLED, from = "Chicago O'Hare (ORD)", to = "Seattle (SEA)",
            ),
            "cx",
        )
        val pastStay = filed(
            march,
            lodging(confirmation = "PASTSECRET", checkIn = "2026-03-01", checkOut = "2026-03-04"),
            "past",
        )
        val background = reservation(
            lodging(provider = "Cafe", confirmation = "BACKSECRET", checkIn = "2026-12-20", checkOut = "2026-12-21"),
            "bg",
        ).copy(filing = Filing.BACKGROUND)
        val away = reservation(
            flight(
                carrier = "UA", number = "50", departure = "2027-02-01T09:00", confirmation = "INBOXSECRET",
                from = "Chicago O'Hare (ORD)", to = "Denver (DEN)",
            ),
            "away",
        )
        val notMine = reservation(
            lodging(confirmation = "NOTMINESECRET").copy(
                type = ReservationType.EVENT,
                title = "Museum tickets",
                provider = null,
                start = null,
                end = null,
            ),
            "mine",
        ).copy(filing = Filing.NOT_MINE)
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            trips = listOf(portland, formula, someday, march),
            reservations = listOf(pastStay, going, stay, cancelled, background, away, notMine),
        )

        val pages = SheetPages.of(ledger, today, places)
        val summary = pages.first { it.title == "Trips" }.rows
        val blob = pages.flatMap { page -> page.rows.flatten() }.joinToString("\n")

        assertEquals(listOf("Trip", "Dates", "Checklist done", "Missing"), summary.first())
        assertEquals(
            listOf(
                "Portland",
                "21–29 Nov 2026",
                "4 of 6",
                "Getting back · nothing booked back home; Book the ferry",
            ),
            summary[1],
        )
        assertEquals("=1+1", summary[2][0])
        assertEquals(listOf("Denver · suggested", "1 Feb 2027"), summary[3].take(2))
        assertEquals(listOf("Someday", "no dates yet", "", ""), summary[4])
        assertTrue(summary.none { it[0] == "March" })
        assertEquals(
            listOf("Trips", "Portland", "=1+1", "Denver", "Someday", "Upcoming bookings"),
            pages.map { it.title },
        )

        assertEquals(
            listOf(
                listOf("Item", "Status", "Detail"),
                listOf("Getting there", "done", "WN 3581 ORD→PDX 21 Nov 2026 08:00"),
                listOf("Getting back", "missing", "nothing booked back home"),
                listOf("A bed every night", "done", "Marriott 21–29 Nov 2026"),
                listOf("Connections", "done", "each leg starts in the city or region the last one ended in"),
                listOf("Getting around", "not needed", "walking"),
                listOf("Book the ferry", "missing", ""),
                listOf(""),
                listOf("Booking", "When"),
                listOf("WN 3581 ORD→PDX", "21 Nov 2026 08:00"),
                listOf("Marriott", "21–29 Nov 2026"),
            ),
            pages.single { it.title == "Portland" }.rows,
        )
        assertEquals(
            listOf(
                listOf("Item", "Status", "Detail"),
                listOf("Add dates or a booking to start the checklist."),
                listOf(""),
                listOf("Booking", "When"),
                listOf("Nothing booked yet."),
            ),
            pages.single { it.title == "Someday" }.rows,
        )
        assertTrue(pages.single { it.title == "Denver" }.rows.any { it == listOf("UA 50 ORD→DEN", "1 Feb 2027 09:00") })

        assertEquals(
            listOf(
                listOf("Booking", "When", "Trip"),
                listOf("WN 3581 ORD→PDX", "21 Nov 2026 08:00", "Portland"),
                listOf("Marriott", "21–29 Nov 2026", "Portland"),
                listOf("Cafe", "20–21 Dec 2026", ""),
                listOf("UA 50 ORD→DEN", "1 Feb 2027 09:00", "Denver"),
            ),
            pages.single { it.title == "Upcoming bookings" }.rows,
        )

        assertTrue(blob.contains("=1+1"))
        assertTrue(pages.flatMap { it.rows.flatten() }.none { it.startsWith("'") })
        listOf(
            "FLIGHTSECRET", "STAYSECRET", "CANCELSECRET", "PASTSECRET", "BACKSECRET", "INBOXSECRET", "NOTMINESECRET",
            "reservation_", "trip_", "@", "item_secret", "GETTING_", "NOT_NEEDED", "CANCELLED", "FILED", "INBOX",
        ).forEach { secret -> assertFalse(blob.contains(secret), secret) }
    }

    @Test
    fun `the bookings tab names what a booking falls during, marks held ones and omits what is over`() {
        val portland = trip(name = "2026-11 Portland", start = "2026-11-21", end = "2026-11-29")
        val going = filed(
            portland,
            flight(carrier = "WN", number = "1", departure = "2026-11-21T08:00", confirmation = "A",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "out",
        )
        val back = filed(
            portland,
            flight(carrier = "WN", number = "2", departure = "2026-11-29T08:00", confirmation = "B",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "back",
        )
        val dinner = reservation(
            lodging(provider = "Corner Bistro", confirmation = "D", checkIn = "2026-11-25", checkOut = "2026-11-26"),
            "dinner",
        ).copy(filing = Filing.BACKGROUND)
        val held = reservation(
            flight(carrier = "UA", number = "9", departure = "2027-03-01T09:00", confirmation = "H",
                status = BookingStatus.HELD, from = "Chicago O'Hare (ORD)", to = "Denver (DEN)"),
            "held",
        ).copy(filing = Filing.FILED, tripId = portland.id)
        val over = reservation(
            flight(carrier = "UA", number = "7", departure = "2026-09-01T09:00", confirmation = "O",
                from = "Chicago O'Hare (ORD)", to = "Denver (DEN)"),
            "over",
        )
        val undated = reservation(
            flight(number = "3", confirmation = "U", from = "Verona", to = "Trieste").copy(start = null),
            "undated",
        )
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            trips = listOf(portland),
            reservations = listOf(going, back, dinner, held, over, undated),
        )

        val rows = SheetPages.of(ledger, today, places).single { it.title == "Upcoming bookings" }.rows

        assertEquals(
            listOf(
                listOf("Booking", "When", "Trip"),
                listOf("WN 1 ORD→PDX", "21 Nov 2026 08:00", "Portland → Denver"),
                listOf("Corner Bistro", "25–26 Nov 2026", "during Portland → Denver"),
                listOf("WN 2 PDX→ORD", "29 Nov 2026 08:00", "Portland → Denver"),
                listOf("UA 9 ORD→DEN · held", "1 Mar 2027 09:00", "Portland → Denver"),
            ),
            rows.dropLast(1),
        )
        assertEquals(listOf("UA 3 Verona→Trieste", "no date", "not on a trip yet"), rows.last())
    }

    @Test
    fun `tab titles are unique, legal and at most 100 characters`() {
        val long = "N".repeat(180)
        val trips = listOf(
            trip(name = "???", start = "2026-11-01", end = "2026-11-02"),
            trip(name = "Trip", start = "2026-11-02", end = "2026-11-03"),
            trip(name = long, start = "2026-11-03", end = "2026-11-04"),
            trip(name = long, start = "2026-11-04", end = "2026-11-05"),
            trip(name = "Joe's trip: east", start = "2026-11-05", end = "2026-11-06"),
            trip(name = "NYC: Thanksgiving / family?", start = "2026-11-06", end = "2026-11-07"),
            trip(name = "Trips", start = "2026-11-07", end = "2026-11-08"),
            trip(name = "Upcoming bookings", start = "2026-11-08", end = "2026-11-09"),
            trip(name = "2026-11 Portland", start = "2026-11-09", end = "2026-11-10"),
            trip(name = "Portland", start = "2026-11-12", end = "2026-11-13"),
        )
        val pages = SheetPages.of(Ledger(trips = trips), today, PlaceDirectory(emptyList()))
        val titles = pages.map { it.title }
        val tripTitles = titles.drop(1).dropLast(1)

        assertEquals("Trips", titles.first())
        assertEquals("Upcoming bookings", titles.last())
        assertEquals(
            listOf(
                "Trip",
                "Trip (2)",
                "N".repeat(100),
                "N".repeat(96) + " (2)",
                "Joe's trip east",
                "NYC Thanksgiving family",
                "Trips (2)",
                "Upcoming bookings (2)",
                "Portland",
                "Portland (2)",
            ),
            tripTitles,
        )
        assertEquals(tripTitles, pages.first().rows.drop(1).map { it[0] })
        assertEquals(tripTitles.size, tripTitles.map { it.lowercase() }.toSet().size)
        assertTrue(tripTitles.all { it.length <= 100 && it.isNotBlank() })
        assertTrue(tripTitles.none { Regex("""[:\\/?*\[\]]""").containsMatchIn(it) })
        assertTrue(pages.drop(1).dropLast(1).all { it.rows.first() == listOf("Item", "Status", "Detail") })
        assertEquals(listOf("Booking", "When", "Trip"), pages.last().rows.first())
    }

    @Test
    fun `holiday drafts are left out of the sheet`() {
        val tokyo = trip(name = "Tokyo", start = "2027-03-02", end = "2027-03-09")
        val flying = reservation(
            flight(number = "100", departure = "2026-11-26T08:00", confirmation = "TG",
                from = "Chicago O'Hare (ORD)", to = "Seattle (SEA)"),
            "tg",
        )
        val pages = SheetPages.of(
            Ledger(trips = listOf(tokyo), reservations = listOf(flying)),
            LocalDate.parse("2026-11-02"),
            places,
        )
        val text = pages.flatMap { page -> page.rows.flatten() }.joinToString("\n")

        assertEquals(listOf("Trips", "Tokyo", "Upcoming bookings"), pages.map { it.title })
        listOf("Thanksgiving", "Christmas", "Lunar New Year", "Mid-Autumn").forEach { name ->
            assertFalse(text.contains(name), name)
        }
        assertEquals(
            listOf(
                listOf("Booking", "When", "Trip"),
                listOf("UA 100 ORD→SEA", "26 Nov 2026 08:00", "not on a trip yet"),
            ),
            pages.single { it.title == "Upcoming bookings" }.rows,
        )
    }

    private fun filed(trip: Trip, parsed: ParsedReservation, messageId: String) =
        reservation(parsed, messageId).copy(tripId = trip.id, filing = Filing.FILED)

    @Test
    fun `a trip's tab leaves out a booking you replaced`() {
        val portland = trip(name = "Portland", start = "2026-11-21", end = "2026-11-29")
        val older = filed(portland, flight(number = "1", departure = "2026-11-21T08:00"), "old")
        val newer = filed(portland, flight(number = "2", departure = "2026-11-21T12:00"), "new")
        val ledger = Actions.replace(
            Ledger(trips = listOf(portland), reservations = listOf(older, newer)),
            older.reservationId,
            newer.reservationId,
        )

        val rows = SheetPages.of(ledger, today, places).single { it.title == "Portland" }.rows

        assertEquals(listOf("UA 2 SFO→NRT"), rows.map { it.first() }.filter { it.startsWith("UA") })
    }
}
