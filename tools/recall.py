#!/usr/bin/env python3
"""Per-type extraction recall against travel known to have happened.

Ground truth comes from Google Calendar's own notification emails, which are a MEASURING
INSTRUMENT and never an extraction layer — a notification is downstream of the booking mail,
and the product's output is the gap, which has no calendar event. See docs/SPEC.md, Extraction.

Needs data/sweep.jsonl (tools/mailbox_sweep.py) and data/ledger.json (`cli scan`).

    python3 tools/recall.py
"""
import collections, datetime, json, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MONTHS = {m: i + 1 for i, m in enumerate(
    ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"])}
KIND = {"flight": "flight", "train": "rail", "bus": "bus", "ferry": "ferry", "stay": "lodging"}
# "Flight to Munich (TP 851)": when the notification names the flight, only that flight counts.
FLIGHT_NUMBER = re.compile(r"\(([A-Z0-9]{2})\s?(\d{1,4})\)")
EVENT = re.compile(
    r"Notification:\s*(Flight|Train|Bus|Ferry|Stay)\b.*?@\s*\w{3}\s+(\w{3})\s+(\d{1,2})(?:\s|,|\s*-)", re.I)


def reservations():
    path = os.path.join(ROOT, "data", "ledger.json")
    if not os.path.exists(path):
        sys.exit("no data/ledger.json — run `cli scan` first")
    with open(path) as handle:
        return json.load(handle).get("reservations") or []


def wall_day(wall):
    if not isinstance(wall, dict):
        return None
    value = str(wall.get("value") or "")
    if len(value) < 10:
        return None
    try:
        return datetime.date.fromisoformat(value[:10])
    except ValueError:
        return None


def ground_truth(sweep_path):
    truth = {}
    for line in open(sweep_path):
        try:
            row = json.loads(line)
        except ValueError:
            continue
        if "@google.com" not in (row.get("from") or ""):
            continue
        subject = row.get("subject", "")
        event, year = EVENT.search(subject), re.search(r"(20\d\d)", subject)
        if not event or not year or event.group(2).title() not in MONTHS:
            continue
        number = FLIGHT_NUMBER.search(subject)
        truth[subject] = (KIND[event.group(1).lower()],
                          datetime.date(int(year.group(1)), MONTHS[event.group(2).title()], int(event.group(3))),
                          (number.group(1), number.group(2).lstrip("0")) if number else None)
    return truth


def main():
    sweep_path = os.path.join(ROOT, "data", "sweep.jsonl")
    if not os.path.exists(sweep_path):
        sys.exit("no data/sweep.jsonl — run tools/mailbox_sweep.py first")

    truth = ground_truth(sweep_path)
    if not truth:
        sys.exit("no calendar notifications in data/sweep.jsonl, so nothing to measure against")
    rows = reservations()
    parsed = []
    for row in rows:
        body = row.get("parsed") or {}
        if str(body.get("parseConfidence") or "").upper() == "UNPARSED":
            continue
        parsed.append(body)

    # Matched on the start date only: a stay that checks out on the day another checks in is
    # not that other stay, and matching either end let one row stand in for a missing one.
    by_day = collections.defaultdict(set)
    flights = set()
    for body in parsed:
        kind = str(body.get("type") or "").lower()
        day = wall_day(body.get("start"))
        if not kind or day is None:
            continue
        by_day[day].add(kind)
        if body.get("carrierCode") and body.get("serviceNumber"):
            flights.add((body["carrierCode"].upper(), body["serviceNumber"].lstrip("0"), day))

    total, found, missing = collections.Counter(), collections.Counter(), []
    for subject, (kind, day, number) in sorted(truth.items(), key=lambda x: x[1][1]):
        total[kind] += 1
        # A day either side, which is as precise as a notification's own timestamp allows.
        # A stay's dates are calendar dates, with no clock to shift, so they match exactly.
        near = [day] if kind == "lodging" else [day + datetime.timedelta(days=d) for d in (-1, 0, 1)]
        hit = (any((number[0], number[1], d) in flights for d in near) if number
               else any(kind in by_day.get(d, set()) for d in near))
        if hit:
            found[kind] += 1
        else:
            missing.append((day, kind, subject))

    print(f"ledger: {len(rows)} rows = {len(parsed)} parsed + {len(rows) - len(parsed)} stubs\n")
    print(f"  {'type':8s} {'truth':>6s} {'got':>5s} {'recall':>8s}")
    for kind in sorted(total):
        print(f"  {kind:8s} {total[kind]:6d} {found[kind]:5d} {found[kind] * 100 // total[kind]:7d}%")
    grand, hit = sum(total.values()), sum(found.values())
    print(f"  {'TOTAL':8s} {grand:6d} {hit:5d} {hit * 100 // grand:7d}%")
    if missing:
        print(f"\n  missing ({len(missing)}):")
        for day, kind, subject in missing:
            print(f"    {day}  {kind:8s} {subject[14:64]}")


if __name__ == "__main__":
    main()
