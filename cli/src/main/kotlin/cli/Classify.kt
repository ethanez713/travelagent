package cli

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import ledger.CandidateQuery
import ledger.CandidateScorer
import ledger.CandidateSignals
import java.io.File

/**
 * Scores a file of `{from, subject}` records against the shipped scorer, so a threshold is
 * tuned on the code that will run rather than on a reimplementation of it.
 */
object Classify {

    private val json = Json { ignoreUnknownKeys = true }
    private val senders = CandidateQuery.vendorDomains.toSet()

    fun run(path: File, showTop: Int) {
        val records = path.readLines().mapNotNull {
            runCatching { json.parseToJsonElement(it) as JsonObject }.getOrNull()
        }
        val scored = records.map { record ->
            val from = record["from"]?.jsonPrimitive?.content.orEmpty()
            val subject = record["subject"]?.jsonPrimitive?.content.orEmpty()
            val domain = Regex("""@([A-Za-z0-9._%-]+\.[A-Za-z]{2,})""").find(from)?.groupValues?.get(1)
            Triple(domain, subject, CandidateScorer.score(CandidateSignals(domain, subject), senders))
        }

        val histogram = scored.groupingBy { it.third.score }.eachCount().toSortedMap()
        println("${records.size} records scored on sender and subject only")
        println("  (body signals are absent here, so every score is a floor)\n")
        println("  score  messages  cumulative at or above")
        var atOrAbove = records.size
        var seen = 0
        histogram.forEach { (score, count) ->
            atOrAbove = records.size - seen
            println("  ${score.toString().padStart(5)}  ${count.toString().padStart(8)}  ${atOrAbove.toString().padStart(10)}")
            seen += count
        }
        val candidates = scored.filter { it.third.isCandidate }
        println("\n  threshold ${CandidateScorer.THRESHOLD}: ${candidates.size} candidates" +
            " = ${"%.1f".format(candidates.size / 52.0)} rows a week")

        println("\n  top candidates by score (sender only, subjects withheld):")
        candidates.sortedByDescending { it.third.score }.take(showTop).forEach { (domain, _, verdict) ->
            println("    ${verdict.score}  ${(domain ?: "?").padEnd(34)} ${verdict.reasons.joinToString(", ")}")
        }
    }
}
