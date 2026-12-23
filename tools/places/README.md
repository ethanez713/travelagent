# Airport table generator

Writes `core/src/main/resources/places/airports.csv.gz` — every OurAirports row with an IATA
code, resolved to an IANA timezone. Run by hand when tzdata or the airport list moves; the
asset is committed and nothing in the build depends on this project.

It is deliberately outside the root `settings.gradle.kts`: `timeshape` is a 23 MB jar of
boundary polygons that must never reach the phone, and keeping it out of the build graph is
also what keeps it out of `gradle/verification-metadata.xml`.

```
curl -sSLo /tmp/airports.csv https://davidmegginson.github.io/ourairports-data/airports.csv
./gradlew -p tools/places run --args="/tmp/airports.csv \
  $PWD/core/src/main/resources/places/airports.csv.gz"
```

It prints `resolved=… unresolved=… bytes=…`. A non-zero `unresolved` means a coordinate fell
outside every timezone polygon; the row is dropped rather than guessed at.
