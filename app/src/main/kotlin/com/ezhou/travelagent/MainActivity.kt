package com.ezhou.travelagent

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.ezhou.travelagent.ui.App
import com.ezhou.travelagent.ui.AppButton
import com.ezhou.travelagent.ui.ButtonKind
import com.ezhou.travelagent.ui.Ink
import com.ezhou.travelagent.ui.InkTheme
import com.ezhou.travelagent.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthorizationService

class MainActivity : ComponentActivity() {

    private lateinit var authService: AuthorizationService
    private lateinit var tokens: TokenStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authService = AuthorizationService(this)
        tokens = TokenStore(this)
        setContent {
            InkTheme { Shell(authService, tokens, BuildConfig.GOOGLE_CLIENT_ID) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::authService.isInitialized) authService.dispose()
    }
}

private sealed class Ui {
    data object Loading : Ui()
    data object Disconnected : Ui()
    data class Ready(val email: String, val repository: LedgerRepository) : Ui()
    data class Failed(val message: String) : Ui()
}

@Composable
private fun Shell(service: AuthorizationService, store: TokenStore, clientId: String) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var ui by remember { mutableStateOf<Ui>(Ui.Loading) }

    fun ready(email: String): Ui = Ui.Ready(email, LedgerRepository.get(context))

    suspend fun restore(): Ui = try {
        withContext(Dispatchers.IO) { store.load()?.let { ready(it.email) } ?: Ui.Disconnected }
    } catch (failure: Exception) {
        Ui.Failed(failure.message ?: failure.javaClass.simpleName)
    }

    // A reconnect that fails leaves the account that was already connected in place.
    fun connectFailed(message: String) {
        if (ui is Ui.Ready) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        else ui = Ui.Failed(message)
    }

    LaunchedEffect(Unit) { ui = restore() }

    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult connectFailed("consent was cancelled")
        scope.launch {
            try {
                val account = GoogleAuth.complete(service, data)
                ui = withContext(Dispatchers.IO) {
                    store.save(account)
                    ready(account.email)
                }
            } catch (failure: Exception) {
                connectFailed(failure.message ?: failure.javaClass.simpleName)
            }
        }
    }

    fun connect() {
        if (clientId.isBlank()) {
            return connectFailed("missing Android OAuth client id")
        }
        try {
            authLauncher.launch(GoogleAuth.authorizationIntent(service, clientId))
        } catch (failure: Exception) {
            connectFailed(failure.message ?: failure.javaClass.simpleName)
        }
    }

    when (val state = ui) {
        is Ui.Ready -> App(state.email, state.repository, onReconnect = ::connect)
        else -> Column(
            Modifier.fillMaxSize().background(Ink.colors.bgApp).safeDrawingPadding().padding(Space.gutter),
            verticalArrangement = Arrangement.spacedBy(Space.sibling),
        ) {
            Text("Trip Ledger", style = Ink.type.screenTitle, color = Ink.colors.heading)
            when (state) {
                Ui.Loading -> Unit
                Ui.Disconnected -> {
                    Text("No Google account connected.", style = Ink.type.body, color = Ink.colors.body)
                    AppButton("Connect Google account", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, onClick = ::connect)
                }
                is Ui.Failed -> {
                    Text(state.message, style = Ink.type.body, color = Ink.colors.textDanger)
                    AppButton("Try again", Modifier.fillMaxWidth()) { scope.launch { ui = restore() } }
                }
                is Ui.Ready -> Unit
            }
        }
    }
}
