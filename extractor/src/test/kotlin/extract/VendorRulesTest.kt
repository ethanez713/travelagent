package extract

import ledger.BookingStatus
import ledger.NaturalKey
import ledger.ParseConfidence
import ledger.Precision
import ledger.ReservationType
import java.time.LocalDateTime
import java.time.LocalTime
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
        val markup = Fixtures.document("united-flight-jsonld.eml")
        val both = markup.copy(textParts = Fixtures.document("flight-united-receipt.eml").textParts)
        assertTrue(extract.rules.UnitedRule.claims(both))
        assertEquals("L1", ExtractorChain.standard().run(both).layer)
    }

    @Test
    fun `a rule does not claim another vendor's mail`() {
        val receipt = Fixtures.document("rail-amtrak-receipt.eml")
        assertTrue(Fixtures.read(receipt.copy(from = "noreply@ifly.southwest.com")).isEmpty())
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
        val receipt = Fixtures.document("rail-amtrak-receipt.eml")
        val both = receipt.copy(textParts = receipt.textParts.map { "$it\nReservation # 4A2F1C for Train 453 to CHI" })
        assertEquals(2, Fixtures.read(both).size, "the receipt states both legs; the notice would state one")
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

    private fun amtrak(body: String, subject: String = "Boarding Details", date: String = "Mon, 03 Aug 2026 20:40:00 +0000") =
        Fixtures.mail(body, from = "alerts@amtrak.com", subject = subject, date = date)

    private val leg = "Reservation Number - 4A2F1C\nTRAIN 453: New York, NY to Chicago, IL (One-Way) " +
        "Depart 5:47 PM, Monday, August 3, 2026"

    @Test
    fun `an evening boarding notice is for that evening's train`() {
        val notice = amtrak("Reservation # 4A2F1C for Train 453 to CHI", date = "Tue, 04 Aug 2026 00:40:00 +0000")
        assertEquals("2026-08-03", Fixtures.read(notice).single().start!!.render())
    }

    @Test
    fun `a cancellation is one whichever word the subject uses`() {
        fun status(subject: String) = Fixtures.read(amtrak(leg, subject)).single().bookingStatus
        assertEquals(BookingStatus.CANCELLED, status("Amtrak: Cancellation confirmation"))
        assertEquals(BookingStatus.CANCELLED, status("Your trip was canceled"))
        assertEquals(BookingStatus.CONFIRMED, status("Your trip, with free cancellation"))
        assertEquals(BookingStatus.CONFIRMED, status("Your trip and our cancellation policy"))
    }

    @Test
    fun `a refund that repeats the itinerary does not confirm it again`() {
        assertTrue(Fixtures.read(amtrak(leg, "Amtrak: Refund Receipt")).isEmpty())
        assertEquals(BookingStatus.CANCELLED,
            Fixtures.read(amtrak(leg, "Amtrak: Cancelled, refund issued")).single().bookingStatus)
    }

    @Test
    fun `prose after a label is not a reference`() {
        val receipt = Fixtures.document("flight-united-receipt-body-less.eml")
        val chatty = receipt.copy(textParts = receipt.textParts.map { "Bring your confirmation please\n$it" })
        assertEquals(Fixtures.read(receipt).map { it.confirmation }, Fixtures.read(chatty).map { it.confirmation })
    }

    @Test
    fun `an overnight flight lands the next day`() {
        fun landing(name: String, vararg changes: Pair<String, String>): String {
            val document = Fixtures.document(name)
            val text = changes.fold(document.textParts.single()) { text, (old, new) ->
                assertTrue(old in text, "$old is not in $name")
                text.replace(old, new)
            }
            return Fixtures.read(document.copy(textParts = listOf(text))).first().end!!.render()
        }
        assertEquals("2026-08-24T07:25",
            landing("flight-southwest-itinerary.eml", "10:55 AM" to "11:55 PM", "12:25 PM" to "07:25 AM"))
        assertEquals("2026-03-06T05:05",
            landing("flight-capitalone-travel.eml", "10:50 p.m." to "5:05 a.m."))
    }

    @Test
    fun `an arrival clock behind the departure's is the same day when the zones explain it`() {
        fun arrival(departs: String, clock: String, from: String, to: String) =
            TextDates.arrival(LocalDateTime.parse(departs), LocalTime.parse(clock), from, to).toString()
        assertEquals("2026-08-03T09:55", arrival("2026-08-03T10:00", "09:55", "ATL", "BHM"))
        assertEquals("2026-08-03T10:00", arrival("2026-08-03T17:00", "10:00", "HND", "SFO"))
        assertEquals("2026-08-04T21:30", arrival("2026-08-03T22:00", "21:30", "JFK", "DEL"))
        assertEquals("2026-08-05T08:30", arrival("2026-08-03T22:30", "08:30", "LAX", "SYD"))
    }

    @Test
    fun `an Avis renter's first name is not the confirmation`() {
        val document = Fixtures.document("car-avis-confirmation.eml")
        val named = document.copy(subject = document.subject!!.replace("ROBIN", "MICHAEL"))
        assertEquals(Fixtures.read(document).single().confirmation, Fixtures.read(named).single().confirmation)
    }

    @Test
    fun `a company suffix in the footer is not a drop-off airport`() {
        fun dropOff(name: String, footer: String) = Fixtures.document(name).let { document ->
            Fixtures.read(document.copy(textParts = document.textParts.map { it + "x ".repeat(100) + footer })).single().toName
        }
        assertEquals("DEN", dropOff("car-avis-confirmation.eml", "Avis Rent A Car System, LLC"))
        assertEquals("EGE", dropOff("car-expedia-confirmation.eml", "Expedia, LLC"))
    }

    @Test
    fun `a carrier code with a digit in it is a carrier`() {
        val document = Fixtures.document("flight-capitalone-travel.eml")
        val jetblue = document.copy(textParts = document.textParts.map { it.replaceFirst("United - UA", "JetBlue - B6") })
        assertEquals(listOf("B6", "UA"), Fixtures.read(jetblue).map { it.carrierCode })
    }

    @Test
    fun `a stay is dated by the check-in line that has a date`() {
        val document = Fixtures.document("lodging-bookingcom-stay.eml")
        val early = document.copy(textParts = document.textParts.map { "Online check-in opens soon\n$it" })
        assertEquals("2026-09-12", Fixtures.read(early).single().start!!.render())
    }

    @Test
    fun `a rule reads the HTML when the plain-text part is a stub`() {
        val stay = Fixtures.document("lodging-bookingcom-stay.eml")
        val html = stay.textParts.single().lines().joinToString("") { "<p>${it.replace(": ", ":&#160;")}</p>" }
        val stub = stay.copy(htmlParts = listOf(html), textParts = listOf("View this email in a browser."))
        assertEquals(Fixtures.read(stay), Fixtures.read(stub))
    }

    @Test
    fun `a receipt whose legs no longer match is reported as a broken rule`() {
        val receipt = Fixtures.document("flight-united-receipt.eml")
        val changed = receipt.copy(textParts = receipt.textParts.map { it.replace("Flight 1 of 2", "Leg 1").replace("Flight 2 of 2", "Leg 2") })
        assertEquals(listOf("United"), ExtractorChain.standard().run(changed).failures.map { it.detector })
    }
}
