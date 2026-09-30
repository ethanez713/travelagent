package extract

import ledger.BookingStatus
import ledger.NaturalKey
import ledger.ParseConfidence
import ledger.Precision
import ledger.ReservationType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class VendorRulesTest {

    @Test
    fun `an Amtrak receipt yields one row per leg`() {
        val legs = Fixtures.reservations("rail-amtrak-receipt.eml")
        assertEquals(2, legs.size)
        assertEquals(listOf("453", "195"), legs.map { it.serviceNumber })
        assertTrue(legs.all { it.type == ReservationType.RAIL })
    }

    @Test
    fun `an Amtrak leg carries its own departure, not the purchase date`() {
        val outbound = Fixtures.reservations("rail-amtrak-receipt.eml").first()
        assertEquals("2026-08-03T17:47", outbound.start!!.render())
        assertEquals("New York, NY - Moynihan Train Hall at Penn Sta.", outbound.fromName)
        assertEquals("Amtrak 453 New York, NY→Chicago, IL", outbound.title)
    }

    @Test
    fun `legs of one Amtrak booking share a reference and still key apart`() {
        val (out, back) = Fixtures.reservations("rail-amtrak-receipt.eml")
        assertEquals("K8RB79", out.confirmation)
        assertEquals(out.confirmation, back.confirmation)
        assertNotEquals(NaturalKey.of(out), NaturalKey.of(back))
    }

    @Test
    fun `a Southwest itinerary reads the column layout`() {
        val flight = Fixtures.reservations("flight-southwest-itinerary.eml").single()
        assertEquals(ReservationType.FLIGHT, flight.type)
        assertEquals("WN", flight.carrierCode)
        assertEquals("5286", flight.serviceNumber)
        assertEquals("TCYTGU", flight.confirmation)
        assertEquals("2026-08-23T10:55", flight.start!!.render())
        assertEquals("2026-08-23T12:25", flight.end!!.render())
        assertEquals("PDX", flight.fromName)
    }

    @Test
    fun `the travel date is the leg's, not the confirmation date`() {
        val flight = Fixtures.reservations("flight-southwest-itinerary.eml").single()
        assertEquals("2026-08-23", flight.start!!.date.toString(), "confirmation date was 08/01")
    }

    @Test
    fun `a cancelled Southwest reservation reads as cancelled`() {
        val flight = Fixtures.reservations("flight-southwest-cancelled.eml").single()
        assertEquals(BookingStatus.CANCELLED, flight.bookingStatus)
    }

    @Test
    fun `an Airbnb stay takes the two dates under the shared header`() {
        val stay = Fixtures.reservations("lodging-airbnb-stay.eml").single()
        assertEquals(ReservationType.LODGING, stay.type)
        assertEquals("2026-08-09", stay.start!!.render())
        assertEquals("2026-08-12", stay.end!!.render())
        assertEquals(Precision.DATE, stay.start!!.precision)
        assertEquals("CASA AZUL BEACH", stay.title)
    }

    @Test
    fun `a Vrbo stay reads its per-line labels`() {
        val stay = Fixtures.reservations("lodging-vrbo-stay.eml").single()
        assertEquals("2026-03-18", stay.start!!.render())
        assertEquals("2026-03-22", stay.end!!.render())
    }

    @Test
    fun `every vendor rule yields review, never confirmed`() {
        listOf(
            "rail-amtrak-receipt.eml", "flight-southwest-itinerary.eml",
            "lodging-airbnb-stay.eml", "lodging-vrbo-stay.eml",
        ).forEach { fixture ->
            Fixtures.reservations(fixture).forEach {
                assertEquals(
                    ParseConfidence.REVIEW, it.parseConfidence,
                    "$fixture: a reading of prose must not claim what markup earns",
                )
            }
        }
    }

    @Test
    fun `the layer is reported as L5`() {
        assertEquals("L5", Fixtures.extract("rail-amtrak-receipt.eml").layer)
    }

    @Test
    fun `vendor markup still wins over a vendor rule`() {
        assertEquals("L1", Fixtures.extract("united-flight-jsonld.eml").layer)
    }

    @Test
    fun `a rule does not claim another vendor's mail`() {
        assertTrue(Fixtures.extract("marketing-no-markup.eml").isEmpty)
    }
}

