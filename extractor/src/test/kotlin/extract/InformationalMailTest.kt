package extract

import extract.rules.AmtrakRule
import extract.rules.BookingComRule
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A detector that recognises its vendor's ordinary correspondence and reports a break for it is
 * a backstop nobody reads. These pin the difference between "carries no booking by design" and
 * "should have carried one and did not".
 */
class InformationalMailTest {

    private fun chain(fixture: String) = ExtractorChain.phase1().run(Fixtures.document(fixture))

    @Test
    fun `a refund quotes the reservation number and is not a broken rule`() {
        val document = Fixtures.document("rail-amtrak-refund.eml")
        assertTrue(AmtrakRule.claims(document), "the reference is there, so the rule does recognise it")
        assertTrue(AmtrakRule.isInformational(document))
        assertTrue(chain("rail-amtrak-refund.eml").failures.isEmpty())
    }

    @Test
    fun `a message from the host quotes the reference and states no stay`() {
        val document = Fixtures.document("lodging-bookingcom-host-message.eml")
        assertTrue(BookingComRule.isInformational(document))
        assertTrue(chain("lodging-bookingcom-host-message.eml").failures.isEmpty())
    }

    @Test
    fun `markup that declares no reservation type is not reservation markup`() {
        val document = Fixtures.document("markup-promotion-not-a-booking.eml")
        assertFalse(document.looksMarkedUp(),
            "EmailMessage and Organization are markup; neither is a booking")
        assertTrue(chain("markup-promotion-not-a-booking.eml").failures.isEmpty())
    }

    @Test
    fun `a real booking still reports a break when its format changes`() {
        val failures = chain("rail-amtrak-format-changed.eml").failures
        assertTrue(failures.any { it.detector == "Amtrak" }, "the backstop must still fire")
    }

    @Test
    fun `a genuine booking is unaffected by any of this`() {
        assertTrue(chain("rail-amtrak-receipt.eml").failures.isEmpty())
        assertTrue(Fixtures.reservations("rail-amtrak-receipt.eml").size == 2)
        assertTrue(Fixtures.document("united-flight-jsonld.eml").looksMarkedUp())
    }
}
