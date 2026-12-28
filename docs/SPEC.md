# Trip Ledger — Specification

An Android app that reads your Gmail on the phone, groups the bookings it finds into trips,
and shows for each trip what is booked and what is still missing. Scope is transport and
lodging. Itinerary planning, calendar write, tickets, leave tracking, a second mailbox and
an agent surface come later and must not be designed out.

## Stories

- **Plan.** I create a trip with a name, rough dates and optionally where I'm going. It opens
  with every checklist item missing.
- **Book.** A confirmation arrives in Gmail. The next scan puts it in the Mail tab with a proposed
  trip; one tap files it and its checklist item turns done.
- **Rule out.** I mark *don't need a car* or *staying with family*; that item stops asking, on
  that trip only.
- **Change.** I cancel a flight and buy another. The Mail tab shows the new one as a change to the
  old; using the newer keeps the old booking, marked superseded. The checklist never flickers red.
- **Fix.** A parse is wrong. The booking shows the email it was read from beneath what was read, and
  I correct a detail from its menu; the correction survives every re-scan.
- **Paste.** I copy the text of a confirmation, paste it, look over what was read, and add it to
  the trip it fits. What the text did not say is listed as missing, and typing stays possible.
- **Point at a miss.** The scan overlooked a booking. I label that email *Trip Ledger* in Gmail;
  the next scan lists it in the Mail tab, and I enter it from there.
- **Look back.** Past trips appear grouped without asking me, and I edit them the same as
  upcoming ones.
- **Holidays.** The next Thanksgiving, Christmas, Lunar New Year and Mid-Autumn each show as a
  draft trip I can plan with a tap, move to any dates, or skip. I turn holidays off, change
  their rules, and add my own in Settings.

## Privacy

No party other than Google receives trip content, and no hosted model ever reads an email.
A model on your own hardware may judge whether a message is travel; it never decides a field
value, because a hallucinated date is indistinguishable from a read one and lands on exactly
the gap this app reports. Pasted text is read on the phone and is not kept.

A sender decides what is in a mail, so showing one must tell the sender nothing: no script, form or
frame runs, no cookie is kept, a tracking pixel is never loaded, and no remote picture is loaded
until you ask for that mail's pictures. Links open in the browser.

## Architecture

| Module | Holds |
|---|---|
| `extractor` | MIME parsing and the extraction chain |
| `core` | Domain: ledger, dedup, filing, checklist, dashboard model, JSON codec |
| `scan` | Gmail scan, history cursor, processed-message record, raw corpus |
| `google` | Gmail, Sheets and Drive REST clients |
| `cli` | Dev harness: replays the saved corpus into a ledger file and prints the dashboard |
| `app` | The phone app |

Every module but `app` is Android-free, so the whole mailbox replays on a laptop.

- **`ledger.json` on the phone is the only system of record** — one JSON document, loaded
  whole, written atomically, one in-process writer. The app is its only editor, so a two-way
  store would buy nothing but sync machinery.
- **The Google Sheet is a one-way export**, rewritten whole from the ledger and never read.
- **Backup is Android Auto Backup of `ledger.json` only.** The token store is excluded because
  its Keystore key does not transfer; scan state is excluded because a restore re-scans and
  dedup absorbs the repeats.
- **Gmail access is `gmail.readonly` through AppAuth**, on a Cloud client published *In
  production* and unverified. The seven-day refresh-token expiry applies only to clients in
  *Testing*, and under 100 users no verification is required. Google still revokes a token
  after six months unused or on a password change, so reconnecting is a routine path.
- **Scans are manual**, run as a WorkManager job, and read `history.list` from the stored
  cursor; an expired cursor (404) falls back to a bounded sweep with the candidate query.
- **A scan saves as it goes**: a pass of messages is recorded as read only once the ledger holding
  its bookings is on disk, so a killed scan re-reads mail rather than losing it. Mail that could
  not be fetched holds the cursor back for the next scan.
