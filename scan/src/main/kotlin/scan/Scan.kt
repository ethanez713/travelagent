package scan

import extract.ExtractorChain
import extract.MimeDocument
import ledger.CandidateQuery
import ledger.CandidateScorer
import ledger.CandidateSignals
import ledger.CursorExpired
import ledger.MailQuery
import ledger.MailSource
import ledger.MessageOrigin
import ledger.MessageRef
import ledger.PlaceDirectory
import ledger.ProviderDirectory
import ledger.Reservation
import java.time.Instant

data class ScanSummary(
    val account: String,
    val enumerated: Int,
    val fetched: Int,
    /** Messages that yielded at least one reservation. */
    val productive: Int,
    /**
     * Messages that looked like travel and yielded nothing. Reported ledger-wide and never per
     * trip: a stub's only date is when the mail arrived, so scoring it against a trip window
     * would file a flight booked in March under March (SPEC.md §04).
     */
    val unreadable: Int,
    val failures: List<String>,
    /** Detectors that recognised a message and read nothing from it — a rule has broken. */
    val brokenDetectors: List<String> = emptyList(),
    /** Messages skipped because an earlier scan already ingested them. */
    val alreadySeen: Int = 0,
    /** Whether this ran over the label queue, where your labelling outranks the scorer. */
    val manualQueue: Boolean = false,
    val reservations: List<Reservation>,
    /** Stub rows for messages that scored as travel and yielded nothing (SPEC.md §04). */
    val stubs: List<Reservation> = emptyList(),
    /** Message ids looked at this run, so a stub the scorer no longer wants can be retired. */
    val examined: Set<String> = emptySet(),
    /** True when this run consumed `history.list` rather than the candidate query. */
    val incremental: Boolean = false,
)

