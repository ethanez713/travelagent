package com.ezhou.travelagent

import android.content.Context
import google.GoogleApis
import google.SheetExport
import java.time.LocalDate
import ledger.Actions
import ledger.PlaceDirectory

/** Writes the ledger out to the spreadsheet named in settings, creating it on first use. */
object TripExport {
    suspend fun run(context: Context) {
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
