package ledger

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SuppressionTest {

    private fun dining(tripName: String?) =
        reservation(ParsedReservation(ReservationType.DINING, BookingStatus.CONFIRMED, "Dinner"))
            .copy(tripName = tripName)

    @Test
    fun `a residential portal is not a travel sender, a real vendor is`() {
        assertTrue(Suppression.isNonTravelSender("mail.welcomehome.com"))
        assertTrue(Suppression.isNonTravelSender("welcomehome.com"))
        assertFalse(Suppression.isNonTravelSender("united.com"))
        assertFalse(Suppression.isNonTravelSender(null))
    }

    @Test
    fun `unassigned local dining is noise, a trip dinner is not`() {
        assertTrue(Suppression.isNoise(dining(tripName = null)))
        assertFalse(Suppression.isNoise(dining(tripName = "2026-11 Tokyo")))
    }

    @Test
    fun `an unreadable travel stub is kept`() {
        val stub = Reservation.stub(
            origin("m1", "2026-09-01T00:00:00Z").copy(senderDomain = "avis.com"),
            subject = "Your Avis reservation",
        )
        assertFalse(Suppression.isNoise(stub))
    }

    @Test
    fun `the scorer rejects a non-travel sender that would otherwise clear the bar`() {
        val verdict = CandidateScorer.score(
            CandidateSignals(
                senderDomain = "mail.welcomehome.com",
                subject = "Your reservation",
                hasCalendarPart = true,
            ),
        )
        assertFalse(verdict.isCandidate)
    }
}
