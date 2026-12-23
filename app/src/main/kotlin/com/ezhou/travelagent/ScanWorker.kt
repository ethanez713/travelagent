package com.ezhou.travelagent

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import extract.ExtractorChain
import google.GmailApiSource
import kotlinx.coroutines.CancellationException
import google.GoogleApis
import java.io.File
import java.time.LocalDate
import ledger.Absorb
import ledger.CandidateQuery
import ledger.PlaceDirectory
import ledger.ProviderDirectory
import scan.ProcessedMessages
import scan.RawCorpus
import scan.Scanner
import scan.SyncState

/**
 * Reads new Gmail into the ledger. The scan state lives beside the ledger but outside the
 * backup, so a restored phone re-reads its mail and dedup absorbs the repeats.
 */
class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val account = TokenStore(applicationContext).load()
            ?: return Result.failure(workDataOf(KEY_ERROR to "No Google account connected."))
        val state = File(applicationContext.filesDir, "scan").apply { mkdirs() }.toPath()
        val scanner = Scanner(
            mail = GmailApiSource(GoogleApis(RefreshingTokens(BuildConfig.GOOGLE_CLIENT_ID, account.refreshToken)).gmail),
            chain = ExtractorChain.standard(),
            providers = ProviderDirectory.builtIn,
            places = PlaceDirectory.airports,
            processed = ProcessedMessages(state.resolve("processed-messages.txt")),
            sync = SyncState(state.resolve("sync-state.json")),
            flaggedCorpus = RawCorpus(File(applicationContext.filesDir, "flagged").toPath()),
        )
        return try {
            val summary = scanner.scan(
                account = account.email,
                query = CandidateQuery.forWindow(MONTHS),
                maxMessages = MAX_MESSAGES,
                onProgress = { fetched, total -> setProgressAsync(workDataOf(KEY_FETCHED to fetched, KEY_TOTAL to total)) },
            )
            LedgerRepository.get(applicationContext).update {
                Absorb.absorb(it, summary.reservations, summary.stubs, LocalDate.now(), summary.flagged)
            }
            // The scan has already committed. A sheet failure must not fail or retry it.
            try {
                TripExport.run(applicationContext)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                Log.w(TAG, "Sheet export failed: ${failure.message}")
            }
            Result.success(workDataOf(KEY_FETCHED to summary.fetched, KEY_FOUND to summary.productive))
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: ReAuthRequired) {
            Result.failure(workDataOf(KEY_ERROR to "Reconnect Google: ${failure.message}"))
        } catch (failure: Exception) {
            Result.failure(workDataOf(KEY_ERROR to (failure.message ?: failure.javaClass.simpleName)))
        }
    }

    companion object {
        const val NAME = "scan"
        const val KEY_FETCHED = "fetched"
        const val KEY_TOTAL = "total"
        const val KEY_FOUND = "found"
        const val KEY_ERROR = "error"
        private const val TAG = "ScanWorker"

        /** The first scan reaches back a year to catch bookings made long before the trip. */
        private const val MONTHS = 12
        private const val MAX_MESSAGES = 900

        fun start(context: Context) {
            val request = OneTimeWorkRequestBuilder<ScanWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
