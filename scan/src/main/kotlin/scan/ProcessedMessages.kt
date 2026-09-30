package scan

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Message ids already ingested, per SPEC.md §04, so a catch-up sweep is "reconciled against
 * `processed_messages` so nothing is re-ingested".
 *
 * Appended as each message lands rather than at the end, because the whole value is that an
 * interrupted scan resumes instead of starting over — and a scan long enough to be worth
 * resuming is exactly the one that gets interrupted.
 *
 * A flat file is proportionate while this store is local-only. The working copy in
 * DATA-MODEL.md §3 absorbs the table when it lands.
 */
class ProcessedMessages(private val path: Path) {

    private val seen = HashSet<String>()

    init {
        if (Files.exists(path)) {
            Files.readAllLines(path).forEach { line -> line.trim().takeIf { it.isNotEmpty() }?.let(seen::add) }
        }
    }

    val size: Int get() = seen.size

    operator fun contains(key: String) = key in seen

    fun record(key: String) {
        if (!seen.add(key)) return
        Files.createDirectories(path.parent)
        Files.writeString(path, "$key\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }

    companion object {
        val DEFAULT_PATH: Path = Path.of("data", "processed-messages.txt")
        fun key(account: String, messageId: String) = "$account|$messageId"
    }
}
