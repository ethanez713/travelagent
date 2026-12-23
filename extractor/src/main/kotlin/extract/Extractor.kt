package extract

import extract.rules.VendorRules
import kotlinx.serialization.json.JsonObject
import ledger.ParsedReservation
import org.jsoup.nodes.Document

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
}

/**
 * L1 — schema.org markup the vendor already embedded, in either of the two forms Google's Gmail
 * markup programme accepts. Expect it to carry flights and to miss most hotels.
 */
object StructuredMarkup : ExtractionLayer {

    override val name = "L1"

    override fun extract(document: MimeDocument): List<ParsedReservation> =
        document.htmlDocuments
            .flatMap(::reservationNodes)
            .flatMap { SchemaOrg.toReservations(it, subjectCancels = document.subjectCancels) }
            .distinct()

    override fun claimedBy(document: MimeDocument) =
        "schema.org reservation markup".takeIf { hasReservationNodes(document) }

    /** A node declaring a reservation type exists, whether or not the mapper could use it. */
    fun hasReservationNodes(document: MimeDocument): Boolean =
        document.htmlDocuments.any { reservationNodes(it).isNotEmpty() || JsonLd.hasUnreadableReservation(it) }

    private fun reservationNodes(document: Document): List<JsonObject> =
        (JsonLd.blocksIn(document) + Microdata.itemsIn(document)).flatMap(SchemaOrg::reservationsIn)
}

/**
 * Layers run in order and the first one to read a dated booking wins, so a vendor's own markup
 * is never second-guessed by a heuristic written later.
 */
class ExtractorChain(private val layers: List<ExtractionLayer>) {

    /**
     * A failure recorded by an earlier layer is discarded once a later one succeeds: the
     * message was read, and which detector got there is not a defect. Failures survive only
     * when nothing read the message at all. A layer that throws is one that failed, so hostile
     * or broken input costs that layer's reading and never the message.
     */
    fun run(document: MimeDocument): Extraction {
        val failures = mutableListOf<ExtractionFailure>()
        var undated: Extraction? = null
        for (layer in layers) {
            val reservations = try {
                layer.extract(document).also { found ->
                    if (found.isEmpty()) layer.claimedBy(document)?.let { failures += ExtractionFailure(layer.name, it) }
                }
            } catch (failure: Exception) {
                failures += ExtractionFailure(layer.name, "threw ${failure::class.simpleName}")
                emptyList()
            } catch (failure: StackOverflowError) {
                failures += ExtractionFailure(layer.name, "threw StackOverflowError")
                emptyList()
            }
            if (reservations.any { it.start != null }) return Extraction(layer.name, reservations)
            if (undated == null && reservations.isNotEmpty()) undated = Extraction(layer.name, reservations)
        }
        return undated ?: Extraction(null, emptyList(), failures)
    }

    companion object {
        /** Layer names follow docs/SPEC.md "Extraction", which also says why L3 and L4 are absent. */
        fun standard() = ExtractorChain(listOf(StructuredMarkup, CalendarInvites, VendorRules))
    }
}
