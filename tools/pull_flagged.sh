#!/bin/bash
# Copies the mail you labelled "Trip Ledger" that no rule could parse off the phone into the
# gitignored corpus/flagged/, then prints one masked line per message. Message bodies never
# reach the terminal. Needs adb and a debug build of the app, which is what run-as can read.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f ~/android-tooling/env.sh ] && source ~/android-tooling/env.sh >/dev/null
package=com.ezhou.travelagent

attached=$(adb devices | awk '$2=="device"{print $1}')
[ -n "$attached" ] || { echo "no phone attached" >&2; exit 1; }
serial=
for candidate in $attached; do
    if adb -s "$candidate" shell run-as "$package" true </dev/null >/dev/null 2>&1; then
        serial=$candidate
        break
    fi
done
[ -n "$serial" ] || { echo "no attached phone has a debug build of $package" >&2; exit 1; }

flagged=$(adb -s "$serial" shell run-as "$package" find files -maxdepth 1 -name flagged)
[ -n "$flagged" ] || { echo "nothing flagged on the phone"; exit 0; }

umask 077
mkdir -p corpus/flagged
adb -s "$serial" exec-out run-as "$package" tar -C files -cf - flagged | tar -C corpus -xf -
find corpus/flagged -type d -exec chmod 700 {} +
find corpus/flagged -type f -exec chmod 600 {} +

shopt -s nullglob
messages=(corpus/flagged/*/*.eml)
echo "${#messages[@]} flagged message(s) in corpus/flagged/"
[ ${#messages[@]} -gt 0 ] || exit 0
./gradlew -q :cli:installDist
./cli/build/install/cli/bin/cli parse --shape "${messages[@]}"
