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
            document.attachments.map { it.mimeType }.sorted(),
        )
        assertEquals(
            listOf("boardingpass.pdf", "pass.pkpass"),
            document.attachments.mapNotNull { it.filename }.sorted(),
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
}
