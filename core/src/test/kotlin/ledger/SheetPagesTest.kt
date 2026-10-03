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
            settings = Settings(homePlaces = listOf("Chicago")),
            trips = listOf(portland, formula, someday, march),
            reservations = listOf(pastStay, going, stay, cancelled, background, away, notMine),
        )

        val pages = SheetPages.of(ledger, today, places)
        val summary = pages.first { it.title == "Trips" }.rows
        val blob = pages.flatMap { page -> page.rows.flatten() }.joinToString("\n")

        assertEquals(listOf("Trip", "Dates", "Done", "Missing"), summary.first())
        assertEquals(
            listOf(
                "Portland",
                "21–29 Nov 2026",
                "4 of 6",
                "Getting back · no leg arrives home; Book the ferry",
            ),
            summary[1],
        )
        assertEquals("=1+1", summary[2][0])
        assertEquals(listOf("Denver · suggested", "1 Feb 2027"), summary[3].take(2))
        assertEquals(listOf("Someday", "no dates yet", "", ""), summary[4])
        assertTrue(summary.none { it[0] == "March" })
        assertEquals(
            listOf("Trips", "Portland", "=1+1", "Denver", "Someday", "All bookings"),
            pages.map { it.title },
        )

        assertEquals(
            listOf(
                listOf("Item", "Status", "Detail"),
                listOf("Getting there", "done", "WN 8169 ORD→PDX 2026-11-21"),
                listOf("Getting back", "missing", "no leg arrives home"),
                listOf("A bed every night", "done", "Marriott 2026-11-21"),
                listOf("Connections", "done", "WN 8169 ORD→PDX 2026-11-21"),
                listOf("Getting around", "not needed", "not needed · walking"),
                listOf("Book the ferry", "missing", ""),
                listOf(""),
                listOf("Booking", "When", "Status"),
                listOf("WN 8169 ORD→PDX", "21 Nov 08:00", "confirmed"),
                listOf("Marriott", "21–29 Nov", "confirmed"),
                listOf("DL 1 ORD→SEA", "22 Nov 09:00", "cancelled"),
            ),
            pages.single { it.title == "Portland" }.rows,
        )
        assertEquals(
            listOf(
                listOf("Item", "Status", "Detail"),
                listOf("Add dates or a booking to start the checklist."),
                listOf(""),
                listOf("Booking", "When", "Status"),
                listOf("Nothing booked yet."),
            ),
            pages.single { it.title == "Someday" }.rows,
        )
        assertTrue(pages.single { it.title == "Denver" }.rows.any { it == listOf("UA 50 ORD→DEN", "1 Feb 09:00", "confirmed") })

        assertEquals(
            listOf(
                listOf("Booking", "When", "Trip", "Status"),
                listOf("Marriott", "1–4 Mar", "March", "confirmed"),
                listOf("WN 8169 ORD→PDX", "21 Nov 08:00", "Portland", "confirmed"),
                listOf("Marriott", "21–29 Nov", "Portland", "confirmed"),
                listOf("DL 1 ORD→SEA", "22 Nov 09:00", "Portland", "cancelled"),
                listOf("Cafe", "20–21 Dec", "also then", "confirmed"),
                listOf("UA 50 ORD→DEN", "1 Feb 09:00", "Denver", "confirmed"),
            ),
            pages.single { it.title == "All bookings" }.rows,
        )

        assertTrue(blob.contains("=1+1"))
        assertTrue(pages.flatMap { it.rows.flatten() }.none { it.startsWith("'") })
        listOf(
            "FLIGHTSECRET", "STAYSECRET", "CANCELSECRET", "PASTSECRET", "BACKSECRET", "INBOXSECRET", "NOTMINESECRET",
            "reservation_", "trip_", "@", "item_secret", "GETTING_", "NOT_NEEDED", "CANCELLED", "FILED", "INBOX",
        ).forEach { secret -> assertFalse(blob.contains(secret), secret) }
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
            trip(name = "All bookings", start = "2026-11-08", end = "2026-11-09"),
            trip(name = "2026-11 Portland", start = "2026-11-09", end = "2026-11-10"),
            trip(name = "Portland", start = "2026-11-12", end = "2026-11-13"),
        )
        val pages = SheetPages.of(Ledger(trips = trips), today, PlaceDirectory(emptyList()))
        val titles = pages.map { it.title }
        val tripTitles = titles.drop(1).dropLast(1)

        assertEquals("Trips", titles.first())
        assertEquals("All bookings", titles.last())
        assertEquals(
            listOf(
                "Trip",
                "Trip (2)",
                "N".repeat(100),
                "N".repeat(96) + " (2)",
                "Joe's trip east",
                "NYC Thanksgiving family",
                "Trips (2)",
                "All bookings (2)",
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
        assertEquals(listOf("Booking", "When", "Trip", "Status"), pages.last().rows.first())
    }

    private fun filed(trip: Trip, parsed: ParsedReservation, messageId: String) =
        reservation(parsed, messageId).copy(tripId = trip.id, filing = Filing.FILED)
}
