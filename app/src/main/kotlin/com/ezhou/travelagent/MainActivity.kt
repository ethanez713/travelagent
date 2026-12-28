package com.ezhou.travelagent

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkManager
import com.ezhou.travelagent.ui.Account
import com.ezhou.travelagent.ui.Export
import com.ezhou.travelagent.ui.Frame
import com.ezhou.travelagent.ui.Opening
import com.ezhou.travelagent.ui.Phone
import com.ezhou.travelagent.ui.drawBehindBars
import com.ezhou.travelagent.ui.say
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthorizationService

class MainActivity : ComponentActivity() {

    private lateinit var authService: AuthorizationService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        drawBehindBars()
        authService = AuthorizationService(this)
        val tokens = TokenStore(this)
        setContent { Shell(authService, tokens, BuildConfig.GOOGLE_CLIENT_ID) }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::authService.isInitialized) authService.dispose()
    }
}

@Composable
private fun ComponentActivity.Shell(service: AuthorizationService, store: TokenStore, clientId: String) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val notices = remember { SnackbarHostState() }
    val mail = remember { ConfirmationMail(context.applicationContext) }
    var opening by remember { mutableStateOf<Opening>(Opening.Reading) }
    var account by remember { mutableStateOf<Account>(Account.Loading) }
    var export by remember { mutableStateOf<Export>(Export.Idle) }
    val scans by remember { WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(ScanWorker.NAME) }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    suspend fun open() {
        opening = try {
            withContext(Dispatchers.IO) { Opening.Ready(LedgerRepository.get(context)) }
        } catch (failure: Exception) {
            Opening.Failed(failure.reason)
        }
    }

    suspend fun restore() {
        account = try {
            withContext(Dispatchers.IO) { store.load()?.let { Account.Connected(it.email) } ?: Account.None(problem = null) }
        } catch (failure: Exception) {
            Account.Unreadable(failure.reason)
        }
    }

    // A reconnect that fails leaves the account that was already connected in place.
    fun connectFailed(message: String) {
        if (account is Account.Connected) scope.launch { notices.say("Not reconnected: $message") }
        else account = Account.None(message)
    }

    LaunchedEffect(Unit) { open() }
    LaunchedEffect(Unit) { restore() }

    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult connectFailed("consent was cancelled")
        scope.launch {
            try {
                val granted = GoogleAuth.complete(service, data)
                withContext(Dispatchers.IO) { store.save(granted) }
                account = Account.Connected(granted.email)
            } catch (failure: Exception) {
                connectFailed(failure.reason)
            }
        }
    }

    fun connect() {
        if (clientId.isBlank()) return connectFailed("missing Android OAuth client id")
        try {
            authLauncher.launch(GoogleAuth.authorizationIntent(service, clientId))
        } catch (failure: Exception) {
            connectFailed(failure.reason)
        }
    }

    fun exportTo(repository: LedgerRepository) {
        export = Export.Running
        // Not this screen's scope: leaving the app must not cut an export in half.
        repository.scope.launch {
            export = try {
                TripExport.run(context)
                Export.Done
            } catch (failure: CancellationException) {
                export = Export.Idle
                throw failure
            } catch (failure: Exception) {
                Export.Failed(failure.message?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(180) ?: "Export failed")
            }
        }
    }

    val phone = Phone(
        account = account,
        scan = ScanState.of(scans.lastOrNull()),
        onScan = { ScanWorker.start(context) },
        onConnect = ::connect,
        onRetryAccount = { scope.launch { restore() } },
        openLink = { link -> if (!openLink(context, link)) scope.launch { notices.say("No app to open it with") } },
        readMail = mail::read,
        export = export,
        onExport = { (opening as? Opening.Ready)?.let { exportTo(it.repository) } },
    )
    Frame(opening, phone, notices) { scope.launch { open() } }
}

private val Exception.reason: String get() = message ?: javaClass.simpleName

private fun openLink(context: Context, link: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
    true
} catch (_: ActivityNotFoundException) {
    false
}
