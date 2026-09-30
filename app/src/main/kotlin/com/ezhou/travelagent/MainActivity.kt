package com.ezhou.travelagent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import google.GoogleApis
import google.LedgerSheet
import kotlinx.coroutines.launch
import net.openid.appauth.AuthorizationService

class MainActivity : ComponentActivity() {

    private lateinit var authService: AuthorizationService
    private lateinit var tokens: TokenStore
    private lateinit var ledger: LedgerPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authService = AuthorizationService(this)
        tokens = TokenStore(this)
        ledger = LedgerPrefs(this)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Shell(authService, tokens, ledger, BuildConfig.GOOGLE_CLIENT_ID)
                }
            }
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
    data class NeedsLedger(val email: String) : Ui()
    data class Ready(val email: String, val snapshot: LedgerSnapshot) : Ui()
    data class Failed(val message: String) : Ui()
}

@Composable
private fun Shell(
    service: AuthorizationService,
    store: TokenStore,
    ledger: LedgerPrefs,
    clientId: String,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var ui by remember { mutableStateOf<Ui>(Ui.Loading) }

    suspend fun showAccount(account: TokenStore.StoredAccount): Ui {
        val spreadsheetId = ledger.spreadsheetId() ?: return Ui.NeedsLedger(account.email)
        val apis = GoogleApis(RefreshingTokens(clientId, account.refreshToken))
        val handle = LedgerSheet(apis.sheets, apis.drive).open(spreadsheetId)
        return Ui.Ready(account.email, loadLedger(apis, handle))
    }

    LaunchedEffect(Unit) {
        ui = try {
            val account = store.load()
            if (account == null) Ui.Disconnected else showAccount(account)
        } catch (failure: Exception) {
            Ui.Failed(failure.message ?: failure.javaClass.simpleName)
        }
    }

    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (data == null) {
            ui = Ui.Failed("consent was cancelled")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            ui = try {
                val account = GoogleAuth.complete(service, clientId, data)
                store.save(account)
                showAccount(account)
            } catch (failure: Exception) {
                Ui.Failed(failure.message ?: failure.javaClass.simpleName)
            }
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val data = result.data
        if (data == null) {
            ui = Ui.Failed("picker was cancelled")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            ui = try {
                val id = DrivePicker.pickedSpreadsheetId(context, data)
                    ?: throw ReAuthRequired("picker returned no spreadsheet")
                ledger.save(id)
                val account = store.load() ?: return@launch run { ui = Ui.Disconnected }
                showAccount(account)
            } catch (failure: Exception) {
                Ui.Failed(failure.message ?: failure.javaClass.simpleName)
            }
        }
    }

    fun launchPicker() {
        DrivePicker.authorize(context)
            .addOnSuccessListener { result ->
                val pendingIntent = result.pendingIntent
                if (pendingIntent == null) {
                    ui = Ui.Failed("picker is unavailable on this device")
                } else {
                    pickerLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
                }
            }
            .addOnFailureListener { failure ->
                ui = Ui.Failed(failure.message ?: "picker authorization failed")
            }
    }

    when (val state = ui) {
        is Ui.Ready -> LedgerScreen(
            email = state.email,
            snapshot = state.snapshot,
            onChangeLedger = { launchPicker() },
        )
        else -> Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Trip Ledger", style = MaterialTheme.typography.headlineSmall)
            when (state) {
                Ui.Loading -> Text("…")
                Ui.Disconnected -> {
                    Text("No Google account connected.")
                    Button(
                        onClick = {
                            if (clientId.isBlank()) {
                                ui = Ui.Failed("missing Android OAuth client id")
                                return@Button
                            }
                            try {
                                authLauncher.launch(GoogleAuth.authorizationIntent(service, clientId))
                            } catch (failure: Exception) {
                                ui = Ui.Failed(failure.message ?: failure.javaClass.simpleName)
                            }
                        },
                    ) { Text("Connect Google account") }
                }
                is Ui.NeedsLedger -> {
                    Text(state.email)
                    Text("Choose the existing Trip Ledger spreadsheet.")
                    Button(onClick = { launchPicker() }) { Text("Choose existing ledger") }
                }
                is Ui.Failed -> {
                    Text(state.message)
                    Button(onClick = { ui = Ui.Disconnected }) { Text("Try again") }
                }
                is Ui.Ready -> {}
            }
        }
    }
}
