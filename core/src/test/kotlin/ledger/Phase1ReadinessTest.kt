package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Phase1ReadinessTest {

    private val tokyo = trip()

    private fun evaluate(vararg parsed: ParsedReservation): TripReadiness {
        val attached = TripAttachment.attach(parsed.map { reservation(it) }, listOf(tokyo))
        return Phase1Readiness.evaluate(tokyo, attached)
    }

    private fun TripReadiness.state(requirement: Requirement) =
        checks.single { it.requirement == requirement }.state

    @Test
    fun `travel at both ends satisfies both checks`() {
        val readiness = evaluate(
            flight(number = "881", departure = "2026-11-03T11:20"),
            flight(number = "882", departure = "2026-11-14T17:00", confirmation = "ABC123"),
        )
        assertEquals(RequirementState.SATISFIED, readiness.state(Requirement.OUTBOUND_TRAVEL))
        assertEquals(RequirementState.SATISFIED, readiness.state(Requirement.RETURN_TRAVEL))
    }

    @Test
    fun `an outbound flight alone leaves the return missing`() {
        val readiness = evaluate(flight(departure = "2026-11-03T11:20"))
        assertEquals(RequirementState.SATISFIED, readiness.state(Requirement.OUTBOUND_TRAVEL))
        assertEquals(RequirementState.MISSING, readiness.state(Requirement.RETURN_TRAVEL))
    }

    @Test
    fun `a cancelled flight does not satisfy the check it used to`() {
        val readiness = evaluate(flight(departure = "2026-11-03T11:20", status = BookingStatus.CANCELLED))
        assertEquals(RequirementState.MISSING, readiness.state(Requirement.OUTBOUND_TRAVEL))
    }

    @Test
    fun `a hotel is not travel and satisfies neither check`() {
        val readiness = evaluate(lodging(checkIn = "2026-11-03", checkOut = "2026-11-14"))
        assertEquals(RequirementState.MISSING, readiness.state(Requirement.OUTBOUND_TRAVEL))
        assertEquals(RequirementState.MISSING, readiness.state(Requirement.RETURN_TRAVEL))
    }

    @Test
    fun `rail counts as travel`() {
        val train = ParsedReservation(
            type = ReservationType.RAIL,
            bookingStatus = BookingStatus.CONFIRMED,
            title = "Nozomi 21",
            provider = "JR Central",
            confirmation = "JR-1",
            start = WallTime.parse("2026-11-03T09:00"),
        )
        assertEquals(RequirementState.SATISFIED, evaluate(train).state(Requirement.OUTBOUND_TRAVEL))
    }

    @Test
    fun `the travel_handled override rules both checks not applicable`() {
        val handled = trip(travelHandled = true)
        val readiness = Phase1Readiness.evaluate(handled, emptyList())
        assertTrue(readiness.checks.all { it.state == RequirementState.NOT_APPLICABLE })
    }

    @Test
    fun `a trip with no dates is unknown, never missing`() {
        val undated = trip(start = null, end = null)
        val readiness = Phase1Readiness.evaluate(undated, emptyList())
        assertTrue(readiness.checks.all { it.state == RequirementState.UNKNOWN })
    }

    @Test
    fun `a missing check names the window it looked in, so the output is checkable`() {
        val readiness = evaluate()
        val outbound = readiness.checks.single { it.requirement == Requirement.OUTBOUND_TRAVEL }
        assertTrue(outbound.note.contains("2026-11-02..2026-11-04"), outbound.note)
    }

    @Test
    fun `readiness reports cancelled reservations separately rather than hiding them`() {
        val readiness = evaluate(flight(departure = "2026-11-03T11:20", status = BookingStatus.CANCELLED))
        assertEquals(1, readiness.cancelled.size)
    }
}
