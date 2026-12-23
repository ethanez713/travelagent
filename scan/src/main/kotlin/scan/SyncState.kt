package scan

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * Per-account Gmail `historyId`, so the next scan reads only what arrived since the last one.
 * A missing file is a first sync, and so is one that cannot be read: the sweep that follows
 * costs a few minutes, while failing would leave the phone unable to scan at all.
 */
class SyncState(private val path: Path) {

    @Serializable
    private data class AccountState(val historyId: String)

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val states: MutableMap<String, AccountState> = load()

    fun historyId(account: String): String? = states[account]?.historyId

    fun record(account: String, historyId: String) {
        states[account] = AccountState(historyId)
        PrivateFiles.write(path, json.encodeToString<Map<String, AccountState>>(states).toByteArray())
    }

    private fun load(): MutableMap<String, AccountState> {
        if (!Files.exists(path)) return mutableMapOf()
        return runCatching { json.decodeFromString<Map<String, AccountState>>(path.readText()).toMutableMap() }
            .getOrElse { mutableMapOf() }
    }

    companion object {
        val DEFAULT_PATH: Path = Path.of("data", "sync-state.json")
    }
}
