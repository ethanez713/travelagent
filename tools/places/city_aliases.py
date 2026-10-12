"""Rebuilds core's city-aliases.csv: the native spelling of a city, where it differs from the
English one, for every city an IATA airport serves. Evidence is Wikidata: airports (P238) and the
city each serves (P931), with the city's label in its country's official languages (P37).

    python3 tools/places/city_aliases.py query    # served.csv, langs.csv        (two SPARQL calls)
    python3 tools/places/city_aliases.py fetch    # labels.json, resumable, ~1 request a second
    python3 tools/places/city_aliases.py build    # writes the resource and prints the count

Intermediate files go to the working directory. Read the result before committing it: the filters
below remove administrative units and ambiguous spellings, and what is left is still worth a look.
"""
import collections, csv, gzip, json, os, pathlib, re, sys, time, unicodedata, urllib.parse, urllib.request

RESOURCES = pathlib.Path(__file__).resolve().parents[2] / "core/src/main/resources/places"
AGENT = {"User-Agent": "trip-ledger-research/0.1 (personal project)"}
SERVED = "SELECT ?iata ?c ?country WHERE { ?a wdt:P238 ?iata ; wdt:P931 ?c . OPTIONAL { ?c wdt:P17 ?country } }"
LANGUAGES = "SELECT ?country ?code WHERE { ?country wdt:P31 wd:Q3624078 ; wdt:P37 ?ol . ?ol wdt:P424 ?code }"


def query():
    for name, sparql in (("served.csv", SERVED), ("langs.csv", LANGUAGES)):
        url = "https://query.wikidata.org/sparql?" + urllib.parse.urlencode({"query": sparql})
        request = urllib.request.Request(url, headers={**AGENT, "Accept": "text/csv"})
        pathlib.Path(name).write_bytes(urllib.request.urlopen(request, timeout=120).read())


def fetch():
    langs = collections.defaultdict(set)
    for r in csv.DictReader(open("langs.csv")): langs[r["country"].rsplit("/", 1)[1]].add(r["code"])
    by_country = collections.defaultdict(set)
    for r in csv.DictReader(open("served.csv")):
        country = r["country"].rsplit("/", 1)[-1]
        if country in langs: by_country[country].add(r["c"].rsplit("/", 1)[1])
    labels = json.load(open("labels.json")) if os.path.exists("labels.json") else {}; errors = 0
    for country, ids in sorted(by_country.items()):
        codes = sorted(langs[country] | {"en"})[:50]
        ids = sorted(i for i in ids if i not in labels)
        for i in range(0, len(ids), 50):
            url = "https://www.wikidata.org/w/api.php?" + urllib.parse.urlencode({
                "action": "wbgetentities", "ids": "|".join(ids[i:i+50]), "props": "labels",
                "languages": "|".join(codes), "format": "json"})
            for attempt in range(6):
              try:
                req = urllib.request.Request(url, headers=AGENT)
                data = json.load(urllib.request.urlopen(req, timeout=30)); break
              except Exception as e:
                errors += 1
                time.sleep(10 * (attempt + 1))
            else:
                print("gave up", country); continue
            if "entities" not in data and errors < 4: print("no entities", str(data)[:200])
            for qid, ent in data.get("entities", {}).items():
                labels[qid] = {k: v["value"] for k, v in ent.get("labels", {}).items()}
            time.sleep(1.0)
    json.dump(labels, open("labels.json", "w"))
    print(len(labels), "labelled", errors, "errors")


