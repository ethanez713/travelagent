package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CandidateScorerTest {

    private val knownSenders = setOf("amtrak.com", "united.com", "airbnb.com")

    private fun verdict(
        subject: String = "",
        body: String = "",
        domain: String? = null,
        markup: Boolean = false,
        calendar: Boolean = false,
        attachments: List<String> = emptyList(),
        parsed: Int = 0,
    ) = CandidateScorer.score(
        CandidateSignals(domain, subject, body, markup, calendar, attachments, parsed),
        knownSenders,
    )

    @Test
    fun `a message that already parsed is not a candidate for a stub row`() {
        val result = verdict(subject = "Your flight confirmation", domain = "united.com", parsed = 2)
        assertFalse(result.isCandidate)
        assertEquals(listOf("already parsed"), result.reasons)
    }

    @Test
    fun `markup that failed to parse is on its own nearly enough`() {
        assertTrue(verdict(markup = true, subject = "Your booking").isCandidate)
    }

    @Test
    fun `a known sender plus a booking subject clears the bar`() {
        assertTrue(verdict(subject = "Your eTicket", domain = "acn.amtrak.com").isCandidate)
    }

    @Test
    fun `a known sender alone does not, because a newsletter is not a booking`() {
        val newsletter = verdict(subject = "This week at United", domain = "enews.united.com")
        assertFalse(newsletter.isCandidate, newsletter.reasons.toString())
    }

    @Test
    fun `a sender subdomain counts as the sender, because vendors send through ESPs`() {
        val direct = verdict(subject = "hello", domain = "airbnb.com")
        val esp = verdict(subject = "hello", domain = "eg.airbnb.com")
        assertEquals(direct.score, esp.score)
    }

    @Test
    fun `marketing from a real airline is pushed back below the bar`() {
        val promo = verdict(
            subject = "Fare sale — save up to 40% on your next flight",
            domain = "united.com",
        )
        assertFalse(promo.isCandidate, promo.reasons.toString())
    }

    @Test
    fun `an obscure vendor with no sender match still clears on content alone`() {
        val obscure = verdict(
            subject = "Reservation confirmed - your room for 3 nights",
            body = "Confirmation number: 7A2B9C\nCheck-in 12 August - 15 August",
            domain = "tiny-guesthouse.example",
        )
        assertTrue(obscure.isCandidate, obscure.reasons.toString())
    }

    @Test
    fun `ordinary mail scores nothing`() {
        assertFalse(verdict(subject = "Your statement is ready", domain = "bank.example").isCandidate)
        assertFalse(verdict(subject = "Lunch tomorrow?").isCandidate)
    }

    @Test
    fun `a labelled reference counts and a bare code-shaped token does not`() {
        val labelled = verdict(subject = "Hello", body = "Booking reference: X7Q2LM")
        val bare = verdict(subject = "Hello", body = "Order X7Q2LM shipped")
        assertTrue(labelled.score > bare.score)
    }

    @Test
    fun `a label followed by prose is not a booking reference`() {
        val prose = verdict(subject = "Hello", body = "Confirmation: your order has shipped today")
        val real = verdict(subject = "Hello", body = "Confirmation: F6K3LV")
        assertTrue(real.score > prose.score,
            "an uppercase reference must not be matched case-insensitively into ordinary prose")
        assertEquals(0, prose.score, prose.reasons.toString())
    }

    @Test
    fun `a route needs three letters either side, not any hyphenated pair`() {
        assertTrue(verdict(subject = "Trip", body = "SFO → NRT").score >
            verdict(subject = "Trip", body = "co-op pre-order").score)
    }

    @Test
    fun `every verdict explains itself`() {
        val result = verdict(subject = "Your booking is confirmed", domain = "amtrak.com")
        assertTrue(result.reasons.isNotEmpty())
        assertTrue(result.reasons.all { it.startsWith("+") || it.startsWith("-") })
    }

    @Test
    fun `a calendar part alone is a candidate, since an invite is a booking by construction`() {
        assertTrue(verdict(calendar = true).isCandidate)
    }

    @Test
    fun `an airline's flight receipt is a candidate even when nothing in it parses`() {
        assertTrue(verdict(subject = "Your Flight Receipt - JANE DOE 28NOV26", domain = "t.united.com").isCandidate)
    }

    @Test
    fun `a receipt from a sender not known for travel is not a candidate on its subject alone`() {
        assertFalse(verdict(subject = "Your receipt from Blue Bottle", domain = "squareup.com").isCandidate)
    }

    @Test
    fun `every listed word counts, wherever it sits in the list`() {
        fun reasons(subject: String) = verdict(subject = subject).reasons
        assertEquals(listOf("+4 subject names a booking and a travel noun"), reasons("Your hotel booking"))
        assertEquals(listOf("+2 subject names a booking"), reasons("Time to check-in"))
        assertEquals(listOf("-3 subject reads as marketing"), reasons("Unsubscribe any time"))
        assertEquals(listOf("-3 subject reads as marketing"), reasons("Lisbon from only \$99"))
    }
}
