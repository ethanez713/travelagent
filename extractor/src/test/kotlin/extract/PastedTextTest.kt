package extract

import ledger.Cities
import ledger.PlaceDirectory
import ledger.ReservationType
import ledger.Settings
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PastedTextTest {

    private val cities = Cities.of(Settings(homePlaces = listOf("ORD", "Chicago")), PlaceDirectory.airports)
    private val reader = PastedText(LocalDate.of(2026, 12, 28), cities)

    private fun one(text: String) = reader.read(text.trimIndent()).single().parsed

    @Test
    fun `a hotel by its labels, its check-out counted from the nights`() {
        val pasted = reader.read(
            """
            Reservation confirmed. Thank you for choosing Larimer House.
            Confirmation number: LH-20391
            Arrival: Friday, January 15, 2027 after 4:00 PM
            Length of stay: 3 nights, 1 room, 2 guests
            1555 Example Street, Denver, CO 80202
            Rate: $149.00 per night plus tax
            """.trimIndent(),
        ).single()
        with(pasted.parsed) {
            assertEquals(ReservationType.LODGING, type)
            assertEquals("Larimer House", title)
            assertEquals("LH-20391", confirmation)
            assertEquals("2027-01-15T16:00", start?.render())
            assertEquals("2027-01-18", end?.render())
            assertEquals("Larimer House, Denver", fromName)
        }
        assertContains(pasted.quotes, "LH-20391")
        assertContains(pasted.quotes, "Friday, January 15, 2027")
    }

    @Test
    fun `a stay with labelled days and times`() {
        val stay = one(
            """
            Hotel: Fern & Alder Inn
            Check-in: 12 Feb 2027 from 15:00
            Check-out: 14 Feb 2027 until 11:00
            Booking reference FA20391
            Seattle, WA
            """,
        )
        assertEquals("Fern & Alder Inn", stay.title)
        assertEquals("2027-02-12T15:00" to "2027-02-14T11:00", stay.start?.render() to stay.end?.render())
        assertEquals("FA20391", stay.confirmation)
    }

    @Test
    fun `a name on a line of its own is a name, a heading is not`() {
        val stay = one("Your Hotel Reservation\nBeale Street Lodge\nArrival: January 15, 2027\nDeparture: January 17, 2027\nMemphis, TN")
        assertEquals("Beale Street Lodge" to "Beale Street Lodge, Memphis", stay.title to stay.fromName)
    }

    @Test
    fun `a flight, landing the day its clock says`() {
        val leg = one(
            """
            Your flight is confirmed. Confirmation code: K7Q2ZD
            Flight TP 8218, Saturday, March 13, 2027
            Departs ORD 5:20 PM
            Arrives LIS 7:05 AM
            """,
        )
        assertEquals("TP" to "8218", leg.carrierCode to leg.serviceNumber)
        assertEquals("ORD" to "LIS", leg.fromName to leg.toName)
        assertEquals("2027-03-13T17:20" to "2027-03-14T07:05", leg.start?.render() to leg.end?.render())
        assertEquals("K7Q2ZD", leg.confirmation)
    }

    @Test
    fun `each flight number is its own booking under the one code`() {
        val legs = reader.read(
            """
            Airline confirmation: W2JH6C
            Flight UA 8650 Sat, Jun 5, 2027
            ORD 8:30 AM - MSY 11:00 AM
            Flight UA 8651 Fri, Jun 11, 2027
            MEM 6:10 PM - ORD 7:55 PM
            """.trimIndent(),
        ).map { it.parsed }
        assertEquals(listOf("8650", "8651"), legs.map { it.serviceNumber })
        assertEquals(listOf("ORD" to "MSY", "MEM" to "ORD"), legs.map { it.fromName to it.toName })
        assertEquals(listOf("W2JH6C", "W2JH6C"), legs.map { it.confirmation })
        assertEquals(listOf("2027-06-05T08:30", "2027-06-11T18:10"), legs.map { it.start?.render() })
    }

    @Test
    fun `a rental car, picked up and dropped off`() {
        val car = one(
            """
            Your car rental with Avis is confirmed
            Confirmation number 18273645US2
            Pick-up: Fri, Feb 12, 2027 10:00 AM, SEA
            Drop-off: Tue, Feb 16, 2027 6:00 PM, PDX
            """,
        )
        assertEquals(ReservationType.CAR, car.type)
        assertEquals("SEA" to "PDX", car.fromName to car.toName)
        assertEquals("2027-02-12T10:00" to "2027-02-16T18:00", car.start?.render() to car.end?.render())
    }

    @Test
    fun `a train between two cities`() {
        val train = one("Train 8125 from Lisbon to Porto\nDeparts Thu 18 Mar 2027 10:09\nArrives 12:55\nBooking code 9XK4TQ")
        assertEquals(ReservationType.RAIL, train.type)
        assertEquals("Lisbon" to "Porto", train.fromName to train.toName)
        assertEquals("2027-03-18T10:09" to "2027-03-18T12:55", train.start?.render() to train.end?.render())
    }

    @Test
    fun `a date with no year is the next one, on its weekday`() {
        val stay = one("Hotel: Pecan Street Hotel\nCheck-in Fri, Jan 15\nCheck-out Sun, Jan 17")
        assertEquals("2027-01-15" to "2027-01-17", stay.start?.render() to stay.end?.render())
    }

    @Test
    fun `what the text does not say is left out`() {
        val stay = one("Your room at the hotel is booked.\nConfirmation number: 55810\nArrival: January 15, 2027")
        assertNull(stay.end)
        assertNull(stay.fromName)
        assertEquals("", stay.title)
    }

    @Test
    fun `a vendor's own rule still reads its text without the sender`() {
        val stay = one(
            """
            Booking.com
            Your booking in Porto is confirmed
            Confirmation: 5550123456
            Ribeira Rooms is expecting you on March 18
            Check-in Thursday, March 18, 2027 (from 2:00 PM)
            Check-out Sunday, March 21, 2027 (until 11:00 AM)
            """,
        )
        assertEquals("Booking.com", stay.provider)
        assertEquals("Ribeira Rooms", stay.title)
        assertEquals("2027-03-18" to "2027-03-21", stay.start?.render() to stay.end?.render())
    }

    @Test
    fun `text that is no booking reads as nothing`() {
        for (text in listOf("", "Lunch tomorrow?", "Hotel prices are up 4% this year, says a report from January 5, 2026")) {
            assertTrue(reader.read(text).isEmpty(), text)
        }
    }
}