- **Fetch at two messages a second.** Gmail refuses at about 3,900 quota units a minute,
  below the documented 6,000, and three a second still met refusals over a 628-message sweep;
  a quota 403 retries with backoff, a permission 403 does not.
- **The candidate query needs both halves**: structural words find vendors nobody listed (a
  structural filter alone found 51 of 292 vendor messages), and the sender list guarantees
  the known ones. A domain whose mail is mostly not travel stays off the list and is left to
  the structural half.
- **A message labelled `Trip Ledger` is always read**, whatever the query or the scorer makes of
  it. The label is the pointer because Gmail on Android offers no share action for a message, and
  a PDF of one has no id, sender or MIME parts to match or replay. The app only reads the label.
  When nothing can be parsed the raw message stays on the phone, outside backup, as evidence for
  the next rule; `tools/pull_flagged.sh` copies it to a gitignored folder.
- **A booking's own mail is fetched by its stored message id when the booking is first opened**, and
  kept on the phone, outside backup, so it reads offline from then on.

## Extraction

The chain is **L1** schema.org markup → **L2** iCalendar attachments → **L5** hand-written
vendor rules. Markup alone recovers 18% of travel known to have happened (flights 36%, lodging
20%, rail 0%); with rules it is 92%. Report recall per type, never as one number.

- **Rules are chosen by evidence**: the senders that dominate unread travel mail (`cli
  classify`), or a booking known to have happened that nothing read — never speculatively.
- A vendor has one format per message kind; values are not shaped as the markup spec implies;
  HTML mail carries non-breaking and zero-width spaces that `trim()` keeps; a rule declares
  the message kinds it reads nothing from, so the parse-failure queue holds only real breaks.
- Forwards are unwrapped (Gmail's banner and Apple Mail's `Begin forwarded message:`) and go
  through the same funnel. Cancellations parse as `cancelled`.
- Detection is greedy: a message that scores as travel and parses to nothing becomes
  **unread mail**, never a booking. About twenty a week is the budget a person will drain.
- **Pasted text may be guessed at, a scanned mail never.** The chain reads pasted text first, with the
  brand it names standing in for the lost sender. Text it cannot read is read by labels and shapes,
  which is allowed only there because a person sees every field before the booking exists.
- **Recall is measured** by `tools/recall.py` against Google Calendar's notification emails.
  Those are an instrument and never an extraction layer: they arrive after the booking and
  know nothing about the gaps this app exists to show.

**Rejected — do not rebuild:**

- **L3, attachments, barcodes and passes.** Over 869 messages, 22 carry a non-image
  attachment (all PDFs, mostly restaurants and museums) and none a `.pkpass`.
- **L4, KItinerary's vendor corpus.** 137 of 227 vendors need PDF, pkpass or signed-barcode
  substrates this project lacks; no JVM JS engine offers the DOM/XPath host bindings its HTML
  scripts need; and the 18 lodging chains it reaches are already at 100% here.

## Domain

The ledger holds settings (home places, holidays), trips, reservations, unread mail,
ignored senders, pairs kept apart and skipped holidays. Identity is a ULID; a
reservation answers to the union of its natural keys. A parse whose keys reach a row
updates it (the newer message wins the content); one whose keys reach two updates the
row its vendor UID names. Two rows holding one key are one booking written twice and
fold into the older, keeping your trip and edits. Any other likeness is raised as a
change for you to settle, and no booking is deleted.

- **Your edits overlay the parse.** A reservation's `edits` override its `parsed` fields;
  a re-scan replaces `parsed` and never touches `edits`.
- **Filing.** A travel or lodging reservation arrives in the **inbox** and is filed into a
  trip only by a tap. Dining, events and other types are never asked about; they show on
  any trip whose span contains them.
