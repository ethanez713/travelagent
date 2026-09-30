package cli

import extract.ExtractorChain
import extract.MimeDocument
import google.GmailApiSource
import google.GoogleApis
import google.LedgerHandle
import google.LedgerSheet
import kotlinx.coroutines.runBlocking
import ledger.CandidateQuery
import ledger.Ingest
import ledger.MessageOrigin
import ledger.PlaceDirectory
import ledger.ProviderDirectory
import ledger.ReviewQueue
import ledger.Reservation
import ledger.Trip
import ledger.TriageState
import ledger.TripAttachment
import okhttp3.OkHttpClient
import scan.CorpusMail
import scan.ParseQueue
import scan.ProcessedMessages
import scan.RawCorpus
import scan.ScanLog
import scan.ScanSummary
import scan.Scanner
import scan.SyncState
import java.io.File
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import kotlin.system.exitProcess

private const val USAGE = """
Trip Ledger — Phase 1 harness (SPEC.md §07)

  auth     [--account <email>]  Consent one Google account and store its refresh token
  accounts                      List the accounts already authorised
  scan     [options]            Read mail, extract reservations, write them to the ledger
  rescan   [options]            Re-read only the messages an earlier scan could not read,
                                so a newly written L5 rule applies to mail already seen
  status   [--all]              Read the ledger and report trip readiness
  review                        Read the ledger and report what is waiting on you
  parse    <file.eml>...        Run the extractor on saved mail. No credentials, no network.
  classify <records.jsonl>      Score {from, subject} records to tune the candidate threshold.

Options for scan
  --account <email>             Which authorised account (default: the only one)
  --months <n>                  How far back to look (default: 12)
  --max-messages <n>            Cap on messages fetched this run (default: 200)
  --label                       Read the TripLedger/inbox label instead of the structural query.
                                Labelling a message is an instruction, so every message it
                                returns becomes a row whatever the scorer makes of it, and
                                having been scanned before does not skip it.
  --attachments                 Also fetch every message carrying a file. Costs 20 quota units
                                each and nothing before L3 can read them.
  --rescan                      Re-fetch every message the query matches, ingested or not.
                                To re-read only what went unread, use the `rescan` command.
  --from-corpus [<dir>]         Replay mail saved by --dump instead of querying Gmail.
                                Offline and repeatable; the ledger is still written.
  --rebuild                     Replace the Reservations rows rather than merging into them.
                                Refuses if any row has been triaged.
  --dump [<dir>]                Also write every message fetched, as raw MIME, to <dir>
                                (default corpus/). One scan then serves every later test
                                offline. Whole emails: 0600, gitignored, never reported.
  --dry-run                     Parse and report, but write nothing to the ledger

Credentials live in .secrets/client_secret.json — a Desktop OAuth client downloaded
from your Google Cloud project, with the client published In production.
"""

fun main(argv: Array<String>) {
    val args = Args(argv.toList())
    try {
        when (args.command) {
            "auth" -> auth(args)
            "accounts" -> accounts()
            "scan" -> scan(args)
            "rescan" -> rescan(args)
            "status" -> status(args)
            "review" -> review(args)
            "parse" -> parse(args)
            "classify" -> Classify.run(
                File(args.positional.firstOrNull() ?: error("usage: classify <records.jsonl>")),
                showTop = args.int("top", 15),
            )
            "help", "--help", "-h" -> println(USAGE.trim())
            else -> {
                System.err.println("unknown command '${args.command}'")
                println(USAGE.trim())
                exitProcess(2)
            }
        }
    } catch (failure: ReAuthRequired) {
        System.err.println("Re-consent needed: ${failure.message}")
        System.err.println("Run `auth` again. Google revokes a refresh token after six months of")
        System.err.println("non-use and on a password change, so this is routine rather than a fault.")
        exitProcess(3)
    } catch (failure: Exception) {
        System.err.println("${failure::class.simpleName}: ${failure.message}")
        exitProcess(1)
    }
}

// --- wiring -----------------------------------------------------------------------------------

private val secrets = Secrets(Path.of(".secrets"))
private val plainHttp = OkHttpClient()

private fun requireClient() = secrets.clientOrNull()
    ?: error("no ${secrets.clientSecretPath}. Download a Desktop OAuth client from your Google " +
        "Cloud project and save it there.")

private class Session(val email: String, val apis: GoogleApis)

