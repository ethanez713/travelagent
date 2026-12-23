package scan

import extract.Extraction
import extract.ExtractorChain
import extract.MimeDocument
import kotlinx.coroutines.CancellationException
import ledger.CandidateQuery
import ledger.CandidateScorer
import ledger.CandidateSignals
import ledger.CandidateVerdict
import ledger.CursorExpired
import ledger.MailQuery
import ledger.MailSource
import ledger.MessageGone
import ledger.MessageOrigin
import ledger.MessageRef
import ledger.PlaceDirectory
import ledger.ProviderDirectory
import ledger.RawMail
import ledger.ReAuthRequired
import ledger.Reservation
import java.time.Instant

/** One instance serves one run: a message it has tried is not tried again by a later pass. */
class Scanner(
    private val mail: MailSource,
    private val chain: ExtractorChain = ExtractorChain.standard(),
    private val providers: ProviderDirectory = ProviderDirectory.builtIn,
    private val places: PlaceDirectory = PlaceDirectory.airports,
    private val log: ScanLog? = null,
    private val processed: ProcessedMessages? = null,
    private val queue: ParseQueue? = null,
    private val corpus: RawCorpus? = null,
    private val sync: SyncState? = null,
    /** Labelled messages nothing parsed. [corpus] still receives every fetch. */
    private val flaggedCorpus: RawCorpus? = null,
    /** Past this many new messages the candidate query is cheaper than reading them all. */
    private val historyLimit: Int = 500,
) {

    private val attempted = mutableSetOf<String>()
    private var unfetchedThisRun = 0

    /**
     * Scans until nothing is left, handing each pass to [save] and committing it only once
     * [save] returns. An interruption costs at most the pass in progress.
     */
    suspend fun scanInPasses(
        account: String,
        query: String,
        passSize: Int,
        onProgress: (fetched: Int, total: Int) -> Unit = { _, _ -> },
        save: suspend (pass: ScanSummary, isFirst: Boolean) -> Unit,
    ): ScanTotals {
        var totals = ScanTotals()
        do {
            val before = totals.fetched
            val pass = scan(account, query, passSize) { fetched, total, remaining ->
                onProgress(before + fetched, before + total + remaining)
            }
            save(pass, totals.passes == 0)
            commit(pass)
            totals = totals + pass
        } while (pass.remaining > 0)
        return totals
    }

    /** One pass of at most [maxMessages]. Nothing is recorded as read until [commit]. */
    suspend fun scan(
        account: String,
        query: String,
        maxMessages: Int,
        incremental: Boolean = true,
        onProgress: (fetched: Int, total: Int, remaining: Int) -> Unit = { _, _, _ -> },
    ): ScanSummary {
        val labelId = flaggedLabelId()
        val found = (if (incremental) newSinceCursor(account, labelId) else null) ?: sweep(account, query, labelId)
        val pending = found.refs.filter { isPending(account, it) }
        // The label is the message you asked for; it takes a slot ahead of the rest.
        val refs = pending.sortedByDescending { it.labeled }.take(maxMessages)
        val remaining = pending.size - refs.size
        val summary = examine(account, found.source, refs, labelId) { fetched, total ->
            onProgress(fetched, total, remaining)
        }
        return summary.copy(
            enumerated = found.refs.size,
            alreadySeen = found.refs.size - pending.size,
            remaining = remaining,
            commit = summary.commit.copy(cursor = found.cursor.takeIf { remaining == 0 && unfetchedThisRun == 0 }),
        )
    }

    /**
     * The same pass over messages an earlier scan already fetched and could not read, addressed
     * by id rather than by the candidate query — which is what makes a newly written L5 rule
     * retroactive without spending the query's quota on mail that already parsed.
     */
    suspend fun rescan(
        account: String,
        messageIds: List<String>,
        maxMessages: Int,
        onProgress: (fetched: Int, total: Int, remaining: Int) -> Unit = { _, _, _ -> },
    ): ScanSummary {
        val refs = messageIds.take(maxMessages).map { MessageRef(account, it) }
        val remaining = messageIds.size - refs.size
        return examine(account, ScanSummary.Source.UNREAD_MAIL, refs, flaggedLabelId()) { fetched, total ->
            onProgress(fetched, total, remaining)
        }.copy(enumerated = messageIds.size, remaining = remaining)
    }

    /** Call once the pass's bookings are saved. */
    fun commit(pass: ScanSummary) {
        processed?.record(pass.commit.processed)
        pass.commit.cursor?.let { sync?.record(pass.account, it) }
    }

    private class Found(val source: ScanSummary.Source, val refs: List<MessageRef>, val cursor: String?)

    private suspend fun flaggedLabelId(): String? = mail.labelId(CandidateQuery.FLAGGED_LABEL_NAME)

    /**
     * A label can be applied after a scan already scored the message low, and the processed set
     * would then hide the one message the label exists to recover.
     */
    private fun isPending(account: String, ref: MessageRef) = ref.messageId !in attempted &&
        (ref.labeled || processed == null || ProcessedMessages.key(account, ref.messageId) !in processed)

    /** Null when there is no usable cursor, or so much is new that the query should pick from it. */
    private suspend fun newSinceCursor(account: String, labelId: String?): Found? {
        val stored = sync?.historyId(account) ?: return null
        val changes = try {
            mail.changesSince(account, stored, labelId) ?: return null
        } catch (_: CursorExpired) {
            return null
        }
        if (changes.added.count { isPending(account, it) } > historyLimit) return null
        return Found(ScanSummary.Source.HISTORY, changes.added, changes.newCursor)
    }

    private suspend fun sweep(account: String, query: String, labelId: String?): Found {
        // Before the search, so mail arriving while it runs falls after the cursor.
        val cursor = mail.cursor(account)
        val labelled = if (labelId == null) emptyList()
        else mail.search(MailQuery(account, CandidateQuery.FLAGGED_LABEL_QUERY)).map { it.copy(labeled = true) }
        val refs = (labelled + mail.search(MailQuery(account, query))).distinctBy { it.messageId }
        return Found(ScanSummary.Source.CANDIDATE_QUERY, refs, cursor)
    }

    private suspend fun examine(
        account: String,
        source: ScanSummary.Source,
        refs: List<MessageRef>,
        labelId: String?,
        onProgress: (fetched: Int, total: Int) -> Unit,
    ): ScanSummary {
        val results = mutableListOf<MessageResult>()
        val failures = mutableListOf<String>()
        val settled = mutableListOf<String>()
        var unfetched = 0
        var failuresInARow = 0

        fun fail(ref: MessageRef, failure: Throwable) {
            failures += "${ref.messageId}: ${failure.message ?: failure::class.simpleName}"
            log?.record(
                ScanEvent.now(account, ref.messageId, null, ScanEvent.FAILED)
                    .copy(error = failure::class.simpleName)
            )
        }

        refs.forEachIndexed { position, ref ->
            onProgress(position + 1, refs.size)
            attempted += ref.messageId
            val key = ProcessedMessages.key(account, ref.messageId)
            val fetched = try {
                mail.fetch(ref)
            } catch (_: MessageGone) {
                settled += key
                return@forEachIndexed
            } catch (failure: Exception) {
                if (failure is CancellationException || failure is ReAuthRequired) throw failure
                if (++failuresInARow == UNREACHABLE_AFTER) throw failure
                unfetched++
                fail(ref, failure)
                return@forEachIndexed
            }
            failuresInARow = 0

            val labelled = ref.labeled || (labelId != null && labelId in fetched.labelIds)
            // Left unsettled: mail rescued from spam later is worth reading then.
            if (fetched.isSetAside && !labelled) return@forEachIndexed
            settled += key
            // A message that crashes the reader would crash it on every retry, so it is settled.
            try {
                results += read(account, ref, fetched, labelled)
            } catch (failure: Exception) {
                fail(ref, failure)
            } catch (failure: StackOverflowError) {
                fail(ref, failure)
            }
        }

        unfetchedThisRun += unfetched
        val productive = results.count { it.reservations.isNotEmpty() }
        return ScanSummary(
            account = account,
            source = source,
            enumerated = refs.size,
            fetched = refs.size,
            productive = productive,
            unreadable = results.size - productive,
            failures = failures,
            unfetched = unfetched,
            brokenDetectors = results.flatMap { it.brokenDetectors },
            reservations = results.flatMap { it.reservations },
            stubs = results.mapNotNull { it.stub },
            flagged = results.mapNotNullTo(LinkedHashSet()) { it.flaggedKey },
            commit = ScanCommit(processed = settled),
        )
    }

    private class MessageResult(
        val reservations: List<Reservation>,
        val stub: Reservation?,
        val flaggedKey: String?,
        val brokenDetectors: List<String>,
    )

    private fun read(account: String, ref: MessageRef, fetched: RawMail, labelled: Boolean): MessageResult {
        val raw = fetched.bytes
        corpus?.save(account, ref.messageId, raw)
        val readings = MimeDocument.parse(raw).messages().map { Reading(it, chain.run(it)) }
        val reservations = readings.flatMap { reading ->
            val origin = originOf(account, ref, reading.document)
            reading.extraction.reservations.map { Reservation.of(it, origin, providers, places) }
        }
        val failures = if (reservations.isEmpty()) readings.flatMap { it.extraction.failures } else emptyList()
        failures.forEach { queue?.save(it.detector, ref.messageId, raw) }

        // A forward's own cover note is rarely the travel mail; the message it carries is.
        val (likeliest, scored) = readings.map { it to score(it, reservations.size) }.maxBy { it.second.score }
        val document = likeliest.document
        // You labelled it, so it is travel and the scorer does not overrule you.
        val verdict = if (labelled) CandidateVerdict(0, listOf("labelled by you"), isCandidate = true) else scored
        val unread = reservations.isEmpty() && verdict.isCandidate
        if (unread && labelled) {
            // Kept so the next rule can be written from the bytes. A message that parsed
            // is already a booking, and other unread mail was admitted by the scorer.
            flaggedCorpus?.save(account, ref.messageId, raw)
        }

        log?.record(
            ScanEvent.now(
                account,
                ref.messageId,
                document.senderDomain,
                if (reservations.isEmpty()) ScanEvent.UNREADABLE else ScanEvent.PARSED,
            ).copy(
                layer = readings.firstNotNullOfOrNull { it.extraction.layer },
                reservations = reservations.size,
                types = reservations.map { it.type.wire }.distinct(),
                confidence = reservations.map { it.parsed.parseConfidence.wire }.distinct(),
                htmlParts = document.htmlParts.size,
                attachments = document.attachmentTypes.size,
                candidateScore = verdict.score,
                candidateReasons = verdict.reasons,
                brokenDetectors = failures.map { it.detector },
                attachmentTypes = document.attachmentTypes.distinct().sorted(),
            )
        )
        return MessageResult(
            reservations = reservations,
            stub = if (unread) Reservation.stub(originOf(account, ref, document), document.subject, providers) else null,
            flaggedKey = if (unread && labelled) ProcessedMessages.key(account, ref.messageId) else null,
            brokenDetectors = failures.map { it.detector },
        )
    }

    private class Reading(val document: MimeDocument, val extraction: Extraction)

    private fun originOf(account: String, ref: MessageRef, document: MimeDocument) =
        MessageOrigin(account, ref.messageId, document.date ?: Instant.EPOCH, document.senderDomain)

    private fun score(reading: Reading, extractedReservations: Int): CandidateVerdict {
        val document = reading.document
        return CandidateScorer.score(
            CandidateSignals(
                senderDomain = document.senderDomain,
                subject = document.subject,
                bodyText = document.searchableText(),
                hasUnparsedMarkup = reading.extraction.isEmpty && document.looksMarkedUp(),
                hasCalendarPart = document.calendarParts.isNotEmpty(),
                attachmentTypes = document.attachmentTypes,
                extractedReservations = extractedReservations,
            ),
            CandidateQuery.vendorDomains.toSet(),
        )
    }

    private companion object {
        /** Fetches that fail back to back mean the mailbox is out of reach, not the messages. */
        const val UNREACHABLE_AFTER = 3
    }
}

data class ScanTotals(
    val passes: Int = 0,
    val fetched: Int = 0,
    val productive: Int = 0,
    val unfetched: Int = 0,
) {
    operator fun plus(pass: ScanSummary) = ScanTotals(
        passes + 1, fetched + pass.fetched, productive + pass.productive, unfetched + pass.unfetched,
    )
}
