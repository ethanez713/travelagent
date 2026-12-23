package scan

import java.nio.file.Files
import java.nio.file.Path

/**
 * Message ids already read, so a sweep fetches only what is new and an interrupted scan resumes
 * instead of starting over. One id per line.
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

    fun record(keys: Collection<String>) {
        val fresh = keys.filter(seen::add)
        if (fresh.isNotEmpty()) PrivateFiles.append(path, fresh.joinToString("") { "$it\n" })
    }

    companion object {
        val DEFAULT_PATH: Path = Path.of("data", "processed-messages.txt")
        fun key(account: String, messageId: String) = "$account|$messageId"
    }
}