private fun session(requestedAccount: String?): Session {
    val client = requireClient()
    val stored = secrets.tokens()
    val email = requestedAccount ?: stored.keys.singleOrNull() ?: error(
        if (stored.isEmpty()) "no authorised accounts. Run `auth` first."
        else "several accounts are authorised; pass --account <email>"
    )
    val token = stored[email] ?: error("$email is not authorised. Run `auth`.")
    return Session(email, GoogleApis(RefreshingTokens(client, plainHttp, token.refreshToken)))
}

// --- commands ---------------------------------------------------------------------------------

private fun auth(args: Args) {
    val client = requireClient()
    println("Opening Google's consent screen. Scopes: ${OAuth.SCOPES.joinToString(", ")}")
    println("An unverified app warning is expected — see SPEC.md §00.")

    val response = OAuth.consent(client, plainHttp, ::openBrowser)
    val refreshToken = response.refreshToken
        ?: error("Google returned no refresh token. Revoke this app at " +
            "https://myaccount.google.com/permissions and run `auth` again.")

    /*
     * The browser round trip is the expensive half and it is already spent, so the account
     * address is looked up best-effort: an unenabled Gmail API must not cost a second consent.
     */
    val apis = GoogleApis(RefreshingTokens(client, plainHttp, refreshToken))
    val email = args.option("account")
        ?: runCatching { runBlocking { apis.gmail.profile().emailAddress } }.getOrElse { failure ->
            System.err.println("Could not read the account address: ${failure.message}")
            System.err.println("Storing the token anyway. Re-run with --account <email> to name it.")
            "pending-${System.currentTimeMillis()}"
        }

    val tokens = secrets.tokens()
    tokens[email] = StoredToken(refreshToken, response.scope.split(" ").filter(String::isNotBlank))
    secrets.saveTokens(tokens)
    println("Authorised $email. Refresh token stored in .secrets/tokens.json (0600).")
}

private fun accounts() {
    val stored = secrets.tokens()
    if (stored.isEmpty()) println("No authorised accounts. Run `auth`.")
    else stored.forEach { (email, token) -> println("$email  ${token.scopes.joinToString(" ")}") }
}

private fun scan(args: Args) = runBlocking {
    val session = session(args.option("account"))
    val query = if (args.flag("label")) CandidateQuery.forLabel()
    else CandidateQuery.forWindow(args.int("months", 12), withAttachments = args.flag("attachments"))

    // --dry-run promises the ledger is untouched, and opening it creates the file and seeds
    // `Providers`. So the dry run normalises against the built-ins and says which it used.
    val ledger = if (args.flag("dry-run")) null else LedgerSheet(session.apis.sheets, session.apis.drive)
    val handle = ledger?.openOrCreate()
    if (handle?.created == true) println("Created the ledger: ${handle.url}")
    val directories = directories(ledger, handle)

    println("Query  $query")
    announce(directories, ledger)
    val corpus = corpus(args)
    val replay = replay(args, session.email)
    val incremental = !args.flag("rescan") && replay == null && !args.flag("label")
    val summary = scanner(session, directories, !args.flag("rescan") && replay == null, corpus, replay).scan(
        account = session.email,
        query = query,
        maxMessages = args.int("max-messages", 200),
        manualQueue = args.flag("label"),
        incremental = incremental,
        onProgress = ::progress,
    )
    finish(summary, ledger, handle, rebuild = args.flag("rebuild"))
}

/**
 * The messages an earlier scan saw and could not read, addressed by id. A newly written L5 rule
 * is retroactive only if something re-runs it over them, and the candidate query cannot do that
 * without also re-fetching every message that already parsed — twenty quota units each.
 */
private fun rescan(args: Args) = runBlocking {
    val session = session(args.option("account"))
    val log = ScanLog(ScanLog.DEFAULT_PATH)
    val pending = log.unreadable(session.email)
    if (pending.isEmpty()) {
        println("Nothing to rescan: ${ScanLog.DEFAULT_PATH} records no message that went unread.")
        return@runBlocking
    }

    val ledger = if (args.flag("dry-run")) null else LedgerSheet(session.apis.sheets, session.apis.drive)
    val handle = ledger?.openOrCreate()
    val directories = directories(ledger, handle)

    println("Rescan ${pending.size} message(s) an earlier scan could not read")
    announce(directories, ledger)
    val corpus = corpus(args)
    val summary = scanner(session, directories, skipProcessed = false, corpus = corpus).rescan(
        account = session.email,
        messageIds = pending,
        maxMessages = args.int("max-messages", 200),
        onProgress = ::progress,
    )
    finish(summary, ledger, handle)
}

