package extract

import ledger.BookingStatus
import ledger.NaturalKey
import ledger.ParseConfidence
import ledger.Precision
import ledger.ReservationType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StructuredMarkupTest {

    @Test
    fun `a two-leg itinerary yields one reservation per leg`() {
        val legs = Fixtures.reservations("united-flight-jsonld.eml")
        assertEquals(2, legs.size)
        assertEquals(listOf("881", "882"), legs.map { it.serviceNumber })
    }

    @Test
    fun `a flight carries carrier, route, wall times and traveller`() {
        val outbound = Fixtures.reservations("united-flight-jsonld.eml").first()
        assertEquals(ReservationType.FLIGHT, outbound.type)
        assertEquals("UA", outbound.carrierCode)
        assertEquals("ABC123", outbound.confirmation)
        assertEquals("San Francisco (SFO)", outbound.fromName)
        assertEquals("Tokyo Narita (NRT)", outbound.toName)
        assertEquals("UA 881 SFO→NRT", outbound.title)
        assertEquals(listOf("Jane Doe"), outbound.travelers)
        assertEquals(ParseConfidence.CONFIRMED, outbound.parseConfidence)
    }

    @Test
    fun `a car rental is named for the company and placed where the car is collected`() {
        val car = Fixtures.reservations("car-jsonld-rental.eml").single()
        assertEquals(ReservationType.CAR, car.type)
        assertEquals("Peak Rentals", car.provider)
        assertEquals("Peak Rentals", car.title)
        assertEquals("Denver International Airport", car.fromName)
        assertEquals("Denver International Airport", car.toName)
        assertEquals("2027-01-27T13:00", car.start!!.render())
    }

    @Test
    fun `an offset timestamp keeps the vendor's wall time and claims no zone`() {
        val outbound = Fixtures.reservations("united-flight-jsonld.eml").first()
        assertEquals("2026-11-03T11:20", outbound.start!!.render())
        assertNull(outbound.start!!.timezone)
        assertEquals("2026-11-04T15:35", outbound.end!!.render())
    }

    @Test
    fun `a cancellation notice reads as cancelled and keys onto the flight it cancels`() {
        val outbound = Fixtures.reservations("united-flight-jsonld.eml").first()
        val cancellation = Fixtures.reservations("united-flight-cancelled.eml").single()

        assertEquals(BookingStatus.CANCELLED, cancellation.bookingStatus)
        assertEquals(NaturalKey.of(outbound), NaturalKey.of(cancellation))
    }

    @Test
    fun `a carrier prefix inside flightNumber is stripped, so UA881 and 881 are one flight`() {
        val cancellation = Fixtures.reservations("united-flight-cancelled.eml").single()
        assertEquals("881", cancellation.serviceNumber)
    }

    @Test
    fun `microdata yields the same shape as JSON-LD`() {
        val stay = Fixtures.reservations("marriott-lodging-microdata.eml").single()
        assertEquals(ReservationType.LODGING, stay.type)
        assertEquals(BookingStatus.CONFIRMED, stay.bookingStatus)
        assertEquals("H99XY", stay.confirmation)
        assertEquals("Tokyo Marriott Hotel", stay.provider)
        assertEquals("Tokyo Marriott Hotel, Tokyo", stay.fromName)
        assertEquals(listOf("Jane Doe"), stay.travelers)
    }

    @Test
    fun `a date-only check-in stays a date rather than becoming midnight`() {
        val stay = Fixtures.reservations("marriott-lodging-microdata.eml").single()
        assertEquals(Precision.DATE, stay.start!!.precision)
        assertEquals("2026-11-04", stay.start!!.render())
        assertEquals("2026-11-09", stay.end!!.render())
    }

    @Test
    fun `a train reservation reads as rail`() {
        val train = Fixtures.reservations("jr-train-jsonld.eml").single()
        assertEquals(ReservationType.RAIL, train.type)
        assertEquals("21", train.serviceNumber)
        assertEquals("JR Central", train.provider)
        assertEquals("Nozomi 21 Tokyo→Kyoto", train.title)
        assertEquals("Tokyo", train.fromName)
        assertEquals("Kyoto", train.toName)
        assertTrue(train.type.isTravel)
    }

    @Test
    fun `a reservation nested in an @graph wrapper is found`() {
        val flight = Fixtures.reservations("graph-wrapped-flight.eml").single()
        assertEquals("ZZ9", flight.confirmation)
        assertEquals("NH", flight.carrierCode)
        assertEquals("106", flight.serviceNumber)
        assertEquals("HND", flight.fromName)
    }

    @Test
    fun `a broken script block does not cost the good one in the same message`() {
        val rental = Fixtures.reservations("broken-jsonld-plus-good.eml").single()
        assertEquals(ReservationType.CAR, rental.type)
        assertEquals("R-4412", rental.confirmation)
        assertEquals("Hertz", rental.provider)
        assertEquals("Hertz", rental.title, "a round trip to one place is not a route")
    }

    @Test
    fun `a property stated twice still yields its value`() {
        val flight = Fixtures.reservations("flight-repeated-itemprop.eml").single()
        assertEquals("F6K3LV", flight.confirmation)
        assertEquals(ParseConfidence.CONFIRMED, flight.parseConfidence)
    }

    @Test
    fun `a repeated confirmation keeps the flight key, not the placeless fallback`() {
        val flight = Fixtures.reservations("flight-repeated-itemprop.eml").single()
        assertEquals(listOf("flight|F6K3LV|UA|3603|2026-03-05"), NaturalKey.of(flight))
    }

    @Test
    fun `marketing mail with travel words but no markup yields nothing`() {
        val extraction = Fixtures.extract("marketing-no-markup.eml")
        assertTrue(extraction.isEmpty)
        assertNull(extraction.layer)
    }

    @Test
    fun `an extraction reports which layer produced it`() {
        assertEquals("L1", Fixtures.extract("united-flight-jsonld.eml").layer)
    }
}
