package extract

import ledger.ParsedReservation

object Fixtures {

    fun document(name: String): MimeDocument =
        MimeDocument.parse(bytes(name))

    fun bytes(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "no fixture $name" }
            .use { it.readBytes() }

    fun extract(name: String): Extraction = ExtractorChain.phase1().run(document(name))

    fun reservations(name: String): List<ParsedReservation> = extract(name).reservations
}