private class Directories(val providers: ProviderDirectory, val places: PlaceDirectory)

private suspend fun directories(ledger: LedgerSheet?, handle: LedgerHandle?) =
    if (ledger != null && handle != null)
        Directories(ledger.readProviders(handle), ledger.readPlaces(handle))
    else Directories(ProviderDirectory.builtIn, PlaceDirectory.airports)

private fun scanner(
    session: Session,
    directories: Directories,
    skipProcessed: Boolean,
    corpus: RawCorpus? = null,
    mail: ledger.MailSource? = null,
) = Scanner(
    mail ?: GmailApiSource(session.apis.gmail),
    ExtractorChain.phase1(),
    directories.providers,
    directories.places,
    ScanLog(ScanLog.DEFAULT_PATH),
    if (skipProcessed) ProcessedMessages(ProcessedMessages.DEFAULT_PATH) else null,
    ParseQueue(ParseQueue.DEFAULT_PATH),
    corpus,
    SyncState(SyncState.DEFAULT_PATH),
)

/**
 * `--from-corpus` replays saved mail instead of querying Gmail. Nothing is skipped as already
 * seen: a replay exists to re-derive the ledger from the same messages, which is the one case
 * where having ingested them before is not a reason to stop.
 */
private fun replay(args: Args, account: String): CorpusMail? {
    if (!args.flag("from-corpus") && args.option("from-corpus") == null) return null
    val path = args.option("from-corpus")?.let { java.nio.file.Path.of(it) } ?: RawCorpus.DEFAULT_PATH
    println("Replay $path  (saved mail; the candidate query is not re-applied)")
    return CorpusMail(path, account)
}

/** `--dump` with no value writes to the default directory; `--dump <dir>` names another. */
private fun corpus(args: Args): RawCorpus? {
    if (!args.flag("dump") && args.option("dump") == null) return null
    val path = args.option("dump")?.let { java.nio.file.Path.of(it) } ?: RawCorpus.DEFAULT_PATH
    println("Corpus $path  (whole messages, 0600 — gitignored)")
    return RawCorpus(path)
}

private fun announce(directories: Directories, ledger: LedgerSheet?) {
    val source = if (ledger == null) "built-in" else "the ledger"
    println("Log    ${ScanLog.DEFAULT_PATH}")
    println("Vendors ${directories.providers.providers.size} and " +
        "${directories.places.places.size} place(s), from $source")
}

private fun progress(fetched: Int, total: Int) {
    if (fetched % 25 == 0 || fetched == total) print("\r  fetched $fetched/$total")
}

private suspend fun finish(
    summary: ScanSummary,
    ledger: LedgerSheet?,
    handle: LedgerHandle?,
    rebuild: Boolean = false,
) {
    println()
    println()
    print(Report.scan(summary))
    println()

    if (ledger == null || handle == null) {
        summary.reservations.forEach { println("  ${it.naturalKeys.first()}  ${it.title}") }
        println()
        println("--dry-run: nothing was written to the ledger.")
        return
    }

    val onSheet = ledger.readReservations(handle)
    val trips = ledger.readTrips(handle)

    /*
     * `--rebuild` treats the tab as what it is — wholly derived — and replaces it rather than
     * merging into it. It exists because a bad key set is not self-healing: rows carry the keys
     * of everything they have ever matched, so once two rows are wrongly one, every later scan
     * maps onto the wrong row and confirms the error.
     *
     * It refuses the moment any row carries a ruling, because that is the one thing in this tab
     * a person put there and the one thing no replay can regenerate.
     */
    val existing = if (rebuild) {
        val ruled = onSheet.filterNot { it.triageState == TriageState.UNTRIAGED }
        check(ruled.isEmpty()) {
            "--rebuild would discard ${ruled.size} row(s) you have triaged. It only runs on a " +
                "tab that is entirely untriaged."
        }
        println("  --rebuild: replacing ${onSheet.size} derived row(s)")
        emptyList()
    } else {
        onSheet
    }

    /*
     * A stub is the scorer's opinion about a message, so it is recomputed rather than
     * accumulated: when the scorer stops wanting a message it has looked at again, the stub
     * goes. Without this a tuning change leaves every row the old weights produced in place
     * forever, and the queue stops meaning anything.
     *
     * Two things are never dropped. A stub you have triaged is your ruling, not the scorer's
     * — §04 keeps a rejected row precisely so the next sync cannot re-create it. And a stub
     * for a message this scan did not look at is simply unexamined, not retired.
     */
    val stillWanted = summary.stubs.flatMap { it.naturalKeys }.toSet()
    val retained = existing.filterNot { row ->
        row.isUnreviewedStub &&
            row.origin?.messageId in summary.examined &&
            row.naturalKeys.none { it in stillWanted }
    }
    val retired = existing.size - retained.size

    val ingested = Ingest.run(retained, summary.reservations + summary.stubs)
    val merged = TripAttachment.attach(ingested.reservations, trips)
    ledger.writeReservations(handle, merged, previousRowCount = onSheet.size)

    val untriaged = merged.count { it.triageState == TriageState.UNTRIAGED }
    println("Ledger  ${handle.url}")
    val added = ingested.createdIds.size
    println("  ${merged.size} row(s): ${merged.size - added} carried over, $added added this scan")
    if (ingested.collapsed > 0) {
        println("  ${ingested.collapsed} row(s) folded together: one booking the tool had written twice")
    }
    println("  ${summary.stubs.size} scored as travel but could not be read — filed untriaged")
    if (retired > 0) println("  $retired stale stub(s) retired: the scorer no longer wants them")
    println("  $untriaged row(s) awaiting triage")
    if (ingested.candidates.isNotEmpty()) {
        println("  ${ingested.candidates.size} merge candidate(s) raised and not written:")
        ingested.candidates.forEach { println("    ${it.reason.wire}: ${it.evidence}") }
    }
    println()
    print(Report.ledger(trips, merged, summary.unreadable, LocalDate.now(), includePast = false))
}

