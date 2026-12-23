package cli

import extract.ExtractorChain
import extract.MimeDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ShapeLineTest {

    private fun mail(subject: String) = """
        From: Bookings <noreply@example-air.com>
        To: me@example.com
        Subject: $subject
        Date: Mon, 7 Sep 2026 10:00:00 +0000
        Content-Type: text/plain; charset=utf-8

        Card ending 4242, loyalty number 99887766. Thanks for flying.
    """.trimIndent().replace("\n", "\r\n").toByteArray()

    private fun shapeOf(subject: String): String {
        val document = MimeDocument.parse(mail(subject))
        return shapeLine(document, ExtractorChain.standard().run(document))
    }

    @Test
    fun `given a subject with a code and numbers when shaped then both are masked`() {
        assertEquals(
            "example-air.com  \"Your trip [code] is confirmed\"  no layer recognised it",
            shapeOf("Your trip QX7KPT2 is confirmed"),
        )
        assertEquals(
            "example-air.com  \"Booking [code] · receipt #, seat #A\"  no layer recognised it",
            shapeOf("Booking QXZKPT · receipt 1234823390, seat 12A"),
        )
    }

    @Test
    fun `given a European date in the subject when shaped then every digit run is masked`() {
        assertEquals(
            "example-air.com  \"Ihre Reise am #.#.# nach München\"  no layer recognised it",
            shapeOf("Ihre Reise am 07.09.2026 nach München"),
        )
    }

    @Test
    fun `given a message body when shaped then none of it is printed`() {
        assertFalse("Thanks" in shapeOf("Your trip"))
    }
}
