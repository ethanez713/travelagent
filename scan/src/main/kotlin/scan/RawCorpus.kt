package scan

import java.nio.file.Path

/**
 * Raw MIME as fetched, one file per message, so an extraction change can be measured without
 * going back to Gmail. A scan is minutes of fetching against a quota; reading the same bytes off
 * disk is free and repeatable, which is what makes a corpus worth the storage.
 *
 * These are whole emails — the most sensitive thing this project touches. The directory is
 * `0700`, each file `0600`, and `corpus/` is gitignored. Nothing here is ever read into a report.
 */
class RawCorpus(private val directory: Path) {

    var written: Int = 0
        private set

    fun save(account: String, messageId: String, raw: ByteArray) {
        val folder = folderFor(directory, account)
        PrivateFiles.directory(folder)
        PrivateFiles.write(folder.resolve("$messageId.eml"), raw)
        written++
    }

    companion object {
        /** An address is a filename here, so it loses everything a filename cannot carry. */
        internal fun folderFor(directory: Path, account: String): Path = directory.resolve(
            account.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").trim('_')
        )

        val DEFAULT_PATH: Path = Path.of("corpus")
    }
}
