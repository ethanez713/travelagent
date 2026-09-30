package scan

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Instant

/**
 * One wide event per message, appended as JSONL.
 *
 * This is the population that ranks which L5 rules to write next: senders whose mail is
 * repeatedly travel and repeatedly not fully parsed. `Ignored Senders` cannot answer that
 * question — a suppressed sender stops reaching the funnel, so its count freezes (SPEC.md §04).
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
     * Attachment media types decide whether an unparsed message is rescuable and by which
     * layer: a boarding pass or `.pkpass` is L3, a bare PDF receipt is usually not travel at
     * all and is evidence the candidate query is too broad (SPEC.md §04).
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
        Files.createDirectories(path.parent)
        rotateIfLarge()
        Files.writeString(
            path,
            json.encodeToString(ScanEvent.serializer(), event) + "\n",
            StandardOpenOption.CREATE, StandardOpenOption.APPEND,
        )
    }

    /**
     * Message ids whose most recent outcome was that nothing could be read from them — what a
     * newly written L5 rule has to be run against to be retroactive.
     *
     * The rotated file is read first so the current one's later outcomes win: a message read
     * successfully after a rule landed must not come back on the next rescan.
     */
    fun unreadable(account: String): List<String> {
        val outcomes = LinkedHashMap<String, String>()
        listOf(path.resolveSibling(path.fileName.toString() + ".1"), path)
            .filter(Files::exists)
            .flatMap(Files::readAllLines)
            .forEach { line ->
                val event = runCatching { json.decodeFromString(ScanEvent.serializer(), line) }
                    .getOrNull() ?: return@forEach
                if (event.account != null && event.account != account) return@forEach
                outcomes[event.messageId] = event.outcome
            }
        return outcomes.filterValues { it in RESCANNABLE }.keys.toList()
    }

    private fun rotateIfLarge() {
        if (Files.exists(path) && Files.size(path) > maxBytes) {
            Files.move(path, path.resolveSibling(path.fileName.toString() + ".1"),
                StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        val DEFAULT_PATH: Path = Path.of("data", "scan-log.jsonl")

        /** A fetch that failed is worth retrying too; a message that parsed is not. */
        private val RESCANNABLE = setOf(ScanEvent.UNREADABLE, ScanEvent.FAILED)
    }
}