private fun status(args: Args) = runBlocking {
    val session = session(args.option("account"))
    val ledger = LedgerSheet(session.apis.sheets, session.apis.drive)
    val handle = ledger.openOrCreate()

    val trips = ledger.readTrips(handle)
    val reservations = reattach(ledger, handle, ledger.readReservations(handle), trips)

    println("Ledger  ${handle.url}")
    println()
    print(Report.ledger(trips, reservations, null, LocalDate.now(), args.flag("all")))
}

private fun review(args: Args) = runBlocking {
    val session = session(args.option("account"))
    val ledger = LedgerSheet(session.apis.sheets, session.apis.drive)
    val handle = ledger.openOrCreate()

    println("Ledger  ${handle.url}")
    println()
    print(Report.review(
        ReviewQueue.of(ledger.readReservations(handle)),
        ledger.readProviders(handle),
    ))
}

/**
 * Attachment is derived by date overlap, so it is recomputed on read rather than trusted from
 * the sheet. The stored `trip_name` is only as fresh as the scan that wrote it, and the first
 * run necessarily scans before any trip exists — so trusting it means a trip added afterwards
 * never picks up a single reservation.
 */
private suspend fun reattach(
    ledger: LedgerSheet,
    handle: LedgerHandle,
    reservations: List<Reservation>,
    trips: List<Trip>,
): List<Reservation> {
    val attached = TripAttachment.attach(reservations, trips)
    if (attached != reservations) {
        ledger.writeReservations(handle, attached, previousRowCount = reservations.size)
    }
    return attached
}

/** Offline: the whole extractor exercised against saved mail, with no credentials in play. */
private fun parse(args: Args) {
    if (args.positional.isEmpty()) error("usage: parse <file.eml>...")
    val chain = ExtractorChain.phase1()

    args.positional.forEach { path ->
        val file = File(path)
        val document = MimeDocument.parse(file.readBytes())
        val extraction = chain.run(document)
        println("${file.name}  ${document.from}  ${document.subject}")
        if (extraction.isEmpty) {
            println("  nothing extracted")
        } else {
            val origin = MessageOrigin(
                "offline", file.name, document.date ?: Instant.EPOCH, document.senderDomain,
            )
            extraction.reservations
                .map { Reservation.of(it, origin) }
                .forEach { println("  [${extraction.layer}] ${it.naturalKeys.joinToString("  ")}\n      ${it.title}  ${it.start?.render()}") }
        }
        println()
    }
}

private fun openBrowser(url: String) {
    println()
    println("If a browser does not open, visit this URL:")
    println(url)
    println()
    listOf("wslview", "xdg-open", "open").firstNotNullOfOrNull { launcher ->
        runCatching { ProcessBuilder(launcher, url).start() }.getOrNull()
    }
}
