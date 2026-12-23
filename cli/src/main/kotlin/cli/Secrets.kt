package cli

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import scan.PrivateFiles
import java.nio.file.Files
import java.nio.file.Path

/**
 * Credentials live in one gitignored directory, never scattered through the tree, and are
 * readable only by you.
 */
class Secrets(private val directory: Path) {

    val clientSecretPath: Path get() = directory.resolve("client_secret.json")
    private val tokensPath: Path get() = directory.resolve("tokens.json")

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    fun clientOrNull(): OAuthClient? {
        if (!Files.exists(clientSecretPath)) return null
        val file = json.decodeFromString<ClientSecretFile>(Files.readString(clientSecretPath))
        val installed = file.installed ?: file.web
            ?: error("${clientSecretPath}: expected an \"installed\" or \"web\" client")
        return OAuthClient(installed.clientId, installed.clientSecret)
    }

    fun tokens(): MutableMap<String, StoredToken> =
        if (Files.exists(tokensPath))
            json.decodeFromString<MutableMap<String, StoredToken>>(Files.readString(tokensPath))
        else mutableMapOf()

    fun saveTokens(tokens: Map<String, StoredToken>) {
        PrivateFiles.directory(directory)
        PrivateFiles.write(tokensPath, json.encodeToString<Map<String, StoredToken>>(tokens).toByteArray())
    }
}

data class OAuthClient(val id: String, val secret: String)

@Serializable
data class StoredToken(
    @SerialName("refresh_token") val refreshToken: String,
    val scopes: List<String> = emptyList(),
)

@Serializable
private data class ClientSecretFile(
    val installed: ClientSecretBody? = null,
    val web: ClientSecretBody? = null,
)

@Serializable
private data class ClientSecretBody(
    @SerialName("client_id") val clientId: String,
    @SerialName("client_secret") val clientSecret: String,
)
