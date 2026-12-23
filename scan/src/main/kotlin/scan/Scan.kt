package scan

import extract.Extraction
import extract.ExtractorChain
import extract.MimeDocument
import ledger.CandidateQuery
import ledger.CandidateScorer
import ledger.CandidateSignals
import ledger.CandidateVerdict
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
     * would file a flight booked in March under March.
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
    /** Stub rows for messages that scored as travel and yielded nothing. */
    val stubs: List<Reservation> = emptyList(),
    /** `account|messageId` keys you labelled that no rule could parse. */
    val flagged: Set<String> = emptySet(),
    /** Message ids looked at this run, so a stub the scorer no longer wants can be retired. */
    val examined: Set<String> = emptySet(),
    /** True when this run consumed `history.list` rather than the candidate query. */
    val incremental: Boolean = false,
)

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
) {

    suspend fun scan(
        account: String,
        query: String,
        maxMessages: Int,
        /**
         * You labelled it, so it is travel and the scorer does not overrule you — and an
         * earlier scan having already looked at it does not skip it. Under `gmail.readonly`
         * the label cannot be cleared, so without both, labelling a message the scan has
         * already seen and scored low achieves nothing at all.
         */
        manualQueue: Boolean = false,
        incremental: Boolean = true,
        onProgress: (fetched: Int, total: Int) -> Unit = { _, _ -> },
    ): ScanSummary {
        val labelId = flaggedLabelId()
        if (incremental && !manualQueue) {
            incrementalScan(account, maxMessages, labelId, onProgress)?.let { return it }
        }
        val found = mail.search(MailQuery(account, query, maxResults = maxMessages))
        val refs = if (manualQueue) found else found.filter {
            processed == null || ProcessedMessages.key(account, it.messageId) !in processed
        }
        val summary = examine(
            account, refs, enumerated = found.size, alreadySeen = found.size - refs.size,
            manualQueue = manualQueue, labelId = labelId, onProgress = onProgress,
        )
        mail.cursor(account)?.let { sync?.record(account, it) }
        return summary
    }

    private suspend fun flaggedLabelId(): String? = mail.labelId(CandidateQuery.FLAGGED_LABEL_NAME)

    private suspend fun incrementalScan(
        account: String,
        maxMessages: Int,
        labelId: String?,
        onProgress: (fetched: Int, total: Int) -> Unit,
    ): ScanSummary? {
        val state = sync ?: return null
        val stored = state.historyId(account) ?: return null
        val changes = try {
            mail.changesSince(account, stored, labelId) ?: return null
        } catch (_: CursorExpired) {
            return null
        }
        val kept = changes.added.filter { ref ->
            // Labelled after a scan that already scored it low: the processed set would hide
            // the one message the label exists to recover.
            ref.labeled || processed == null || ProcessedMessages.key(account, ref.messageId) !in processed
        }
        // Label-driven ids are appended after messagesAdded, so a full page would drop them
        // first. The label is the message you asked for; it takes a slot ahead of the rest.
        val (labeled, rest) = kept.partition { it.labeled }
        val refs = (labeled + rest).take(maxMessages)
        val summary = examine(
            account, refs, enumerated = changes.added.size,
            alreadySeen = changes.added.size - refs.size,
            manualQueue = false, labelId = labelId, onProgress = onProgress,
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
            manualQueue = false, labelId = flaggedLabelId(), onProgress = onProgress,
        )
    }

    private suspend fun examine(
        account: String,
        refs: List<MessageRef>,
        enumerated: Int,
        alreadySeen: Int,
        manualQueue: Boolean,
        labelId: String?,
        onProgress: (fetched: Int, total: Int) -> Unit,
    ): ScanSummary {
        var productive = 0
        val failures = mutableListOf<String>()
        val reservations = mutableListOf<Reservation>()
        val stubs = mutableListOf<Reservation>()
        val broken = mutableListOf<String>()
        val flagged = mutableSetOf<String>()

        refs.forEachIndexed { position, ref ->
            onProgress(position + 1, refs.size)
            val parsed = runCatching {
                extract(account, ref, stubs, broken, manualQueue, labelId, flagged)
            }.getOrElse { failure ->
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
            flagged = flagged,
            examined = refs.map { it.messageId }.toSet(),
        )
    }

    private suspend fun extract(
        account: String,
        ref: MessageRef,
        stubs: MutableList<Reservation>,
        broken: MutableList<String>,
        manualQueue: Boolean,
        labelId: String?,
        flagged: MutableSet<String>,
    ): List<Reservation> {
        val fetched = mail.fetch(ref)
        val raw = fetched.bytes
        corpus?.save(account, ref.messageId, raw)
        val readings = MimeDocument.parse(raw).messages().map { Reading(it, chain.run(it)) }
        val reservations = readings.flatMap { reading ->
            val origin = originOf(account, ref, reading.document)
            reading.extraction.reservations.map { Reservation.of(it, origin, providers, places) }
        }
        val failures = if (reservations.isEmpty()) readings.flatMap { it.extraction.failures } else emptyList()

        failures.forEach { failure ->
            broken += failure.detector
            queue?.save(failure.detector, ref.messageId, raw)
        }

        val carriesLabel = labelId != null && (ref.labeled || labelId in fetched.labelIds)
        // A forward's own cover note is rarely the travel mail; the message it carries is.
        val (likeliest, scored) = readings.map { it to score(it, reservations.size) }.maxBy { it.second.score }
        val document = likeliest.document
        val verdict =
            if (carriesLabel) CandidateVerdict(0, listOf("labelled by you"), isCandidate = true) else scored
        if (reservations.isEmpty() && (manualQueue || verdict.isCandidate)) {
            if (carriesLabel) {
                // Kept so the next rule can be written from the bytes. A message that parsed
                // is already a booking, and other unread mail was admitted by the scorer.
                flaggedCorpus?.save(account, ref.messageId, raw)
                flagged += "$account|${ref.messageId}"
            }
            stubs += Reservation.stub(originOf(account, ref, document), document.subject, providers)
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
        return reservations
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
}
