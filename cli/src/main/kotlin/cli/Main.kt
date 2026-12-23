package cli

import extract.Extraction
import extract.ExtractorChain
import extract.MimeDocument
import google.GmailApiSource
import google.GoogleApis
import kotlinx.coroutines.runBlocking
import ledger.Absorb
import ledger.Actions
import ledger.CandidateQuery
import ledger.Dashboard
import ledger.Ledger
import ledger.MailSource
import ledger.MessageOrigin
import ledger.PlaceDirectory
import ledger.ProviderDirectory
import ledger.ReAuthRequired
import ledger.Region
import ledger.Reservation
import ledger.UnreadMail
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
Trip Ledger — dev harness

  auth       [--account <email>]  Consent one Google account and store its refresh token
  accounts                        List the accounts already authorised
  scan       [options]            Read mail, extract reservations, absorb them into data/ledger.json
  rescan     [options]            Re-read unread travel mail, so a newly written L5 rule applies
                                  to messages an earlier scan could not read
  dashboard  [--today YYYY-MM-DD] Print the trips, the inbox and what is still missing
  parse      <file.eml>...        Run the extractor on saved mail. No credentials, no network.
             [--shape]            Print only sender domain, masked subject and which layer knew it
  classify   <records.jsonl>      Score {from, subject} records to tune the candidate threshold.

Options for scan
  --account <email>             Which authorised account (default: the only one)
  --months <n>                  How far back to look (default: 12)
  --max-messages <n>            Cap on messages fetched this run (default: 200)
  --today YYYY-MM-DD            The day absorb treats as today (default: today). dashboard too.
  --home CODE,…                 Home places, comma-separated. Sets settings.homePlaces.
  --regions "Name=A,B;…"        Places you move between without booking. Sets settings.regions.
  --rescan                      Re-fetch every message the query matches, ingested or not.
                                To re-read only unread travel mail, use the `rescan` command.
  --from-corpus [<dir>]         Replay mail saved by --dump instead of querying Gmail.
                                Offline and repeatable; the ledger is still written.
  --dump [<dir>]                Also write every message fetched, as raw MIME, to <dir>
                                (default corpus/). One scan then serves every later test
                                offline. Whole emails: 0600, gitignored, never reported.
  --dry-run                     Parse and report, but write nothing to the ledger and leave
                                every message to be read by the next scan

Mail you labelled "Trip Ledger" in Gmail is always read, whatever the scorer makes of it.

