package ledger

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SuppressionTest {

    @Test
    fun `a residential portal is not a travel sender, a real vendor is`() {
        assertTrue(Suppression.isNonTravelSender("mail.welcomehome.com"))
        assertTrue(Suppression.isNonTravelSender("welcomehome.com"))
        assertFalse(Suppression.isNonTravelSender("united.com"))
        assertFalse(Suppression.isNonTravelSender(null))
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
