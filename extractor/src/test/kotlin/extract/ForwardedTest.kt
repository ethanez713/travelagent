package extract

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Forwarding replaces the envelope sender with the forwarder, which breaks `Providers`,
 * `Ignored Senders` and the candidate scorer at once. These pin that the vendor survives it.
 */
class ForwardedTest {

    private fun document(name: String) = MimeDocument.parse(Fixtures.bytes(name))

    @Test
    fun `an attached message replaces the forward entirely`() {
        val forwarded = document("forwarded-attached-amtrak.eml")

        assertEquals("etickets@acn.amtrak.com", forwarded.from)
        assertEquals("acn.amtrak.com", forwarded.senderDomain)
        assertTrue(forwarded.subject!!.startsWith("Amtrak:"), forwarded.subject!!)
        assertTrue(forwarded.plainText().contains("TRAIN 453"))
    }

    @Test
    fun `an inline forward restores the original sender without losing the body`() {
        val forwarded = document("forwarded-inline-amtrak.eml")

        assertEquals("etickets@acn.amtrak.com", forwarded.from)
        assertEquals("acn.amtrak.com", forwarded.senderDomain)
        assertEquals("2026-07-20T14:00:00Z", forwarded.date.toString())
        assertTrue(forwarded.plainText().contains("TRAIN 453"))
    }

    @Test
    fun `a vendor rule reads a forward exactly as it reads the vendor's own mail`() {
        val direct = Fixtures.reservations("rail-amtrak-receipt.eml")
        val inline = Fixtures.reservations("forwarded-inline-amtrak.eml")
        val attached = Fixtures.reservations("forwarded-attached-amtrak.eml")

        assertEquals(direct.map { it.confirmation }.distinct(), listOf("K8RB79"))
        assertEquals(direct, attached, "an attached forward is the original message")
        assertEquals(direct.first().confirmation, inline.first().confirmation)
        assertEquals(direct.first().start, inline.first().start)
    }

    @Test
    fun `an Apple Mail forward is unwrapped by its Begin marker`() {
        val forwarded = document("forwarded-apple-amtrak.eml")
        assertEquals("etickets@acn.amtrak.com", forwarded.from)
        assertEquals("acn.amtrak.com", forwarded.senderDomain)
        assertEquals(
            listOf("K8RB79"),
            Fixtures.reservations("forwarded-apple-amtrak.eml").map { it.confirmation }.distinct(),
        )
    }

    @Test
    fun `ordinary mail quoting a From line is not treated as a forward`() {
        val direct = document("rail-amtrak-receipt.eml")
        assertEquals("etickets@acn.amtrak.com", direct.from)
        assertTrue(direct.embedded.isEmpty())
    }
}
