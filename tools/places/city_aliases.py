"""Rebuilds core's city-aliases.csv: the native spelling of a city, where it differs from the
English one, for every city an IATA airport serves. Evidence is Wikidata: airports (P238) and the
city each serves (P931), with the city's label in its country's official languages (P37).

    python3 tools/places/city_aliases.py query    # served.csv, langs.csv        (two SPARQL calls)
    python3 tools/places/city_aliases.py fetch    # labels.json, resumable, ~1 request a second
    python3 tools/places/city_aliases.py build    # writes the resource and prints the count

Intermediate files go to the working directory. Read the result before committing it: the filters
below remove administrative units and ambiguous spellings, and what is left is still worth a look.
"""
import collections, csv, gzip, json, pathlib, re, sys, time, unicodedata, urllib.parse, urllib.request

RESOURCES = pathlib.Path(__file__).resolve().parents[2] / "core/src/main/resources/places"
AGENT = {"User-Agent": "trip-ledger-research/0.1 (personal project)"}
SERVED = "SELECT ?iata ?c ?country WHERE { ?a wdt:P238 ?iata ; wdt:P931 ?c . OPTIONAL { ?c wdt:P17 ?country } }"
LANGUAGES = "SELECT ?country ?code WHERE { ?country wdt:P31 wd:Q3624078 ; wdt:P37 ?ol . ?ol wdt:P424 ?code }"
BATCH = 50

LATIN_LANGUAGES = {
    "de", "fr", "it", "es", "pt", "nl", "pl", "cs", "sk", "sl", "hr", "sr", "bs", "sv", "da",
    "nb", "nn", "no", "fi", "et", "lv", "lt", "hu", "ro", "tr", "sq", "ca", "gl", "eu", "is",
    "ga", "lb", "mt", "id", "ms", "vi", "az", "uz", "tk", "af",
}
# US and Canada: Spanish, French or Hawaiian renderings of English names, not what a ticket says.
SKIPPED_COUNTRIES = {"Q30", "Q16"}
NOISE = re.compile(
    r"\b("
    r"kommune|commune|city of|ciudad de|bandar|bandaraya|kota|pulau|isla|ile|"
    r"isola|aerodrome|parc|ville|bahia|campo|municipio|thanh pho|mairie"
    r")\b")
ADMINISTRATIVE = re.compile(
    r"\b("
    r"municipality|province|district|department|division|region|county|islands?|"
    r"parish|airport|station|national park|reserve|sub-region|archipelago|canton|"
    r"battery|church|circuit|grand prix|port of|tower|beaches|handboll|sport|"
    r"tricity|a|aldea|java|aceh|halmahera|norway|kuala lumpur|lombardy|"
    r"rhineland-palatinate|trondelag|aland|connacht|connemara|castilla.la mancha|"
    r"alt urgell|pelotas|city"
    r")\b")
# Read by hand in the result: other places, administrative units and English variants.
DROPPED = {
    "aioun el atrouss", "ascension de guarayos", "chag'charon", "curuzu cuatia", "f'derick",
    "gaigirgordub", "granges", "huye", "kruunupyynjoki", "lansisatama", "la gran sabana",
    "la uribe", "mahon", "port elizabeth", "vila do maio", "el coca", "achutupu",
    "carti sugdupu", "ustupu", "mulatupu", "djoemoe", "peleloe tepoe", "uaco cungo",
    "puka puka", "richard-toll", "port-vila", "nieuw-nickerie", "kasongo-lunda", "mbujimayi",
    "ngandajika", "ndele", "nezeto", "saint-barthelemy", "sao joao del-rei", "quincemil",
    "xalapa-enriquez", "tichitt", "tidjikdja", "zouerate", "selibabi", "tadjourah", "okandja",
    "podujeve", "vilanculos", "chocue", "cuito", "nacala porto", "kreis kleve", "bajo bidasoa",
    "trøndelag fylke", "ilha de corisco", "ilha do principe", "ilha do sal", "sitten", "uttis",
    "enare", "hofn i hornafirði", "s:t michel",
}
# Confirmed by hand against the same Wikidata labels; the automatic pass drops them because the
# spelling is also some small town's English name (Roma, Queensland) or the batch returned no label.
ADDED = {"roma": ("rome", "it", "FCO"), "københavn": ("copenhagen", "da", "CPH")}


def query():
    for name, sparql in (("served.csv", SERVED), ("langs.csv", LANGUAGES)):
        url = "https://query.wikidata.org/sparql?" + urllib.parse.urlencode({"query": sparql})
        request = urllib.request.Request(url, headers={**AGENT, "Accept": "text/csv"})
        pathlib.Path(name).write_bytes(urllib.request.urlopen(request, timeout=120).read())


