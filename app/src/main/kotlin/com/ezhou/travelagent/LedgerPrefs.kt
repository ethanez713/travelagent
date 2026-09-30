package com.ezhou.travelagent

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.ledgerDataStore by preferencesDataStore("ledger")

class LedgerPrefs(context: Context) {

    private val app = context.applicationContext
    private val idKey = stringPreferencesKey("spreadsheet_id")

    suspend fun spreadsheetId(): String? =
        app.ledgerDataStore.data.first()[idKey]?.ifBlank { null }

    suspend fun save(spreadsheetId: String) {
        app.ledgerDataStore.edit { it[idKey] = spreadsheetId }
    }
}
