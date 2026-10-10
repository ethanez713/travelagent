package scan

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Per-account Gmail `historyId`, so the next scan reads only what arrived since the last one.
 * A missing file is a first sync, not an error.
 */
class SyncState(private val path: Path) {

    @Serializable
    data class AccountState(
        val historyId: String,
        val lastSyncAt: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val states: MutableMap<String, AccountState> = load()

    fun historyId(account: String): String? = states[account]?.historyId

    fun record(account: String, historyId: String, at: Instant = Instant.now()) {
        states[account] = AccountState(historyId, at.toString())
        Files.createDirectories(path.parent)
        path.writeText(json.encodeToString(states))
    }

    private fun load(): MutableMap<String, AccountState> {
        if (!Files.exists(path)) return mutableMapOf()
        return json.decodeFromString<Map<String, AccountState>>(path.readText()).toMutableMap()
    }

    companion object {
        val DEFAULT_PATH: Path = Path.of("data", "sync-state.json")
    }
}