class Scanner(
    private val mail: MailSource,
    private val chain: ExtractorChain = ExtractorChain.phase1(),
    private val providers: ProviderDirectory = ProviderDirectory.builtIn,
    private val places: PlaceDirectory = PlaceDirectory.airports,
    private val log: ScanLog? = null,
    private val processed: ProcessedMessages? = null,
    private val queue: ParseQueue? = null,
    private val corpus: RawCorpus? = null,
    private val sync: SyncState? = null,
) {

    suspend fun scan(
        account: String,
        query: String,
        maxMessages: Int,
        /**
         * You labelled it, so it is travel and the scorer does not overrule you — and an
         * earlier scan having already looked at it does not skip it. Under `gmail.readonly`
         * the label cannot be cleared, so without both, labelling a message the scan has
         * already seen and scored low achieves nothing at all (SPEC.md §04).
         */
        manualQueue: Boolean = false,
        incremental: Boolean = true,
        onProgress: (fetched: Int, total: Int) -> Unit = { _, _ -> },
    ): ScanSummary {
        if (incremental && !manualQueue) {
            incrementalScan(account, maxMessages, onProgress)?.let { return it }
        }
        val found = mail.search(MailQuery(account, query, maxResults = maxMessages))
        val refs = if (manualQueue) found else found.filter {
            processed == null || ProcessedMessages.key(account, it.messageId) !in processed
        }
        val summary = examine(
            account, refs, enumerated = found.size, alreadySeen = found.size - refs.size,
            manualQueue = manualQueue, onProgress = onProgress,
        )
        mail.cursor(account)?.let { sync?.record(account, it) }
        return summary
    }

    private suspend fun incrementalScan(
        account: String,
        maxMessages: Int,
        onProgress: (fetched: Int, total: Int) -> Unit,
    ): ScanSummary? {
        val state = sync ?: return null
        val stored = state.historyId(account) ?: return null
        val changes = try {
            mail.changesSince(account, stored) ?: return null
        } catch (_: CursorExpired) {
            return null
        }
        val refs = changes.added.filter {
            processed == null || ProcessedMessages.key(account, it.messageId) !in processed
        }.take(maxMessages)
        val summary = examine(
            account, refs, enumerated = changes.added.size,
            alreadySeen = changes.added.size - refs.size,
            manualQueue = false, onProgress = onProgress,
        )
        state.record(account, changes.newCursor)
        return summary.copy(incremental = true)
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
        onProgress: (fetched: Int, total: Int) -> Unit = { _, _ -> },
    ): ScanSummary {
        val refs = messageIds.take(maxMessages).map { MessageRef(account, it) }
        return examine(
            account, refs, enumerated = messageIds.size, alreadySeen = 0,
            manualQueue = false, onProgress = onProgress,
        )
    }

    private suspend fun examine(
        account: String,
        refs: List<MessageRef>,
        enumerated: Int,
        alreadySeen: Int,
        manualQueue: Boolean,
        onProgress: (fetched: Int, total: Int) -> Unit,
    ): ScanSummary {
        var productive = 0
        val failures = mutableListOf<String>()
        val reservations = mutableListOf<Reservation>()
        val stubs = mutableListOf<Reservation>()
        val broken = mutableListOf<String>()

        refs.forEachIndexed { position, ref ->
            onProgress(position + 1, refs.size)
            val parsed = runCatching { extract(account, ref, stubs, broken, manualQueue) }.getOrElse { failure ->
                failures += "${ref.messageId}: ${failure.message ?: failure::class.simpleName}"
                log?.record(
                    ScanEvent.now(account, ref.messageId, null, ScanEvent.FAILED)
                        .copy(error = failure::class.simpleName)
                )
                emptyList()
            }
            if (parsed.isNotEmpty()) productive++
            reservations += parsed
            processed?.record(ProcessedMessages.key(account, ref.messageId))
        }

        return ScanSummary(
            account = account,
            enumerated = enumerated,
            fetched = refs.size,
            productive = productive,
            unreadable = refs.size - productive - failures.size,
            failures = failures,
            brokenDetectors = broken,
            alreadySeen = alreadySeen,
            manualQueue = manualQueue,
            reservations = reservations,
            stubs = stubs,
            examined = refs.map { it.messageId }.toSet(),
        )
    }

    private suspend fun extract(
        account: String,
        ref: MessageRef,
        stubs: MutableList<Reservation>,
        broken: MutableList<String>,
        manualQueue: Boolean,
    ): List<Reservation> {
        val raw = mail.fetchRaw(ref)
        corpus?.save(account, ref.messageId, raw)
        val document = MimeDocument.parse(raw)
        val origin = MessageOrigin(
            account, ref.messageId, document.date ?: Instant.EPOCH, document.senderDomain,
        )
        val extraction = chain.run(document)
        val reservations = extraction.reservations.map { Reservation.of(it, origin, providers, places) }

        extraction.failures.forEach { failure ->
            broken += failure.detector
            queue?.save(failure.detector, ref.messageId, raw)
        }

        val verdict = CandidateScorer.score(
            CandidateSignals(
                senderDomain = document.senderDomain,
                subject = document.subject,
                bodyText = document.searchableText(),
                hasUnparsedMarkup = extraction.isEmpty && document.looksMarkedUp(),
                hasCalendarPart = document.calendarParts.isNotEmpty(),
                attachmentTypes = document.attachments.map { it.mimeType },
                extractedReservations = reservations.size,
            ),
            CandidateQuery.vendorDomains.toSet(),
        )
        if (reservations.isEmpty() && (manualQueue || verdict.isCandidate)) {
            stubs += Reservation.stub(origin, document.subject, providers)
        }

        log?.record(
            ScanEvent.now(
                account,
                ref.messageId,
                document.senderDomain,
                if (reservations.isEmpty()) ScanEvent.UNREADABLE else ScanEvent.PARSED,
            ).copy(
                layer = extraction.layer,
                reservations = reservations.size,
                types = reservations.map { it.type.wire }.distinct(),
                confidence = reservations.map { it.parsed.parseConfidence.wire }.distinct(),
                htmlParts = document.htmlParts.size,
                attachments = document.attachments.size,
                candidateScore = verdict.score,
                candidateReasons = verdict.reasons,
                brokenDetectors = extraction.failures.map { it.detector },
                attachmentTypes = document.attachments.map { it.mimeType }.distinct().sorted(),
            )
        )
        return reservations
    }
}
