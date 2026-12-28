# Trip Ledger

[![check](https://github.com/ethanez713/travelagent/actions/workflows/check.yml/badge.svg)](https://github.com/ethanez713/travelagent/actions/workflows/check.yml)

**An Android app that finds the bookings in your Gmail and tells you what each trip is still
missing.** Flights, trains, hotels and cars are grouped into trips. Each trip gets a checklist: a way
there, a way back, a bed every night, the connections between, a car. A night with no hotel shows
up weeks before you land.

<table>
  <tr>
    <td width="20%"><img src="docs/screenshots/home.png" alt="Trips"></td>
    <td width="20%"><img src="docs/screenshots/trip.png" alt="One trip"></td>
    <td width="20%"><img src="docs/screenshots/booking.png" alt="One booking"></td>
    <td width="20%"><img src="docs/screenshots/add-booking.png" alt="Add a booking"></td>
    <td width="20%"><img src="docs/screenshots/calendar.png" alt="Calendar"></td>
  </tr>
  <tr>
    <td valign="top"><b>Trips.</b> Each trip as a strip of its days: how you get there, where you sleep, and in a dashed box what is still missing. Holidays you might travel on appear as drafts.</td>
    <td valign="top"><b>One trip.</b> The hotel ends on 21 March and the flight home is on the 22nd, so one night has no bed. Fix looks for it in your mail first.</td>
    <td valign="top"><b>One booking.</b> What the app read, above the confirmation it read it from. Pictures load only when you ask.</td>
    <td valign="top"><b>Add a booking</b> the app missed by pasting its confirmation. The text is read on the phone.</td>
    <td valign="top"><b>Calendar.</b> Each trip by the city you are in, with drafts dashed.</td>
  </tr>
</table>

There is no server. The app reads your mail on the phone, and nothing leaves it except to Google. No
hosted model reads an email: bookings come from the markup airlines and hotels put in their mail,
calendar attachments, and hand-written rules for the vendors that send neither.

It is meant to be built by the person who uses it: you bring your own Google OAuth client, as
described under [Building](#building). The [quickstart](#trying-it-without-an-account) needs no
account.

[`docs/SPEC.md`](docs/SPEC.md) says what it does, the rules it follows, and what was measured and
rejected.

## Layout

| Path | Holds |
|---|---|
| `core` | The domain: ledger, dedup, filing trips, checklist, dashboard. Plain Kotlin |
| `extractor` | From a raw email to bookings |
| `scan` | Which mail to fetch, and what has been read |
| `google` | Gmail, Drive and Sheets clients |
| `cli` | Runs the same code on a laptop, over live or saved mail |
| `app` | The phone app, Jetpack Compose |
| `tools` | Scripts that generate the committed tables and measure recall |

Only `app` needs Android, so everything else is tested on the JVM.

## Building

Needs JDK 17, and for `app` an Android SDK with platform 35 at `ANDROID_HOME`.

```
./gradlew test                  # every test, no credentials or network
./gradlew :app:assembleDebug
./gradlew :app:lintDebug
```

The app builds without credentials, but to connect an account it needs an **Android OAuth client**
bound to package `com.ezhou.travelagent` and your signing SHA-1. Put its client id in
`.secrets/android_client_id`.

Dependencies are checked against `gradle/verification-metadata.xml`. After changing a version in
`gradle/libs.versions.toml`, add the new checksums with
`./gradlew --write-verification-metadata sha256 test :app:assembleDebug :app:lintDebug` and read
the diff before committing it.

## Trying it without an account

The extractor's test fixtures are invented bookings, so the whole path runs on them:

```
./gradlew :cli:installDist
alias trips=$PWD/cli/build/install/cli/bin/cli

trips parse extractor/src/test/resources/fixtures/united-flight-jsonld.eml
mkdir -p corpus/demo/you_example_com
cp extractor/src/test/resources/fixtures/*.eml corpus/demo/you_example_com/
trips scan --from-corpus corpus/demo --account you@example.com --home SFO --today 2026-10-20
trips dashboard --today 2026-10-20
```

The scan reports one message it could not read: a fixture that stands for a vendor changing its
format, which is how a broken rule shows up.
`corpus/` and `data/`, where the ledger is written, are both gitignored.

## Reading your own mail from a laptop

`auth` needs a **Desktop OAuth client** saved as `.secrets/client_secret.json`, from a Google Cloud
project with the Gmail API enabled and the consent screen published *In production*: a client left
in *Testing* loses its sign-in after seven days. The warning about an unverified app is expected.
The scopes are `gmail.readonly` and `drive.file`.

```
trips auth                 # consent to one Google account
trips scan --months 12     # read mail into data/ledger.json
trips scan --rescan --dump # keep every raw message too, for replays with --from-corpus
trips rescan               # read unread travel mail again, after writing a rule for it
trips help                 # every command and option
```

## License

[MIT](LICENSE). The bundled fonts and icons keep their own licenses, in
[`app/licenses`](app/licenses). Airport data is from [OurAirports](https://ourairports.com/data/),
and city spellings are from [Wikidata](https://www.wikidata.org/).
