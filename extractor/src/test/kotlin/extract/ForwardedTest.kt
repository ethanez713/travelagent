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
    fun `an attached message is read under its own sender, beside the note that carries it`() {
        val (note, forwarded) = document("forwarded-attached-amtrak.eml").messages()

        assertEquals("companion@example.com", note.from)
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
    fun `a reply that quotes an original message keeps its own sender`() {
        val reply = Fixtures.mail(
            from = "Amtrak <etickets@amtrak.com>",
            subject = "Re: my seat",
            body = "Your request is done.\n\n-----Original Message-----\nFrom: robin@example.com\nSubject: my seat\n",
        )
        assertEquals("etickets@amtrak.com", reply.from)
    }

    @Test
    fun `an Outlook forward uses the same marker and is unwrapped`() {
        val forward = Fixtures.mail(
            subject = "FW: Boarding Details",
            body = "See below.\n\n-----Original Message-----\nFrom: Amtrak <alerts@amtrak.com>\n" +
                "Sent: Monday, August 3, 2026 8:40 PM\nSubject: Boarding Details\n",
            date = "Thu, 06 Aug 2026 09:00:00 -0400",
        )
        assertEquals("alerts@amtrak.com", forward.from)
        assertEquals("2026-08-03T20:40-04:00", forward.sentAt.toString())
    }

    @Test
    fun `a Gmail forward is dated by the block, in the forwarder's own zone`() {
        val forward = Fixtures.mail(
            body = "---------- Forwarded message ---------\nFrom: Amtrak <alerts@amtrak.com>\n" +
                "Date: Mon, Aug 3, 2026 at 8:40\u202fPM\nSubject: Boarding Details\nTo: <robin@example.com>\n\n" +
                "Reservation # 4A2F1C for Train 453 to CHI",
            date = "Thu, 06 Aug 2026 09:00:00 -0400",
        )
        assertEquals("2026-08-03T20:40-04:00", forward.sentAt.toString())
        assertEquals("2026-08-03", Fixtures.read(forward).single().start!!.render())
    }

    @Test
    fun `an Apple Mail forward quotes every line, and the rule still reads it`() {
        val quoted = "Begin forwarded message:\n\n" + """
            From: Amtrak <etickets@amtrak.com>
            Subject: Amtrak: eTicket and Receipt
            Date: July 20, 2026 at 2:00:00 PM GMT

            Reservation Number - 4A2F1C
            TRAIN 453: New York, NY - Moynihan Train Hall to
            Chicago, IL - Union Station (One-Way) Depart 5:47 PM, Monday,
            August 3, 2026
        """.trimIndent().prependIndent("> ")
        val forward = Fixtures.mail(body = quoted)

        assertEquals("2026-07-20T14:00:00Z", forward.date.toString())
        val leg = Fixtures.read(forward).single()
        assertEquals("4A2F1C", leg.confirmation)
        assertEquals("Chicago, IL - Union Station", leg.toName)
    }

    @Test
    fun `every message attached to a forward is read`() {
        val part = "--b\r\nContent-Type: message/rfc822\r\n\r\nFrom: Amtrak <alerts@amtrak.com>\r\n" +
            "Date: Mon, 03 Aug 2026 14:00:00 -0400\r\nSubject: Boarding Details\r\n\r\n"
        val forward = Fixtures.mail(
            type = "multipart/mixed; boundary=b",
            body = part + "Reservation # 4A2F1C for Train 453 to CHI\r\n" +
                part + "Reservation # 4A2F1C for Train 195 to NYP\r\n--b--",
        )
        assertEquals(listOf("453", "195"), forward.messages().flatMap(Fixtures::read).map { it.serviceNumber })
    }

    @Test
    fun `a body of nothing but dashes is searched in linear time`() {
        val started = System.nanoTime()
        Fixtures.mail(body = "-".repeat(200_000))
        assertTrue(System.nanoTime() - started < 2_000_000_000)
    }
}
