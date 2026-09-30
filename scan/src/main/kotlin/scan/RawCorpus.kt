package scan

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * Raw MIME as fetched, one file per message, so an extraction change can be measured without
 * going back to Gmail. A scan is minutes of fetching against a quota; reading the same bytes off
 * disk is free and repeatable, which is what makes a corpus worth the storage.
 *
 * These are whole emails — the most sensitive thing this project touches. The directory is
 * `0700`, each file `0600`, and `corpus/` is gitignored. Nothing here is ever read into a report.
 */
class RawCorpus(private val directory: Path) {

    private val directoryPermissions = PosixFilePermissions.fromString("rwx------")
    private val filePermissions = PosixFilePermissions.fromString("rw-------")

    var written: Int = 0
        private set

    fun save(account: String, messageId: String, raw: ByteArray) {
        val folder = directory.resolve(slug(account))
        Files.createDirectories(folder)
        runCatching { Files.setPosixFilePermissions(folder, directoryPermissions) }

        val file = folder.resolve("$messageId.eml")
        Files.write(file, raw)
        runCatching { Files.setPosixFilePermissions(file, filePermissions) }
        written++
    }

    /** An address is a filename here, so it loses everything a filename cannot carry. */
    private fun slug(account: String) = account.map { if (it.isLetterOrDigit()) it else '_' }
        .joinToString("").trim('_')

    companion object {
        val DEFAULT_PATH: Path = Path.of("corpus")
    }
}