Credentials live in .secrets/client_secret.json — a Desktop OAuth client downloaded
from your Google Cloud project, with the client published In production.
"""

fun main(argv: Array<String>) {
    try {
        val args = Args(argv.toList())
        if (args.command in setOf("help", "--help", "-h") || args.flag("help")) {
            println(USAGE.trim())
            return
        }
        when (args.command) {
            "auth" -> auth(args)
            "accounts" -> accounts()
            "scan" -> scan(args)
            "rescan" -> rescan(args)
            "dashboard" -> dashboard(args)
            "parse" -> parse(args)
            "classify" -> Classify.run(
                File(args.positional.firstOrNull() ?: throw UsageError("usage: classify <records.jsonl>")),
                showTop = args.int("top", 15),
            )
            else -> {
                throw UsageError("unknown command '${args.command}'")
            }
        }
    } catch (failure: UsageError) {
        System.err.println("${failure.message}. Run `help` for the options.")
        exitProcess(2)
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

private fun accountNamedIn(args: Args): String {
    val stored = secrets.tokens()
    return args.option("account") ?: stored.keys.singleOrNull() ?: error(
        if (stored.isEmpty()) "no authorised accounts. Run `auth` first, or pass --account <email> to a replay."
        else "several accounts are authorised; pass --account <email>"
    )
}

private fun session(args: Args): Session {
    val client = requireClient()
    val email = accountNamedIn(args)
    val token = secrets.tokens()[email] ?: error("$email is not authorised. Run `auth`.")
    return Session(email, GoogleApis(RefreshingTokens(client, plainHttp, token.refreshToken)))
}

// --- commands ---------------------------------------------------------------------------------

private fun auth(args: Args) {
    val client = requireClient()
    println("Opening Google's consent screen. Scopes: ${OAuth.SCOPES.joinToString(", ")}")
    println("An unverified app warning is expected; the client is unverified by design.")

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
    val months = args.int("months", 12)
    val maxMessages = args.int("max-messages", 200)
    val file = LedgerFile()
    val ledger = withHome(file.load(), args)
    val corpus = corpus(args)
    val replay = replay(args)
    val account: String
    val scanner: Scanner
    if (replay != null) {
        account = accountNamedIn(args)
        scanner = scanner(CorpusMail(replay, account), corpus = corpus)
    } else {
        val session = session(args)
        account = session.email
        scanner = scanner(
            GmailApiSource(session.apis.gmail),
            corpus = corpus,
            processed = ProcessedMessages(ProcessedMessages.DEFAULT_PATH).takeUnless { args.flag("rescan") },
            sync = SyncState(SyncState.DEFAULT_PATH),
        )
    }

    val query = CandidateQuery.forWindow(months)
    println("Query  $query")
    announce()
    val summary = scanner.scan(
        account = account,
        query = query,
        maxMessages = if (replay != null) Int.MAX_VALUE else maxMessages,
        incremental = !args.flag("rescan") && replay == null,
        onProgress = ::progress,
    )
    finish(scanner, summary, file, ledger, args)
}

/**
 * The messages sitting in unread travel mail, addressed by id. A newly written L5 rule is
 * retroactive only if something re-runs it over them, and the candidate query cannot do that
 * without also re-fetching every message that already parsed.
 */
private fun rescan(args: Args) = runBlocking {
    val session = session(args)
    val file = LedgerFile()
    val ledger = withHome(file.load(), args)
    val pending = newUnreadIds(ledger, session.email)
    if (pending.isEmpty()) {
        println("Nothing to rescan: ${file.path} has no new unread travel mail for ${session.email}.")
        return@runBlocking
    }

    println("Rescan ${pending.size} message(s) of unread travel mail")
    announce()
    val scanner = scanner(GmailApiSource(session.apis.gmail), corpus = corpus(args))
    val summary = scanner.rescan(
        account = session.email,
        messageIds = pending,
        maxMessages = args.int("max-messages", 200),
        onProgress = ::progress,
    )
    finish(scanner, summary, file, ledger, args)
}

private fun dashboard(args: Args) {
    val ledger = LedgerFile().load()
    val view = Dashboard.of(ledger, today(args), PlaceDirectory.airports)
    print(Report.dashboard(ledger, view))
}

private fun scanner(
    mail: MailSource,
    corpus: RawCorpus?,
    processed: ProcessedMessages? = null,
    sync: SyncState? = null,
) = Scanner(
    mail = mail,
    log = ScanLog(ScanLog.DEFAULT_PATH),
    processed = processed,
    queue = ParseQueue(ParseQueue.DEFAULT_PATH),
    corpus = corpus,
    sync = sync,
)

/**
 * `--from-corpus` replays saved mail instead of querying Gmail. Nothing is skipped as already
 * seen: a replay exists to re-derive the ledger from the same messages, which is the one case
 * where having read them before is not a reason to stop.
 */
private fun replay(args: Args): Path? {
    if (!args.flag("from-corpus")) return null
    val path = args.option("from-corpus")?.let { Path.of(it) } ?: RawCorpus.DEFAULT_PATH
    println("Replay $path  (saved mail; the candidate query is not re-applied)")
    return path
}

/** `--dump` with no value writes to the default directory; `--dump <dir>` names another. */
private fun corpus(args: Args): RawCorpus? {
    if (!args.flag("dump")) return null
    val path = args.option("dump")?.let { Path.of(it) } ?: RawCorpus.DEFAULT_PATH
    println("Corpus $path  (whole messages, 0600 — gitignored)")
    return RawCorpus(path)
}

private fun announce() {
    println("Log    ${ScanLog.DEFAULT_PATH}")
    println("Vendors ${ProviderDirectory.builtIn.providers.size} and " +
        "${PlaceDirectory.airports.places.size} place(s), built-in")
}

private fun progress(fetched: Int, total: Int, @Suppress("UNUSED_PARAMETER") remaining: Int) {
    if (fetched % 25 == 0 || fetched == total) print("\r  fetched $fetched/$total")
}

private fun finish(scanner: Scanner, summary: ScanSummary, file: LedgerFile, ledger: Ledger, args: Args) {
    println()
    println()
    print(Report.scan(summary))
    println()

    if (args.flag("dry-run")) {
        println("--dry-run: nothing was written to the ledger.")
        return
    }

    val absorbed = Absorb.absorb(ledger, summary.reservations, summary.stubs, today(args), summary.flagged)
    file.save(absorbed)
    scanner.commit(summary)
    val unread = absorbed.unread.count { it.state == UnreadMail.State.NEW }
    println("Ledger  ${file.path}")
    println("  ${absorbed.reservations.size} reservation(s), ${absorbed.trips.size} trip(s), $unread unread")
}

private fun withHome(ledger: Ledger, args: Args): Ledger {
    val withHome = args.option("home")?.let { Actions.setHome(ledger, list(it)) } ?: ledger
    val regions = args.option("regions") ?: return withHome
    return Actions.setRegions(withHome, regions.split(';').mapNotNull { entry ->
        val name = entry.substringBefore('=').trim()
        val places = list(entry.substringAfter('=', ""))
        if (name.isEmpty() || places.isEmpty()) null else Region(name, places)
    })
}

private fun list(csv: String) = csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }

private fun today(args: Args): LocalDate =
    args.option("today")?.let { day ->
        runCatching { LocalDate.parse(day) }.getOrElse { throw UsageError("--today needs YYYY-MM-DD, not '$day'") }
    } ?: LocalDate.now()

/** `account|messageId`, the key [Absorb] stores for a stub. Other accounts are not this mailbox. */
private fun newUnreadIds(ledger: Ledger, account: String): List<String> =
    ledger.unread.mapNotNull { mail ->
        if (mail.state != UnreadMail.State.NEW) return@mapNotNull null
        val separator = mail.messageKey.indexOf('|')
        if (separator < 0) return@mapNotNull null
        if (mail.messageKey.substring(0, separator) != account) return@mapNotNull null
        mail.messageKey.substring(separator + 1).takeIf { it.isNotEmpty() }
    }

/** Offline: the whole extractor exercised against saved mail, with no credentials in play. */
private fun parse(args: Args) {
    if (args.positional.isEmpty()) throw UsageError("usage: parse <file.eml>...")
    val chain = ExtractorChain.standard()

    args.positional.forEach { path ->
        val file = File(path)
        MimeDocument.parse(file.readBytes()).messages().forEach { document ->
            val extraction = chain.run(document)
            println(if (args.flag("shape")) shapeLine(document, extraction) else parsedLines(file.name, document, extraction))
        }
    }
}

private fun parsedLines(name: String, document: MimeDocument, extraction: Extraction): String = buildString {
    appendLine("$name  ${document.from}  ${document.subject}")
    if (extraction.isEmpty) appendLine("  nothing extracted")
    val origin = MessageOrigin("offline", name, document.date ?: Instant.EPOCH, document.senderDomain)
    extraction.reservations.map { Reservation.of(it, origin) }.forEach { row ->
        appendLine("  [${extraction.layer}] ${row.naturalKeys.joinToString("  ")}")
        appendLine("      ${row.title}  ${row.start?.render().orEmpty()}")
    }
}

/**
 * One line a rule can be written from without the message reaching the terminal: digit runs and
 * code-like tokens are masked, the body is never printed.
 */
internal fun shapeLine(document: MimeDocument, extraction: Extraction): String {
    val subject = (document.subject ?: "")
        .replace(CODE_LIKE, "[code]")
        .replace(DIGITS, "#")
    val read = when {
        !extraction.isEmpty -> "read by ${extraction.layer}"
        extraction.failures.isEmpty() -> "no layer recognised it"
        else -> extraction.failures.joinToString(", ") { "${it.layer}/${it.detector} recognised it, recovered nothing" }
    }
    return "${document.senderDomain ?: "?"}  \"$subject\"  $read"
}

private val CODE_LIKE = Regex("""\b(?:[A-Z0-9]{6}|(?=[A-Z0-9]*\d)(?=[A-Z0-9]*[A-Z])[A-Z0-9]{5,})\b""")
private val DIGITS = Regex("""\d+""")

private fun openBrowser(url: String) {
    println()
    println("If a browser does not open, visit this URL:")
    println(url)
    println()
    listOf("wslview", "xdg-open", "open").firstNotNullOfOrNull { launcher ->
        runCatching { ProcessBuilder(launcher, url).start() }.getOrNull()
    }
}
