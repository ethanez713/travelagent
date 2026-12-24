package extract

import ledger.ReservationType
import kotlin.test.Test
import kotlin.test.assertEquals

class DeltaRuleTest {

    @Test
    fun `a Delta receipt takes the year and airport codes from its baggage table`() {
        val leg = Fixtures.reservations("flight-delta-receipt.eml").single()
        assertEquals(ReservationType.FLIGHT, leg.type)
        assertEquals("DL", leg.carrierCode)
        assertEquals("7461", leg.serviceNumber)
        assertEquals("2026-11-28T15:18", leg.start!!.render())
        assertEquals("2026-11-28T23:34", leg.end!!.render())
        assertEquals("PAE", leg.fromName)
        assertEquals("LGA", leg.toName)
        assertEquals("Q9F2SA", leg.confirmation)
    }

    @Test
    fun `without a baggage table the year follows the send date and the cities stand in for codes`() {
        val leg = Fixtures.reservations("flight-delta-receipt-no-baggage.eml").single()
        assertEquals("2027-01-04T23:55", leg.start!!.render())
        assertEquals("ATLANTA", leg.fromName)
        assertEquals("BOSTON", leg.toName)
    }

    @Test
    fun `a Delta arrival clock earlier than its departure lands the next day`() {
        val leg = Fixtures.reservations("flight-delta-receipt-no-baggage.eml").single()
        assertEquals("2027-01-05T02:40", leg.end!!.render())
    }
}