def official_languages():
    languages = collections.defaultdict(set)
    for row in csv.DictReader(open("langs.csv")):
        languages[last_segment(row["country"])].add(row["code"])
    return languages


def last_segment(uri):
    return uri.rsplit("/", 1)[-1]


def request_labels(ids, codes, attempts=6):
    url = "https://www.wikidata.org/w/api.php?" + urllib.parse.urlencode({
        "action": "wbgetentities", "ids": "|".join(ids), "props": "labels",
        "languages": "|".join(codes), "format": "json"})
    for attempt in range(attempts):
        try:
            request = urllib.request.Request(url, headers=AGENT)
            entities = json.load(urllib.request.urlopen(request, timeout=30))["entities"]
            return {qid: {code: label["value"] for code, label in entity.get("labels", {}).items()}
                    for qid, entity in entities.items()}
        except (OSError, ValueError, KeyError) as failure:
            print(f"  retry {attempt + 1}: {type(failure).__name__}", flush=True)
            time.sleep(10 * (attempt + 1))
    sys.exit("Wikidata kept refusing; run fetch again to continue")


def fetch():
    languages = official_languages()
    by_country = collections.defaultdict(set)
    for row in csv.DictReader(open("served.csv")):
        country = last_segment(row["country"])
        if country in languages:
            by_country[country].add(last_segment(row["c"]))
    saved = pathlib.Path("labels.json")
    labels = json.loads(saved.read_text()) if saved.exists() else {}
    for country, cities in sorted(by_country.items()):
        codes = sorted(languages[country] | {"en"})[:BATCH]
        todo = sorted(cities - labels.keys())
        for start in range(0, len(todo), BATCH):
            labels |= request_labels(todo[start:start + BATCH], codes)
            saved.write_text(json.dumps(labels))
            time.sleep(1.0)
    print(len(labels), "labelled")


def fold(text):
    plain = "".join(c for c in unicodedata.normalize("NFD", text.lower()) if not unicodedata.combining(c))
    return re.sub(r"\s+", " ", plain).strip()


def is_latin(text):
    return all("LATIN" in unicodedata.name(c, "") or not c.isalpha() for c in text)


def is_city_name(name):
    return not (any(c in name for c in ",(/") or ADMINISTRATIVE.search(name))


def is_spelling(native, key, city):
    if not is_latin(native) or "(" in native or any(c.isdigit() for c in native):
        return False
    return len(key) >= 4 and key != city and len(key.split()) <= 3 and "," not in key and not NOISE.search(key)


def airports_by_city():
    table = collections.defaultdict(set)
    for row in csv.reader(gzip.open(RESOURCES / "airports.csv.gz", "rt")):
        if len(row) > 2 and len(row[0]) == 3 and row[2].strip():
            table[fold(re.sub(r"\(.*?\)", " ", row[2].split("/")[0]))].add(row[0].upper())
    return table


def build():
    table = airports_by_city()
    labels = json.load(open("labels.json"))
    languages = official_languages()
    served, country_of = collections.defaultdict(set), {}
    for row in csv.DictReader(open("served.csv")):
        qid = last_segment(row["c"])
        served[qid].add(row["iata"])
        country_of[qid] = last_segment(row["country"])
    english = collections.defaultdict(set)
    for qid, label in labels.items():
        if "en" in label:
            english[fold(label["en"])].add(qid)

    aliases, ambiguous = {}, set()
    for qid, label in labels.items():
        country = country_of.get(qid)
        if "en" not in label or country in SKIPPED_COUNTRIES:
            continue
        city = fold(label["en"])
        if not is_city_name(city):
            continue
        for code in sorted(languages.get(country, set()) & LATIN_LANGUAGES):
            native = label.get(code)
            key = fold(native or "")
            if not native or not is_spelling(native, key, city):
                continue
            names_another_city = english.get(key, set()) - {qid} or table.get(key, set()) - served[qid]
            if names_another_city:
                continue
            if key in aliases and aliases[key][0] != city:
                ambiguous.add(key)
            aliases[key] = (city, code, min(served[qid]))
    for key in ambiguous | DROPPED:
        aliases.pop(key, None)
    aliases |= {fold(name): row for name, row in ADDED.items()}

    with open(RESOURCES / "city-aliases.csv", "w", newline="") as out:
        writer = csv.writer(out, lineterminator="\n")
        writer.writerow(["alias", "city", "language", "airport"])
        writer.writerows([key, *row] for key, row in sorted(aliases.items()))
    print(len(aliases), "aliases;", len(ambiguous), "ambiguous dropped")


if __name__ == "__main__":
    {"query": query, "fetch": fetch, "build": build}[sys.argv[1]]()
