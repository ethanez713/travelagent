package ledger

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class BookingTextTest {
    private fun text(parsed: ParsedReservation) = reservation(parsed).text(chicagoCities)

    @Test
    fun `a leg reads as its cities, its clock times, and the nights it takes`() {
        assertEquals(
            BookingText("Chicago to Lisbon", "ORD 17:20, LIS 07:05 +1", listOf("TP 218", "ABC123")),
            text(IBERIA.first()),
        )
        val untimed = ParsedReservation(
            type = ReservationType.FERRY,
            bookingStatus = BookingStatus.CONFIRMED,
            title = "Your ferry",
            provider = "Rio Ferries",
            start = WallTime.date(java.time.LocalDate.parse("2026-11-04")),
            toName = "Porto",
        )
        assertEquals(BookingText("Ferry to Porto", "time not in the mail", listOf("Rio Ferries")), text(untimed))
    }

    @Test
    fun `a stay reads as its name, city and nights, and when it ends`() {
        val stay = hotel("Miradouro", "Lisbon", "2026-11-03", "2026-11-07")
        assertEquals(BookingText("Miradouro", "Lisbon, 4 nights", listOf("to Sat 7", "Miradouro")), text(stay))
        val timed = stay.copy(confirmation = null, start = WallTime.dateTime(LocalDateTime.parse("2026-11-03T15:00")), end = null)
        assertEquals(BookingText("Miradouro", "Lisbon, in from 15:00, no check-out", emptyList()), text(timed))
    }

    @Test
    fun `a car reads as where it is collected and when it goes back`() {
        assertEquals(BookingText("Avis", "SEA 10:00, back Tue 24 10:00", listOf("CAR1")), text(car()))
    }

    @Test
    fun `open nights say what they sit between`() {
        val open = iberia().days().flatMap { it.rows }.filterIsInstance<DayRow.NoBed>().single()
        assertEquals("Ribeira Rooms out, flight Sun 11:15", open.between(chicagoCities))
    }

    @Test
    fun `a stay with no check-out does not say it ended`() {
        val view = tripView(
            Trip("Open"),
            flight(departure = "2026-11-05T08:00", from = "ORD", to = "PDX"),
            hotel("Fern", "Portland", "2026-11-05", "2026-11-06").copy(end = null),
            flight(number = "2", departure = "2026-11-08T08:00", from = "PDX", to = "ORD"),
        )
        val open = view.days().flatMap { it.rows }.filterIsInstance<DayRow.NoBed>().single()
        assertEquals("2 nights, 6 to 7 Nov, Fern has no check-out, flight Sun 08:00", open.between(chicagoCities))
    }
}
