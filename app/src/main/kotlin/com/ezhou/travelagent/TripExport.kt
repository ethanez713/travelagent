package com.ezhou.travelagent

import android.content.Context
import google.GoogleApis
import google.SheetExport
import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ledger.Actions
import ledger.PlaceDirectory
import ledger.ReAuthRequired

/** Writes the ledger out to the spreadsheet named in settings, creating it on first use. */
object TripExport {
    private val oneAtATime = Mutex()

    /** Serialised, because two first exports would each create a spreadsheet. */
    suspend fun run(context: Context) = oneAtATime.withLock {
        val account = TokenStore(context).load()
            ?: throw ReAuthRequired("No Google account connected.")
        val repository = LedgerRepository.get(context)
        val ledger = repository.state.value
        val apis = GoogleApis(RefreshingTokens(BuildConfig.GOOGLE_CLIENT_ID, account.refreshToken))
        SheetExport(apis.drive, apis.sheets).export(
            ledger,
            LocalDate.now(),
            PlaceDirectory.airports,
        ) { id -> repository.update { Actions.setExportSheetId(it, id) } }
    }
}