def build():
    def fold(s): return re.sub(r"\s+", " ", "".join(c for c in unicodedata.normalize("NFD", s.lower()) if not unicodedata.combining(c))).strip()
    def latin(s): return all(("LATIN" in unicodedata.name(c, "")) or not c.isalpha() for c in s)
    LANGS = set("de fr it es pt nl pl cs sk sl hr sr bs sv da nb nn no fi et lv lt hu ro tr sq ca gl eu is ga lb mt id ms vi az uz tk af".split())
    SKIP_COUNTRY = {"Q30", "Q16"}       # US, Canada: Spanish/French/Hawaiian renderings of English names, not what a ticket says
    NOISE = re.compile(r"\b(kommune|commune|city of|ciudad de|bandar|bandaraya|kota|pulau|isla|ile|isola|aerodrome|parc|ville|bahia|campo|municipio|thanh pho|mairie)\b")
    ADMIN = re.compile(r"\b(municipality|province|district|department|division|region|county|islands?|parish|airport|station|national park|reserve|sub-region|archipelago|canton|battery|church|circuit|grand prix|port of|tower|beaches|handboll|sport|tricity|a|aldea|java|aceh|halmahera|norway|kuala lumpur|lombardy|rhineland-palatinate|trondelag|aland|connacht|connemara|castilla.la mancha|alt urgell|pelotas|city)\b")
    table = collections.defaultdict(set)
    for r in csv.reader(gzip.open(RESOURCES / "airports.csv.gz", "rt")):
        if len(r) > 2 and len(r[0]) == 3 and r[2].strip():
            table[fold(re.sub(r"\(.*?\)", " ", r[2].split("/")[0]))].add(r[0].upper())
    labels = json.load(open("labels.json"))
    langs = collections.defaultdict(set)
    for r in csv.DictReader(open("langs.csv")): langs[r["country"].rsplit("/", 1)[1]].add(r["code"])
    served = collections.defaultdict(set); country_of = {}
    for r in csv.DictReader(open("served.csv")):
        q = r["c"].rsplit("/", 1)[1]; served[q].add(r["iata"]); country_of[q] = r["country"].rsplit("/", 1)[-1]
    english = collections.defaultdict(set)
    for q, lab in labels.items():
        if "en" in lab: english[fold(lab["en"])].add(q)
    out = {}; clash = set()
    for q, lab in labels.items():
        country = country_of.get(q)
        if "en" not in lab or country in SKIP_COUNTRY: continue
        city = fold(lab["en"])
        if "," in city or "(" in city or "/" in city or ADMIN.search(city): continue
        for code in langs.get(country, set()) & LANGS:
            native = lab.get(code)
            if not native or not latin(native) or "(" in native or any(ch.isdigit() for ch in native): continue
            key = fold(native)
            if len(key) < 4 or key == city or len(key.split()) > 3 or NOISE.search(key) or "," in key: continue
            if english.get(key, set()) - {q}: continue                    # the spelling is another city's English name
            if table.get(key, set()) - served[q]: continue                # ...or the table's city for an airport elsewhere
            if key in out and out[key][0] != city: clash.add(key)
            out[key] = (city, code, sorted(served[q])[0])
    for k in clash: out.pop(k, None)
    DROP = set("aioun el atrouss ascension de guarayos chag'charon curuzu cuatia f'derick gaigirgordub granges huye kruunupyynjoki lansisatama la gran sabana la uribe mahon port elizabeth vila do maio el coca achutupu carti sugdupu ustupu mulatupu djoemoe peleloe tepoe uaco cungo puka puka richard-toll port-vila nieuw-nickerie kasongo-lunda mbujimayi ngandajika ndele nezeto saint-barthelemy sao joao del-rei quincemil xalapa-enriquez tichitt tidjikdja zouerate selibabi tadjourah okandja podujeve vilanculos chocue cuito nacala porto palma de mallorca perico de jujuy santiago de chile cartagena de indias denis futuna mare tiga aniwa belep ambae malekula kemaman kreis kleve".split("  ")[0].split(" ")) if False else {
     "aioun el atrouss","ascension de guarayos","chag'charon","curuzu cuatia","f'derick","gaigirgordub","granges","huye","kruunupyynjoki","lansisatama","la gran sabana","la uribe","mahon","port elizabeth","vila do maio","el coca","achutupu","carti sugdupu","ustupu","mulatupu","djoemoe","peleloe tepoe","uaco cungo","puka puka","richard-toll","port-vila","nieuw-nickerie","kasongo-lunda","mbujimayi","ngandajika","ndele","nezeto","saint-barthelemy","sao joao del-rei","quincemil","xalapa-enriquez","tichitt","tidjikdja","zouerate","selibabi","tadjourah","okandja","podujeve","vilanculos","chocue","cuito","nacala porto","kreis kleve","bajo bidasoa","trøndelag fylke","ilha de corisco","ilha do principe","ilha do sal","sitten","uttis","enare","hofn i hornafirði","s:t michel"}
    for k in DROP: out.pop(k, None)
    # Confirmed by hand against the same Wikidata labels; the automatic pass drops them because the
    # spelling is also some small town's English name (Roma, Queensland) or the batch returned no label.
    for k, v in {"roma": ("rome", "it", "FCO"), fold("København"): ("copenhagen", "da", "CPH")}.items(): out[k] = v
    rows = sorted(out.items())
    with open(RESOURCES / "city-aliases.csv", "w", newline="") as f:
        w = csv.writer(f, lineterminator="\n"); w.writerow(["alias", "city", "language", "airport"])
        for k, (city, code, iata) in rows: w.writerow([k, city, code, iata])
    print(len(rows), "aliases;", len(clash), "ambiguous dropped")


if __name__ == "__main__":
    {"query": query, "fetch": fetch, "build": build}[sys.argv[1]]()