class MoreVendorRulesTest {

    @Test
    fun `a United receipt yields one row per leg with its own dates`() {
        val legs = Fixtures.reservations("flight-united-receipt.eml")
        assertEquals(2, legs.size)
        assertEquals(listOf("1157", "3625"), legs.map { it.serviceNumber })
        assertEquals("2026-07-03T16:13", legs[0].start!!.render())
        assertEquals("ORD", legs[0].fromName)
        assertEquals("DEN", legs[0].toName)
    }

    @Test
    fun `a United leg landing after midnight keeps its own arrival date`() {
        val connection = Fixtures.reservations("flight-united-receipt.eml")[1]
        assertEquals("2026-07-03T21:36", connection.start!!.render())
        assertEquals("2026-07-04T00:12", connection.end!!.render())
    }

    @Test
    fun `both United legs share the one confirmation and still key apart`() {
        val (first, second) = Fixtures.reservations("flight-united-receipt.eml")
        assertEquals("A3P3RL", first.confirmation)
        assertEquals(first.confirmation, second.confirmation)
        assertNotEquals(NaturalKey.of(first), NaturalKey.of(second))
    }

    @Test
    fun `a receipt with no reference in the body takes it from the subject`() {
        val legs = Fixtures.reservations("flight-united-receipt-body-less.eml")
        assertEquals(2, legs.size)
        assertTrue(legs.all { it.confirmation == "A3P3RL" },
            "a leg with no confirmation keys differently and becomes a second row for one booking")
    }

    @Test
    fun `a Capital One Travel booking yields both directions`() {
        val legs = Fixtures.reservations("flight-capitalone-travel.eml")
        assertEquals(2, legs.size)
        assertEquals(listOf("3603", "3604"), legs.map { it.serviceNumber })
        assertEquals("2026-03-05T17:40", legs[0].start!!.render())
        assertEquals("2026-03-08T08:40", legs[1].start!!.render())
    }

    @Test
    fun `a dotted meridiem is the same time as an undotted one`() {
        val outbound = Fixtures.reservations("flight-capitalone-travel.eml").first()
        assertEquals("2026-03-05T22:50", outbound.end!!.render(), "10:50 p.m., not 10:50 a.m.")
    }

    @Test
    fun `the airline's reference is taken, not the agency's`() {
        val legs = Fixtures.reservations("flight-capitalone-travel.eml")
        assertTrue(legs.all { it.confirmation == "U97678" },
            "the airline's own confirmation is what its own mail will also carry")
    }

    @Test
    fun `an agency booking keys the same as the airline's own mail would`() {
        val outbound = Fixtures.reservations("flight-capitalone-travel.eml").first()
        assertEquals(listOf("flight|U97678|UA|3603|2026-03-05"), NaturalKey.of(outbound))
    }

    @Test
    fun `a sender containing another vendor's domain is not that vendor`() {
        val doc = Fixtures.document("flight-capitalone-travel.eml")
        assertEquals("capitalonebooking.com", doc.senderDomain)
        assertTrue(extract.rules.CapitalOneTravelRule.claims(doc))
        assertFalse(extract.rules.BookingComRule.claims(doc),
            "capitalonebooking.com contains booking.com and is a different company")
    }

    @Test
    fun `a Booking dot com stay reads the labelled lines`() {
        val stay = Fixtures.reservations("lodging-bookingcom-stay.eml").single()
        assertEquals(ReservationType.LODGING, stay.type)
        assertEquals("2026-09-12", stay.start!!.render())
        assertEquals("2026-09-15", stay.end!!.render())
        assertEquals("Hotel Miravalle Centro", stay.title)
    }

    @Test
    fun `the reference is taken, not the PIN sitting beside it`() {
        val stay = Fixtures.reservations("lodging-bookingcom-stay.eml").single()
        assertEquals("5397894678", stay.confirmation, "PIN 1234 is on the next line")
    }

