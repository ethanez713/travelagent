package scan

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Message ids already ingested, so a catch-up sweep is "reconciled against
 * `processed_messages` so nothing is re-ingested".
 *
 * Appended as each message lands rather than at the end, because the whole value is that an
 * interrupted scan resumes instead of starting over — and a scan long enough to be worth
 * resuming is exactly the one that gets interrupted.
 *
 * A flat file is proportionate: it is local-only and holds one id per line.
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
        // Not Files.writeString: Android below 15 does not have it, and the scan dies there.
        Files.write(path, "$key\n".toByteArray(), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }

    companion object {
        val DEFAULT_PATH: Path = Path.of("data", "processed-messages.txt")
        fun key(account: String, messageId: String) = "$account|$messageId"
    }
}
