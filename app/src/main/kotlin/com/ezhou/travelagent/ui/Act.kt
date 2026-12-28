package com.ezhou.travelagent.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.ezhou.travelagent.LedgerRepository
import java.io.IOException
import kotlinx.coroutines.launch
import ledger.Ledger

/** Changes the ledger, and says so when it could not or when the change can be taken back. */
class Act(private val repository: LedgerRepository, private val notices: SnackbarHostState) {

    operator fun invoke(transform: (Ledger) -> Ledger) {
        repository.scope.launch { save(transform) }
    }

    /** [undo] is given the ledger as it is by then, and as it was just before the change. */
    fun undoable(done: String, undo: (now: Ledger, before: Ledger) -> Ledger, transform: (Ledger) -> Ledger) {
        repository.scope.launch {
            var before: Ledger? = null
            val saved = save { ledger ->
                before = ledger
                transform(ledger)
            }
            val old = before ?: return@launch
            if (!saved) return@launch
            notices.currentSnackbarData?.dismiss()
            val answer = notices.showSnackbar(done, actionLabel = "Undo", duration = SnackbarDuration.Long)
            if (answer == SnackbarResult.ActionPerformed) save { undo(it, old) }
        }
    }

    private suspend fun save(transform: (Ledger) -> Ledger): Boolean = try {
        repository.update(transform)
        true
    } catch (failure: IOException) {
        repository.scope.launch { notices.say("Not saved: ${failure.message}") }
        false
    }
}

/** Replaces whatever is showing, so a newer notice never waits behind an older one. */
suspend fun SnackbarHostState.say(text: String) {
    currentSnackbarData?.dismiss()
    showSnackbar(text, duration = SnackbarDuration.Long)
}
