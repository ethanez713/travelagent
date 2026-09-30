#!/usr/bin/env python3
"""Sender, subject and date for every message in a window — the corpus recall is measured against.

Output goes to data/sweep.jsonl, which is gitignored: it holds subject lines, which are content.
The sweep is expensive (a full year is ~5,000 fetches, ~25 minutes) and resumable, so an
interrupted run continues rather than restarting.

    python3 tools/mailbox_sweep.py [months]
"""
import json, os, re, sys, time, urllib.error, urllib.parse, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "data", "sweep.jsonl")
BATCH = 50
# Gmail refuses around 3,900 quota units a minute in practice against a documented 6,000, and a
# messages.get costs 20. Two hundred a minute leaves room for the retry to matter.
PER_MINUTE = 200

TIMEOUT = 60
REFUSED = {400, 401, 404}

_token = {"value": None, "at": 0.0}


def with_retry(call, what, attempts=6):
    """A blip must not end a sweep of twenty-five minutes; a refusal will not change by asking again."""
    for attempt in range(attempts):
        try:
            return call()
        except Exception as failure:
            refused = isinstance(failure, urllib.error.HTTPError) and failure.code in REFUSED
            if refused or attempt == attempts - 1:
                raise
            print(f"  {what} retry {attempt + 1}: {type(failure).__name__}", flush=True)
            time.sleep(5 * 2 ** attempt)


def token():
    if time.time() - _token["at"] > 1800:
        secrets = json.load(open(os.path.join(ROOT, ".secrets", "client_secret.json")))
        client = secrets.get("installed") or secrets["web"]
        stored = json.load(open(os.path.join(ROOT, ".secrets", "tokens.json")))
        body = urllib.parse.urlencode({
            "client_id": client["client_id"], "client_secret": client["client_secret"],
            "refresh_token": next(iter(stored.values()))["refresh_token"],
            "grant_type": "refresh_token"}).encode()
        def refresh():
            with urllib.request.urlopen("https://oauth2.googleapis.com/token", body, timeout=TIMEOUT) as r:
                return json.load(r)["access_token"]
        _token["value"], _token["at"] = with_retry(refresh, "token"), time.time()
    return _token["value"]


def all_ids(months):
    ids, page = [], None
    while True:
        params = {"q": f"newer_than:{months}m", "maxResults": 500}
        if page:
            params["pageToken"] = page
        url = "https://gmail.googleapis.com/gmail/v1/users/me/messages?" + urllib.parse.urlencode(params)
        request = urllib.request.Request(url, headers={"Authorization": f"Bearer {token()}"})
        page_data = with_retry(lambda: json.load(urllib.request.urlopen(request, timeout=TIMEOUT)), "enumerate")
        ids += [m["id"] for m in page_data.get("messages", [])]
        page = page_data.get("nextPageToken")
        if not page:
            return ids


def fetch(chunk):
    """One HTTP batch of metadata-only gets, so the sweep is bound by quota and not latency."""
    boundary = "trip-ledger-sweep"
    parts = []
    for index, message_id in enumerate(chunk):
        query = "format=metadata&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date"
        parts.append(f"--{boundary}\r\nContent-Type: application/http\r\nContent-ID: <{index}>\r\n\r\n"
                     f"GET /gmail/v1/users/me/messages/{message_id}?{query}\r\n\r\n")
    body = ("".join(parts) + f"--{boundary}--\r\n").encode()
    request = urllib.request.Request(
        "https://gmail.googleapis.com/batch/gmail/v1", data=body, method="POST",
        headers={"Authorization": f"Bearer {token()}",
                 "Content-Type": f"multipart/mixed; boundary={boundary}"})
    with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
        return response.read().decode("utf-8", "replace"), response.headers.get_param("boundary")


def parse(payload, boundary):
    """The messages a batch response carries, and the positions of the parts worth asking for again."""
    rows, again = [], []
    for part in payload.split(f"--{boundary}")[1:-1]:
        part_headers, _, http = part.strip().partition("\r\n\r\n")
        head, _, body = http.partition("\r\n\r\n")
        status = int(head.split()[1])
        if status == 404:
            continue
        if status != 200:
            again.append(int(re.search(r"Content-ID:\s*<response-(\d+)>", part_headers, re.I).group(1)))
            continue
        message = json.loads(body)
        headers = {h["name"].lower(): h["value"] for h in message.get("payload", {}).get("headers", [])}
        rows.append({"id": message["id"], "from": headers.get("from", ""),
                     "subject": headers.get("subject", ""), "date": headers.get("date", ""),
                     "labels": message.get("labelIds", [])})
    return rows, again


def sweep(chunk, attempts=6):
    """Gmail refuses single parts of a batch when it is busy, inside a response that is itself a 200."""
    rows, pending = [], chunk
    for attempt in range(attempts):
        found, again = with_retry(lambda: parse(*fetch(pending)), "batch")
        rows += found
        pending = [pending[index] for index in again]
        if not pending:
            return rows
        print(f"  {len(pending)} refused, asking again", flush=True)
        time.sleep(5 * 2 ** attempt)
    sys.exit(f"Gmail kept refusing {len(pending)} messages; run this again to continue")


def main(months):
    done = set()
    if os.path.exists(OUT):
        for line in open(OUT):
            try:
                done.add(json.loads(line)["id"])
            except ValueError:
                pass
    ids = all_ids(months)
    todo = [i for i in ids if i not in done]
    print(f"{len(ids)} messages in {months} months, {len(done)} already swept, {len(todo)} to go", flush=True)

    os.umask(0o077)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    started = time.time()
    with open(OUT, "a") as handle:
        for offset in range(0, len(todo), BATCH):
            chunk = todo[offset:offset + BATCH]
            for row in sweep(chunk):
                handle.write(json.dumps(row) + "\n")
            handle.flush()
            fetched, elapsed = offset + len(chunk), time.time() - started
            print(f"  {fetched}/{len(todo)} ({fetched / max(elapsed, 1) * 60:.0f}/min)", flush=True)
            target = fetched / PER_MINUTE * 60
            if target > elapsed:
                time.sleep(target - elapsed)
    print(f"sweep complete -> {OUT}", flush=True)


if __name__ == "__main__":
    main(int(sys.argv[1]) if len(sys.argv) > 1 else 12)
