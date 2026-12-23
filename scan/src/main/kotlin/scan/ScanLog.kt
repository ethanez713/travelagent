package scan

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant

/**
 * One wide event per message, appended as JSONL.
 *
 * This is the population that ranks which L5 rules to write next: senders whose mail is
 * repeatedly travel and repeatedly not fully parsed. `Ignored Senders` cannot answer that
 * question — a suppressed sender stops reaching the funnel, so its count freezes.
 *
 * It records shape, never content: a sender domain, counts, enum values. No subjects, no
 * confirmation codes, no addresses.
 */
@Serializable
data class ScanEvent(
    val at: String,
    /** Gmail message ids are unique only within a mailbox, so an id alone cannot be looked up. */
    val account: String? = null,
    val messageId: String,
    val senderDomain: String?,
    val outcome: String,
    val layer: String? = null,
    val reservations: Int = 0,
    val types: List<String> = emptyList(),
    val confidence: List<String> = emptyList(),
    val htmlParts: Int = 0,
    val attachments: Int = 0,
    /**
     * A boarding pass is travel no layer reads; a bare PDF receipt is usually not travel at
     * all and is evidence the candidate query is too broad.
     */
    val attachmentTypes: List<String> = emptyList(),
    /** What the candidate scorer made of it, so a threshold is tuned from the log. */
    val candidateScore: Int = 0,
    /** Which signals fired, so a threshold is tuned from evidence rather than from guesses. */
    val candidateReasons: List<String> = emptyList(),
    /** Detectors that recognised this message and read nothing from it. */
    val brokenDetectors: List<String> = emptyList(),
    val error: String? = null,
) {
    companion object {
        const val PARSED = "parsed"
        const val UNREADABLE = "unreadable"
        const val FAILED = "failed"

        fun now(account: String, messageId: String, senderDomain: String?, outcome: String) =
            ScanEvent(Instant.now().toString(), account, messageId, senderDomain, outcome)
    }
}

class ScanLog(private val path: Path, private val maxBytes: Long = 5L * 1024 * 1024) {

    private val json = Json { encodeDefaults = false; explicitNulls = false }

    fun record(event: ScanEvent) {
        rotateIfLarge()
        PrivateFiles.append(path, json.encodeToString(ScanEvent.serializer(), event) + "\n")
    }

    private fun rotateIfLarge() {
        if (Files.exists(path) && Files.size(path) > maxBytes) {
            Files.move(path, path.resolveSibling(path.fileName.toString() + ".1"),
                StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        val DEFAULT_PATH: Path = Path.of("data", "scan-log.jsonl")
    }
}
