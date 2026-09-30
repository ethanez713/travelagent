package extract

import kotlinx.serialization.json.JsonObject
import ledger.ParsedReservation
import org.jsoup.Jsoup

interface ExtractionLayer {
    val name: String
    fun extract(document: MimeDocument): List<ParsedReservation>

    /**
     * Names the detector that recognised this message, if one did.
     *
     * The distinction this draws is the whole point: a layer that never recognised a message
     * found nothing because there was nothing to find, while a layer that recognised it and
     * then recovered nothing is **broken** — the vendor changed a template and the rule went
     * quietly blind. Only the second is a defect, and without this it is indistinguishable
     * from the first.
     */
    fun claimedBy(document: MimeDocument): String? = null
}

/** A detector recognised a message and recovered nothing from it. */
data class ExtractionFailure(val layer: String, val detector: String)

data class Extraction(
    val layer: String?,
    val reservations: List<ParsedReservation>,
    /** Detectors that recognised the message and recovered nothing. Empty on success. */
    val failures: List<ExtractionFailure> = emptyList(),
) {
    val isEmpty get() = reservations.isEmpty()

    companion object {
        val nothing = Extraction(null, emptyList())
    }
}

/**
 * L1 — schema.org markup the vendor already embedded, in either of the two forms Google's Gmail
 * markup programme accepts. Expect it to carry flights and to miss most hotels (SPEC.md S3).
 */
object StructuredMarkup : ExtractionLayer {

    override val name = "L1"

    override fun extract(document: MimeDocument): List<ParsedReservation> =
        document.htmlParts
            .flatMap { html -> reservationNodes(Jsoup.parse(html)) }
            .flatMap(SchemaOrg::toReservations)
            .distinct()

    override fun claimedBy(document: MimeDocument) =
        "schema.org reservation markup".takeIf { hasReservationNodes(document) }

    /** A node declaring a reservation type exists, whether or not the mapper could use it. */
    fun hasReservationNodes(document: MimeDocument): Boolean =
        document.htmlParts.any { html -> reservationNodes(Jsoup.parse(html)).isNotEmpty() }

    private fun reservationNodes(document: org.jsoup.nodes.Document): List<JsonObject> =
        JsonLd.blocksIn(document).flatMap(SchemaOrg::reservationsIn) +
            Microdata.itemsIn(document).filter(SchemaOrg::isReservation)
}

/**
 * Layers run in order and the first one to produce anything wins, so a vendor's own markup is
 * never second-guessed by a heuristic written later (SPEC.md §06 `ingest`).
 */
class ExtractorChain(private val layers: List<ExtractionLayer>) {

    /**
     * A failure recorded by an earlier layer is discarded once a later one succeeds: the
     * message was read, and which detector got there is not a defect. Failures survive only
     * when nothing read the message at all.
     */
    fun run(document: MimeDocument): Extraction {
        val failures = mutableListOf<ExtractionFailure>()
        for (layer in layers) {
            val claimed = layer.claimedBy(document)
            val reservations = layer.extract(document)
            if (reservations.isNotEmpty()) return Extraction(layer.name, reservations)
            if (claimed != null) failures += ExtractionFailure(layer.name, claimed)
        }
        return Extraction(null, emptyList(), failures)
    }

    companion object {
        /** L1 markup, then L2 invites, then L5 vendor rules. L3 joins when barcodes land. */
        fun phase1() = ExtractorChain(
            listOf(StructuredMarkup, CalendarInvites, extract.rules.VendorRules),
        )
    }
}
