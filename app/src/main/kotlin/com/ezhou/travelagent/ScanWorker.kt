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
import google.GmailApiSource
import google.GoogleApis
import kotlinx.coroutines.CancellationException
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate
import ledger.Absorb
import ledger.CandidateQuery
import ledger.ReAuthRequired
import scan.ProcessedMessages
import scan.RawCorpus
import scan.Scanner
import scan.SyncState

/**
 * Reads new Gmail into the ledger. The scan state lives beside the ledger but outside the
 * backup, so a restored phone re-reads its mail and dedup absorbs the repeats.
 */
class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        val account = TokenStore(applicationContext).load()
        if (account == null) failed(ScanState.Reason.NOT_CONNECTED, "No Google account connected.") else scan(account)
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: ReAuthRequired) {
        failed(ScanState.Reason.ACCESS_EXPIRED, "Reconnect Google: ${failure.message}")
    } catch (failure: Exception) {
        val why = if (failure.isLostNetwork) ScanState.Reason.OFFLINE else ScanState.Reason.OTHER
        failed(why, failure.message ?: failure.javaClass.simpleName)
    }

    private suspend fun scan(account: TokenStore.StoredAccount): Result {
        val state = File(applicationContext.filesDir, "scan").toPath()
        val repository = LedgerRepository.get(applicationContext)
        val scanner = Scanner(
            mail = GmailApiSource(GoogleApis(RefreshingTokens(BuildConfig.GOOGLE_CLIENT_ID, account.refreshToken)).gmail),
            processed = ProcessedMessages(state.resolve("processed-messages.txt")),
            sync = SyncState(state.resolve("sync-state.json")),
            flaggedCorpus = RawCorpus(File(applicationContext.filesDir, "flagged").toPath()),
        )
        val totals = scanner.scanInPasses(
            account = account.email,
            query = CandidateQuery.forWindow(MONTHS),
            passSize = PASS_SIZE,
            onProgress = { fetched, total -> setProgressAsync(workDataOf(KEY_FETCHED to fetched, KEY_TOTAL to total)) },
        ) { pass, isFirst ->
            repository.update {
                Absorb.absorb(
                    it, pass.reservations, pass.stubs, LocalDate.now(), pass.flagged,
                    isFirst = isFirst, isLast = pass.remaining == 0,
                )
            }
        }
        // The scan has already committed. A sheet failure must not fail or retry it.
        try {
            TripExport.run(applicationContext)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            Log.w(TAG, "Sheet export failed: ${failure.message}")
        }
        return if (totals.unfetched == 0) Result.success()
        else failed(ScanState.Reason.SOME_UNFETCHED, "${totals.unfetched} emails could not be fetched. Scan again to retry them.")
    }

    private fun failed(why: ScanState.Reason, message: String) =
        Result.failure(workDataOf(KEY_REASON to why.name, KEY_ERROR to message))

    private val Throwable.isLostNetwork: Boolean
        get() = generateSequence(this) { it.cause }.take(5).any {
            it is UnknownHostException || it is ConnectException || it is SocketTimeoutException
        }

    companion object {
        const val NAME = "scan"
        const val KEY_FETCHED = "fetched"
        const val KEY_TOTAL = "total"
        const val KEY_ERROR = "error"
        const val KEY_REASON = "reason"
        private const val TAG = "ScanWorker"

        /** The first scan reaches back a year to catch bookings made long before the trip. */
        private const val MONTHS = 12

        /** What an interruption can cost: under a minute of fetching. */
        private const val PASS_SIZE = 100

        fun start(context: Context) {
            val request = OneTimeWorkRequestBuilder<ScanWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
