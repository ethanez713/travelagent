#!/usr/bin/env python3
"""Print the ChineseCalendar.kt table from the Hong Kong Observatory.

    python3 tools/lunar/hko_lunar.py > core/src/main/kotlin/ledger/ChineseCalendar.kt

Downloads T{year}e.txt for 2019..2100. A line "Nth Lunar Month" is day 1 of that
lunar month. A leap month has no label of its own: it is the same number twice
in a row, and the second one is the leap (2025: 6th on 6/25 and again on 7/25).
January of a file can belong to the previous lunar year, so month starts are
chained across files. A lunar year begins at each 1st Lunar Month, and a month's
length is the gap to the next month start.
"""
import re
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta

URL = "https://www.hko.gov.hk/en/gts/time/calendar/text/files/T{year}e.txt"
AGENT = {"User-Agent": "trip-ledger-research/0.1 (personal project)"}
FIRST_FILE = 2019
LAST_FILE = 2100
FIRST_YEAR = 2020
LAST_YEAR = 2099

MONTH_START = re.compile(
    r"^(\d{4})/(\d{1,2})/(\d{1,2})\s+(\d+)(?:st|nd|rd|th) Lunar Month\b"
)

TEMPLATE = """\
package ledger

import java.time.LocalDate

/**
 * From https://www.hko.gov.hk/en/gts/time/calendar/text/files/T{year}e.txt.
 * Regenerate: python3 tools/lunar/hko_lunar.py > core/src/main/kotlin/ledger/ChineseCalendar.kt
 */
object ChineseCalendar {

    internal class Year(val newYear: LocalDate, val lengths: List<Int>, val leap: Int)

    private fun row(year: Int, month: Int, day: Int, leap: Int, vararg lengths: Int) =
        year to Year(LocalDate.of(year, month, day), lengths.toList(), leap)

    internal val years: Map<Int, Year> = mapOf(
@@ROWS@@
    )

    fun toGregorian(lunarYear: Int, month: Int, day: Int): LocalDate? {
        if (month !in 1..12) return null
        val year = years[lunarYear] ?: return null
        val passedLeap = year.leap != 0 && month > year.leap
        val index = month - 1 + if (passedLeap) 1 else 0
        val length = year.lengths[index]
        val elapsed = year.lengths.take(index).sum()
        return year.newYear.plusDays((elapsed + day.coerceIn(1, length) - 1).toLong())
    }
}
"""

# Anchors the unit test also locks. Checked here so a misread file never prints.
ANCHORS = {
    (2026, 1, 1): date(2026, 2, 17),
    (2027, 1, 1): date(2027, 2, 6),
    (2028, 1, 1): date(2028, 1, 26),
    (2030, 1, 1): date(2030, 2, 3),
    (2026, 8, 15): date(2026, 9, 25),
    (2027, 8, 15): date(2027, 9, 15),
    (2028, 8, 15): date(2028, 10, 3),
    (2025, 6, 1): date(2025, 6, 25),
    (2025, 7, 1): date(2025, 8, 23),
}


def fail(message):
    sys.exit(message)


def fetch(year):
    url = URL.format(year=year)
    request = urllib.request.Request(url, headers=AGENT)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            return response.read().decode("utf-8")
    except (OSError, UnicodeError) as error:
        fail(f"{url}: {error}")


def month_starts(year, text):
    if "leap" in text.lower():
        labelled = next(line.strip() for line in text.splitlines() if "leap" in line.lower())
        fail(f"{year} labels a leap month, which this parser does not expect: {labelled}")
    starts = []
    for line in text.splitlines():
        match = MONTH_START.match(line.strip())
        if match is None:
            continue
        starts.append((date(int(match.group(1)), int(match.group(2)), int(match.group(3))), int(match.group(4))))
    if not 10 <= len(starts) <= 16:
        fail(f"{year}: {len(starts)} month starts")
    return starts


def expected_numbers(leap):
    numbers = []
    for number in range(1, 13):
        numbers.append(number)
        if number == leap:
            numbers.append(number)
    return numbers


