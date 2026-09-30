package scan

import ledger.BookingStatus
import ledger.MessageOrigin
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.Reservation
import ledger.ReservationType
import ledger.TriageState
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The retirement rule lives in the scan wiring; these pin the predicate it turns on, which is
 * where the distinction between the scorer's opinion and your ruling actually sits.
 */
class StubRetirementTest {

    private fun origin(id: String) =
        MessageOrigin("me@x.test", id, Instant.parse("2026-01-01T00:00:00Z"))

    private fun stub(id: String, triage: TriageState = TriageState.UNTRIAGED) =
        Reservation.stub(origin(id), "Some subject").copy(triageState = triage)

    private fun parsed(id: String) = Reservation.of(
        ParsedReservation(
            type = ReservationType.FLIGHT,
            bookingStatus = BookingStatus.CONFIRMED,
            title = "UA 1",
            carrierCode = "UA",
            serviceNumber = "1",
            confirmation = "AAA111",
            start = ledger.WallTime.parse("2026-03-05T10:00"),
        ),
        origin(id),
    )

    @Test
    fun `an untriaged stub is the scorer's opinion and may be retired`() {
        assertTrue(stub("m1").isUnreviewedStub)
    }

    @Test
    fun `a stub you ruled on is your decision and is never retired`() {
        assertFalse(stub("m1", TriageState.REJECTED).isUnreviewedStub)
        assertFalse(stub("m1", TriageState.ACCEPTED).isUnreviewedStub)
    }

    @Test
    fun `a parsed reservation is never a stub, whatever its triage state`() {
        assertFalse(parsed("m1").isUnreviewedStub)
        assertEquals(ParseConfidence.CONFIRMED, parsed("m1").parsed.parseConfidence)
    }

    @Test
    fun `a stub keys off its message, so rescoring the same message replaces it`() {
        assertEquals(stub("m1").naturalKeys, stub("m1", TriageState.ACCEPTED).naturalKeys)
        assertEquals(listOf("message|me@x.test|m1"), stub("m1").naturalKeys)
    }
}