    @Test
    fun `a check-in is a date, not the reception window printed after it`() {
        val stay = Fixtures.reservations("lodging-bookingcom-stay.eml").single()
        assertEquals(ledger.Precision.DATE, stay.start!!.precision)
    }

    @Test
    fun `a cancellation keys onto the booking it cancels`() {
        val cancelled = Fixtures.reservations("lodging-bookingcom-cancelled.eml").single()
        assertEquals(BookingStatus.CANCELLED, cancelled.bookingStatus)
        assertEquals("5269935934", cancelled.confirmation)
        assertTrue(NaturalKey.of(cancelled).any { it.endsWith("5269935934") })
    }

    @Test
    fun `an IHG stay reads day-first dates under the Dates label`() {
        val stay = Fixtures.reservations("lodging-ihg-stay.eml").single()
        assertEquals(ReservationType.LODGING, stay.type)
        assertEquals("2026-04-13", stay.start!!.render())
        assertEquals("2026-04-17", stay.end!!.render())
        assertEquals("74863262", stay.confirmation)
    }

    @Test
    fun `Vrbo's other layout puts the value under the label`() {
        val stay = Fixtures.reservations("lodging-vrbo-labelled.eml").single()
        assertEquals("2026-07-09", stay.start!!.render())
        assertEquals("2026-07-19", stay.end!!.render())
        assertEquals("HA-A2QNNM", stay.confirmation)
    }

    @Test
    fun `a boarding notice with no date is dated by the message that carried it`() {
        val leg = Fixtures.reservations("rail-amtrak-boarding.eml").single()
        assertEquals(ReservationType.RAIL, leg.type)
        assertEquals("453", leg.serviceNumber)
        assertEquals("K8RB79", leg.confirmation)
        assertEquals("2026-08-03", leg.start!!.render())
        assertEquals(ledger.Precision.DATE, leg.start!!.precision, "the day is known, the time is not")
        assertEquals(ParseConfidence.REVIEW, leg.parseConfidence)
    }

    @Test
    fun `a receipt is preferred over a boarding notice when both could match`() {
        val legs = Fixtures.reservations("rail-amtrak-receipt.eml")
        assertEquals(2, legs.size, "the receipt states both legs; the notice would state one")
    }

    @Test
    fun `a cancelled Southwest itinerary has no carrier line and is still read`() {
        val flight = Fixtures.reservations("flight-southwest-cancelled.eml").single()
        assertEquals("1188", flight.serviceNumber)
        assertEquals(BookingStatus.CANCELLED, flight.bookingStatus)
    }

    @Test
    fun `an Avis confirmation reads the pick-up pair and its airport`() {
        val car = Fixtures.reservations("car-avis-confirmation.eml").single()
        assertEquals(ReservationType.CAR, car.type)
        assertEquals("2026-03-14T20:30", car.start!!.render())
        assertEquals("2026-03-15T20:00", car.end!!.render())
        assertEquals("37524666XL4", car.confirmation)
        assertEquals("DEN", car.fromName)
        assertEquals(ParseConfidence.REVIEW, car.parseConfidence)
    }

    @Test
    fun `an Avis one-way modification reads a different airport on each end`() {
        val car = Fixtures.reservations("car-avis-oneway.eml").single()
        assertEquals("2026-03-14T20:30", car.start!!.render())
        assertEquals("2026-03-15T20:00", car.end!!.render())
        assertEquals("DEN", car.fromName)
        assertEquals("EGE", car.toName)
    }

    @Test
    fun `an Expedia car confirmation takes its year from the message and the last airport code`() {
        val car = Fixtures.reservations("car-expedia-confirmation.eml").single()
        assertEquals(ReservationType.CAR, car.type)
        assertEquals("2026-09-06T12:00", car.start!!.render())
        assertEquals("2026-09-08T10:00", car.end!!.render())
        assertEquals("DEN", car.fromName)
        assertEquals("EGE", car.toName)
        assertEquals("68667349546258", car.confirmation)
    }
}