- **Past files itself.** Inbox reservations that ended before `today − 7` go to their proposed
  trip, or into a new trip clustered from them, without asking. A loose reservation goes to its
  proposed trip and is not clustered into a new one, and a cluster of only car rentals is not
  filed as a trip. A trip filed this way has no planned dates, so its span follows its bookings
  and it can still catch its return from the inbox. A trip whose end — or, with no end, whose
  latest reservation — is before `today − 7` is Past.

### Trip dates

`start` is the departure date of the trip's leg leaving home, else `plannedStart`; `end` is
the arrival date of its leg reaching home, else `plannedEnd`; else the span of its
reservations. A trip with neither reservations nor planned dates is a named idea with no
checklist.

### Proposing a trip

For an inbox reservation, candidate trips are those whose span, widened by **±1 day** (**±7**
while the trip has no travel filed), overlaps the reservation's dates. Candidates rank by
whether the reservation touches the trip's destination, then by days of overlap, then
earliest start. Destination ranks rather than filters, because a connecting leg (ORD→DEN on
the way to Boise) touches somewhere else. A trip with only one end known is **open**: its span
runs 45 days from that end, so the return booked a week after the outbound finds its trip, and
an open candidate ranks after every trip whose own span overlaps. With no candidate, unfiled
reservations cluster into
a **suggested trip**: with home known, a cluster opens on the first leg that does not reach
home (a leg whose origin went unparsed still took you away) and closes at the first night
spent at home. A same-day pass-through (arriving home and leaving again the same date) does
not close it. A later departure from home closes it, which proves you came back by a way
nothing booked. A trip is titled by the away cities where it spends a night, in order, joined
with ` → `; over 24 characters it uses airport codes, at most 4, then ` +N`. A name you type
stands. Without home, reservations chain by date and round trips join by matching legs.
Suggested trips show on the dashboard, tagged, with their checklist computed.

A loose reservation belongs to no trip the app would suggest. It is never clustered into a
suggested trip; it is still proposed to an existing trip, and with no proposal it waits in
To sort even when its dates have ended. A cluster whose members are all car rentals is never a
suggested trip: a rental alone is not a trip, and those reservations wait in To sort with no
proposal.

A merge candidate — rebooking, replacement, soft match — shows in To sort as a change:
*use the newer* marks the older reservation superseded, *keep both* records the pair as kept apart.

### Holiday drafts

A holiday is a name, a date rule, an on/off switch, an optional usual destination, and which
weekend it takes when it falls on one. A rule is a fixed month and day, the nth (or last)
weekday of a month, or a month and day of the lunar calendar. Lunar dates come from a built-in
table of Hong Kong Observatory conversions for lunar years 2020–2099: the regular month is
meant, never the leap one, and a day past the month's length is its last day, so 12/30 is
always New Year's Eve. Thanksgiving, Christmas, Lunar New Year (lunar 1/1) and Mid-Autumn
(lunar 8/15) are the starting list; every holiday, built-in or added, can be edited or removed.

A holiday's draft covers nine days, Saturday to Sunday. A weekday holiday sits in the block
from the Saturday before it to the Sunday after. A Saturday or Sunday sits in two blocks, and
the holiday's weekend setting picks the one that puts the extra weekend before or after it:

| Holiday on | Week before | Week after |
|---|---|---|
| Saturday D | D−7 … D+1 | D … D+8 |
| Sunday D | D−8 … D | D−1 … D+7 |

The draft is for the earliest occurrence whose block has not ended and whose date is within a
year. It is computed and not stored until planned; planning stores an ordinary trip carrying the
occurrence key (`holidayId:year`, the lunar year for a lunar rule), so moving its dates off the
holiday does not bring the draft back. No draft exists for an occurrence that is skipped, whose
holiday is off, that a stored trip carries, or whose date falls inside a trip's span. Deleting a
planned holiday trip skips its occurrence.

