package extract

import ledger.ParsedReservation

object Fixtures {

    fun document(name: String): MimeDocument =
        MimeDocument.parse(bytes(name))

    fun bytes(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "no fixture $name" }
            .use { it.readBytes() }

    fun extract(name: String): Extraction = ExtractorChain.standard().run(document(name))

    fun reservations(name: String): List<ParsedReservation> = document(name).messages().flatMap { ExtractorChain.standard().run(it).reservations }

    /** A message as a mailbox holds it, for a shape too small to deserve a fixture file. */
    fun mail(
        body: String,
        from: String = "Someone <someone@example.com>",
        subject: String = "Hello",
        date: String = "Mon, 20 Jul 2026 14:00:00 +0000",
        type: String = "text/plain; charset=utf-8",
    ): MimeDocument = MimeDocument.parse(
        "From: $from\r\nSubject: $subject\r\nDate: $date\r\nMIME-Version: 1.0\r\nContent-Type: $type\r\n\r\n$body"
            .toByteArray(),
    )

    fun read(document: MimeDocument): List<ParsedReservation> = ExtractorChain.standard().run(document).reservations
}
