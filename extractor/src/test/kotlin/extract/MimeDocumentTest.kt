package extract

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MimeDocumentTest {

    @Test
    fun `headers are read off a multipart message`() {
        val document = Fixtures.document("united-flight-jsonld.eml")
        assertEquals("Your itinerary confirmation - ABC123", document.subject)
        assertEquals("no-reply@united.com", document.from)
        assertEquals("united.com", document.senderDomain)
        assertEquals("2026-09-01T17:04:11Z", document.date.toString())
    }

    @Test
    fun `both alternatives of a multipart message are kept`() {
        val document = Fixtures.document("united-flight-jsonld.eml")
        assertEquals(1, document.htmlParts.size)
        assertEquals(1, document.textParts.size)
    }

    @Test
    fun `markup counts only when it names a reservation, not any schema-org at all`() {
        assertTrue(Fixtures.document("united-flight-jsonld.eml").looksMarkedUp())
        assertFalse(Fixtures.document("marketing-no-markup.eml").looksMarkedUp())
    }

    @Test
    fun `attachments are collected with their media types`() {
        val document = Fixtures.document("flight-with-pdf-attachment.eml")
        assertEquals(
            listOf("application/pdf", "application/vnd.apple.pkpass"),
            document.attachmentTypes.sorted(),
        )
    }

    @Test
    fun `markup beside an attachment is still read`() {
        assertEquals("QQ7788", Fixtures.reservations("flight-with-pdf-attachment.eml").single().confirmation)
    }

    @Test
    fun `quoted-printable is decoded, so markup split across a soft break survives`() {
        val html = Fixtures.document("marriott-lodging-microdata.eml").htmlParts.single()
        assertTrue(html.contains("http://schema.org/LodgingBusiness"), html)
        assertTrue(html.contains("http://schema.org/ReservationConfirmed"), html)
    }

    @Test
    fun `HTML text decodes its entities and keeps its line breaks`() {
        val text = Fixtures.mail(
            type = "text/html; charset=utf-8",
            body = "<style>p{}</style><p>Confirmation:&#160;Caf&eacute;&nbsp;&#8217;</p><div>A&ndash;B &amp;lt;<br>C</div>",
        ).plainText()
        assertEquals(listOf("Confirmation: Café \u2019", "A-B &lt;", "C"), text.lines().filter { it.isNotBlank() })
    }

    @Test
    fun `an undeclared charset is read as UTF-8, or as windows-1252 when it is not that`() {
        assertEquals("Málaga", Fixtures.mail("Málaga", type = "text/plain").plainText())
        val latin = "Content-Type: text/plain\r\n\r\nMálaga".toByteArray(charset("windows-1252"))
        assertEquals("Málaga", MimeDocument.parse(latin).plainText())
    }

    @Test
    fun `only inline plain text is the body`() {
        val mail = Fixtures.mail(
            type = "multipart/mixed; boundary=b",
            body = "--b\r\nContent-Type: text/x-amp-html\r\n\r\n<amp></amp>\r\n" +
                "--b\r\nContent-Type: text/plain\r\nContent-Disposition: attachment; filename=terms.txt\r\n\r\nTerms\r\n" +
                "--b\r\nContent-Type: text/html\r\n\r\n<p>Body</p>\r\n--b--",
        )
        assertEquals("Body", mail.plainText().trim())
        assertEquals(listOf("text/plain"), mail.attachmentTypes)
    }

    @Test
    fun `a wall of angle brackets is read in linear time`() {
        val started = System.nanoTime()
        Fixtures.mail("<".repeat(100_000), type = "text/html").plainText()
        assertTrue(System.nanoTime() - started < 2_000_000_000)
    }
}
