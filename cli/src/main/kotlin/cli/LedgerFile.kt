package cli

import ledger.Ledger
import ledger.LedgerCodec
import scan.PrivateFiles
import java.nio.file.Files
import java.nio.file.Path

/**
 * The ledger file. It is the whole mailbox reduced to bookings, so it is owner-only, and a
 * write replaces it by an atomic rename so a crash cannot leave a half-written document.
 */
class LedgerFile(val path: Path = DEFAULT_PATH) {

    fun load(): Ledger {
        if (!Files.exists(path)) return Ledger()
        return LedgerCodec.decode(Files.readString(path))
    }

    fun save(ledger: Ledger) = PrivateFiles.write(path, LedgerCodec.encode(ledger).toByteArray())

    companion object {
        val DEFAULT_PATH: Path = Path.of("data/ledger.json")
    }
}
