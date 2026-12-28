package com.ezhou.travelagent.ui

import com.ezhou.travelagent.MailReading
import com.ezhou.travelagent.ScanState
import ledger.MessageOrigin

/** Whose Gmail is read. */
sealed interface Account {
    data object Loading : Account

    /** [problem] is why the last try to connect did not work. */
    data class None(val problem: String?) : Account
    data class Connected(val email: String) : Account
    data class Unreadable(val message: String) : Account
}

sealed interface Export {
    data object Idle : Export
    data object Running : Export
    data object Done : Export
    data class Failed(val message: String) : Export
}

/** What the screens need from outside the ledger, so a sample can stand in for all of it. */
class Phone(
    val account: Account,
    val scan: ScanState,
    val onScan: () -> Unit,
    val onConnect: () -> Unit,
    val onRetryAccount: () -> Unit,
    val openLink: (String) -> Unit,
    val readMail: suspend (MessageOrigin) -> MailReading,
    val export: Export,
    val onExport: () -> Unit,
) {
    val canScan: Boolean get() = account is Account.Connected && !scan.isRunning
}
