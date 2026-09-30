package cli

import ledger.Ledger
import ledger.LedgerCodec
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

/**
 * The ledger file. It is the whole mailbox reduced to bookings, so it is owner-only, and a
 * write replaces it by an atomic rename so a crash cannot leave a half-written document.
 */
class LedgerFile(val path: Path = DEFAULT_PATH) {

    fun load(): Ledger {
        if (!Files.exists(path)) return Ledger()
        return LedgerCodec.decode(Files.readString(path))
    }

    fun save(ledger: Ledger) {
        val directory = path.parent
        if (directory != null) Files.createDirectories(directory)
        val temp = Files.createTempFile(directory ?: Path.of("."), ".ledger-", ".tmp")
        try {
            Files.writeString(temp, LedgerCodec.encode(ledger))
            ownerOnly(temp)
            Files.move(
                temp,
                path,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (failure: Exception) {
            Files.deleteIfExists(temp)
            throw failure
        }
        ownerOnly(path)
    }

    private fun ownerOnly(file: Path) {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
    }

    companion object {
        val DEFAULT_PATH: Path = Path.of("data/ledger.json")
    }
}