A draft is a candidate for an inbox reservation like any trip, but widened only **±1 day**
whatever is filed, because it is a guess about a holiday and not a trip you made. A
reservation it takes is proposed to it instead of clustering into a suggested trip. Drafts are
not exported to the Sheet.

A draft can also be added by hand: *Save as draft* on the new-trip form. It is stored, has no
holiday key, and otherwise behaves as a holiday draft does. *Save as draft* on any draft keeps
its edits without planning it. Planning a draft, or filing a booking into it (by hand, or by a
scan filing a past booking), makes it a trip; skipping a stored draft deletes it.

### Checklist

Evaluated per trip over its filed reservations that are neither cancelled nor superseded.
Each item is `done` with the reservations that satisfy it, `missing` with what is absent,
`not needed`, `handled` with a note, or `unknown` with the reason the inputs cannot decide it.
A mark (`not needed` or `handled`) on getting there, getting back, or getting around overrides
evaluation. On a bed every night and on connections, a mark that names the nights it covers
(ISO dates) or the connection breaks it covers settles only those: any other missing night or
break leaves the item `missing` and lists just those, and the item is `not needed` or
`handled` with its note when every current gap is one it covers. A mark that names nothing
overrides evaluation outright.

A **leg** is a flight, train, bus or ferry; a car rental is not a leg and satisfies only
getting around, because its pick-up and drop-off say where the car is, not where you went.

| Item | Done when | Otherwise |
|---|---|---|
| Getting there | a leg departs home (home unset: any leg) | missing |
| Getting back | a leg arrives home (home unset: a leg returns to the first leg's origin) | missing |
| A bed every night | every night from `start` to `end − 1` falls in a stay's `[check-in, check-out)` or on an overnight leg | missing, listing the nights; unknown while the trip lacks a start or an end |
| Connections | each leg departs the city the previous leg arrived in | missing, naming the break; unknown where a city does not resolve |
| Getting around | a car rental is filed | **missing on every trip** until marked `not needed` or `handled` |
| Your own items | ticked | missing |

The ribbon of a trip is its checklist: getting around is the tile before it, a dashed piece is what
is missing, a dashed connector is a link that does not meet, and a tap on any piece opens the item
it answers for.

Getting around asks on every trip because arriving without a car is the one failure this
app cannot recover you from on the day; ruling it out is one tap.

**Places compare by city.** A code in the built-in metro table resolves to its metro
(New York = JFK, LGA, EWR and Amtrak's NYP), because the airport table gives each
airport's municipality — EWR's is Newark. Any other airport resolves to its
table city up to any `/` (CVG's is `Cincinnati / Covington`). A parenthetical is dropped from a
table city and from a typed name (`Firenze (FI)`, `Köln (Cologne)`); a three-letter code in
parentheses is read as that code. The normalised name is cut back to the longest run of
leading words that is a city some airport serves, or another spelling of one (`New York Penn
Station` is New York, `Porto Campanha` is Porto, `Lisboa Santa Apolonia` is Lisbon, `Firenze S.M.N.`
is Florence). Other spellings come from a built-in table — Lisboa is Lisbon, Roma is Rome,
München is Munich, Firenze is Florence — and from names you add, and a name you add with
the same spelling wins. Home is a list of codes and city names read the same way, so a home
of Roma is FCO's Rome. A **region** is a named list of codes and city names you move between
without booking anything (Pacific Northwest = SEA, PDX, PAE); every member compares as the region,
so a drive from Portland to a flight out of Everett is not a missing connection. A pair
that resolves neither way is `unknown`, never a gap.

## Prohibitions with evidence

- **No Drive Picker through AppAuth's `trigger_onepick` URL.** The Drive app owns the
  `drive.google.com` / `docs.google.com` App Links and swallows the redirect. The export writes
  a file the app created, which `drive.file` covers with no picker at all.
- **An Android OAuth client cannot use the desktop `client_secret.json`.** The phone has its
  own client, bound to package `com.ezhou.travelagent` and the signing SHA-1.
