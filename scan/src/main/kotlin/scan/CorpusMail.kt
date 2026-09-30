package scan

import ledger.MailQuery
import ledger.MailSource
import ledger.MessageRef
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.nameWithoutExtension

/**
 * The saved corpus standing in for Gmail, so an extraction change is measured against real mail
 * without spending a scan on it. `--dump` writes the corpus; this reads it back.
 *
 * **The query is ignored, and that is the point.** The corpus already *is* the result of the
 * candidate query that collected it, so re-applying one here would silently narrow the
 * population a measurement runs over. Changing the query means collecting again.
 */
class CorpusMail(directory: Path, account: String) : MailSource {

    private val folder: Path = directory.resolve(
        account.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").trim('_')
    )

    override suspend fun search(query: MailQuery): List<MessageRef> {
        if (!Files.isDirectory(folder)) error("no corpus at $folder. Run `scan --dump` first.")
        return Files.list(folder).use { paths ->
            paths.filter { it.extension == "eml" }
                .map { MessageRef(query.accountId, it.nameWithoutExtension) }
                .sorted(compareBy { it.messageId })
                .limit(query.maxResults.toLong())
                .toList()
        }
    }

    override suspend fun fetchRaw(ref: MessageRef): ByteArray =
        Files.readAllBytes(folder.resolve("${ref.messageId}.eml"))

    /** A corpus has no history to resume from; only the live mailbox does. */
    override suspend fun cursor(accountId: String): String? = null
}