def assemble(starts):
    """Lunar years keyed by the Gregorian year of their 1st, each closed by the next 1st."""
    new_year_at = [index for index, (_, number) in enumerate(starts) if number == 1]
    built = {}
    for position, start in enumerate(new_year_at):
        if position + 1 == len(new_year_at):
            break
        end = new_year_at[position + 1]
        segment = starts[start:end]
        following = starts[end][0]
        new_year = segment[0][0]
        numbers = [number for _, number in segment]
        leap = 0
        for previous, number in zip(numbers, numbers[1:]):
            if number == previous:
                if leap:
                    fail(f"{new_year} has two leap months")
                leap = number
        if numbers != expected_numbers(leap):
            fail(f"{new_year}: months {numbers}, leap {leap}")
        bounds = [day for day, _ in segment] + [following]
        lengths = [(after - before).days for before, after in zip(bounds, bounds[1:])]
        if any(length not in (29, 30) for length in lengths):
            fail(f"{new_year}: lengths {lengths}")
        if new_year.month not in (1, 2):
            fail(f"{new_year} is not a new-year date")
        lunar_year = new_year.year
        if lunar_year in built:
            fail(f"two lunar years numbered {lunar_year}")
        built[lunar_year] = (new_year, lengths, leap)
    return built


def to_gregorian(table, lunar_year, month, day):
    new_year, lengths, leap = table[lunar_year]
    index = month - 1 + (1 if leap and month > leap else 0)
    length = lengths[index]
    kept = min(max(day, 1), length)
    return new_year + timedelta(days=sum(lengths[:index]) + kept - 1)


def check(table):
    got = set(table)
    want = set(range(FIRST_FILE, LAST_YEAR + 1))
    if got != want:
        fail(f"assembled {min(got)}..{max(got)} ({len(got)}), expected {FIRST_FILE}..{LAST_YEAR}")
    for year in range(FIRST_FILE, LAST_YEAR + 1):
        new_year, lengths, leap = table[year]
        if leap not in range(13) or len(lengths) != (12 if leap == 0 else 13):
            fail(f"{year}: leap {leap}, {len(lengths)} months")
        if year == LAST_YEAR:
            continue
        nxt = table[year + 1][0]
        if new_year + timedelta(days=sum(lengths)) != nxt:
            fail(f"{year} does not reach {year + 1}")
    if table[2025][2] != 6 or len(table[2025][1]) != 13:
        fail(f"2025 leap {table[2025][2]}, {len(table[2025][1])} months")
    for (lunar_year, month, day), expected in ANCHORS.items():
        got = to_gregorian(table, lunar_year, month, day)
        if got != expected:
            fail(f"lunar {lunar_year}/{month}/{day} -> {got}, expected {expected}")


def render(table):
    rows = []
    for year in range(FIRST_YEAR, LAST_YEAR + 1):
        new_year, lengths, leap = table[year]
        nums = ", ".join(str(length) for length in lengths)
        rows.append(f"        row({year}, {new_year.month}, {new_year.day}, {leap}, {nums}),")
    return TEMPLATE.replace("@@ROWS@@", "\n".join(rows))


def main():
    years = list(range(FIRST_FILE, LAST_FILE + 1))
    with ThreadPoolExecutor(max_workers=8) as pool:
        texts = list(pool.map(fetch, years))
    starts = []
    for year, text in zip(years, texts):
        starts.extend(month_starts(year, text))
    for previous, current in zip(starts, starts[1:]):
        if current[0] <= previous[0]:
            fail(f"month starts out of order: {previous[0]} then {current[0]}")
    table = assemble(starts)
    check(table)
    leap_years = sum(1 for year in range(FIRST_YEAR, LAST_YEAR + 1) if table[year][2])
    print(f"lunar years {FIRST_YEAR}..{LAST_YEAR} ({leap_years} leap)", file=sys.stderr)
    sys.stdout.write(render(table))


if __name__ == "__main__":
    main()
