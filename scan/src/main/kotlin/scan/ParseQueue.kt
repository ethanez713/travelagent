package scan

import java.nio.file.Files
import java.nio.file.Path

/**
 * Messages a detector recognised and then could not read.
 *
 * This is a backstop, not a processing path. A vendor with no rule is not a failure — nothing
 * claimed it, and it goes to triage like any other unread mail. What lands here is a rule that
 * *used* to work: the vendor changed a template and the rule went quietly blind, which is
 * otherwise indistinguishable from that sender simply having sent nothing bookable.
 *
 * The message is kept because the next thing anyone needs is the input that broke it, and it is
 * gone from the mailbox's practical reach by the time the breakage is noticed.
 */
class ParseQueue(private val directory: Path) {

    fun save(detector: String, messageId: String, raw: ByteArray): Path {
        PrivateFiles.directory(directory)
        val path = directory.resolve(slug(detector)).resolve("$messageId.eml")
        if (!Files.exists(path)) PrivateFiles.write(path, raw)
        return path
    }

    private fun slug(detector: String) = detector.lowercase()
        .map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
        .trim('-').replace(Regex("-+"), "-")

    companion object {
        val DEFAULT_PATH: Path = Path.of("data", "parse-queue")
    }
}
