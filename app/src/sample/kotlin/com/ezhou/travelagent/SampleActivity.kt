package com.ezhou.travelagent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.ezhou.travelagent.ui.Account
import com.ezhou.travelagent.ui.Export
import com.ezhou.travelagent.ui.Frame
import com.ezhou.travelagent.ui.Opening
import com.ezhou.travelagent.ui.Phone
import com.ezhou.travelagent.ui.drawBehindBars
import com.ezhou.travelagent.ui.say
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ledger.LedgerCodec

/**
 * The app over [SampleLedger], rewritten at every start. States a phone rarely reaches are chosen
 * by name: `am start -n com.ezhou.travelagent.sample/com.ezhou.travelagent.SampleActivity --es state offline`.
 */
class SampleActivity : ComponentActivity() {

    private var state by mutableStateOf("")
    private var starts by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        drawBehindBars()
        state = intent.getStringExtra("state").orEmpty()
        setContent { key(starts) { Sample(state) } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        state = intent.getStringExtra("state").orEmpty()
        starts++
    }

    private fun open(state: String): Opening {
        val folder = File(filesDir, "sample").apply {
            mkdirs()
            setWritable(true)
        }
        val file = File(folder, LedgerRepository.FILE_NAME)
        val ledger = when (state) {
            "first-run" -> ledger.Ledger()
            "no-trips" -> SampleLedger.withoutTrips(LocalDate.now())
            else -> SampleLedger.full(LocalDate.now())
        }
        file.writeText(if (state == "unopened") "{" else LedgerCodec.encode(ledger))
        return try {
            Opening.Ready(LedgerRepository(file)).also { if (state == "not-saved") folder.setWritable(false) }
        } catch (failure: Exception) {
            Opening.Failed(failure.message ?: failure.javaClass.simpleName)
        }
    }

    @Composable
    private fun Sample(state: String) {
        val scope = rememberCoroutineScope()
        val notices = remember { SnackbarHostState() }
        val opening = remember { open(state) }
        var export by remember { mutableStateOf<Export>(Export.Idle) }
        var scan by remember { mutableStateOf(firstScan(state)) }
        var account by remember {
            mutableStateOf(
                when (state) {
                    "first-run" -> Account.None(problem = null)
                    "connect-failed" -> Account.None("consent was cancelled")
                    "sign-in-unreadable" -> Account.Unreadable("Keystore is locked")
                    else -> Account.Connected("traveler@example.com")
                },
            )
        }
        val phone = Phone(
            account = account,
            scan = scan,
            onScan = {
                scope.launch {
                    for (read in 0..214 step 6) {
                        scan = ScanState.Running(read, 214)
                        delay(120)
                    }
                    scan = ScanState.Idle
                }
            },
            onConnect = {
                if (state == "expired") scope.launch { notices.say("Not reconnected: consent was cancelled") }
                else account = Account.Connected("traveler@example.com")
            },
            onRetryAccount = { account = Account.Connected("traveler@example.com") },
            openLink = { link -> scope.launch { notices.say("Opens $link") } },
            readMail = { origin ->
                val ledger = (opening as? Opening.Ready)?.repository?.state?.value ?: ledger.Ledger()
                SampleMail.read(state, ledger, origin)
            },
            export = export,
            onExport = {
                scope.launch {
                    export = Export.Running
                    delay(2_500)
                    export = if (state == "export-failed") Export.Failed("Google Sheets is not reachable") else Export.Done
                }
            },
        )
        Frame(opening, phone, notices) { scope.launch { notices.say("Still not readable") } }
    }

    private fun firstScan(state: String): ScanState = when (state) {
        "scanning" -> ScanState.Running(96, 214)
        "waiting" -> ScanState.WaitingForNetwork
        "expired" -> ScanState.Failed(ScanState.Reason.ACCESS_EXPIRED, "Reconnect Google: Token has been expired or revoked.")
        "offline" -> ScanState.Failed(ScanState.Reason.OFFLINE, "Unable to resolve host \"gmail.googleapis.com\"")
        "unfetched" -> ScanState.Failed(ScanState.Reason.SOME_UNFETCHED, "12 emails could not be fetched. Scan again to retry them.")
        "failed" -> ScanState.Failed(ScanState.Reason.OTHER, "Gmail answered 503: backend error")
        else -> ScanState.Idle
    }
}
