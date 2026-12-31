#!/usr/bin/env bash
# Makes a copy of the project with the smoke test in it, in the folder given, and downloads the other mods it needs.
# Then start it there with: ./gradlew runClient
set -euo pipefail
from="$(cd "$(dirname "$0")/.." && pwd)"; to="$1"
[ ! -e "$to" ] || { echo "$to exists already"; exit 1; }
mkdir -p "$to/libs" "$to/run"
cp -R "$from/src" "$from/gradle" "$from/gradlew" "$from/gradlew.bat" "$from/build.gradle" "$from/settings.gradle" "$from/gradle.properties" "$to/"
cp -R "$from/smoketest/src/smoketest" "$to/src/"
cp "$from/smoketest/options.txt" "$to/run/"
cat "$from/smoketest/build.gradle.snippet" >> "$to/build.gradle"
while read -r sum url; do
  sum="${sum//$'\r'/}"; url="${url//$'\r'/}"
  [ -n "$sum" ] || continue
  file="$to/libs/$(basename "$url")"
  curl -fsSL --retry 3 -o "$file" "$url"
  got="$( (sha256sum "$file" 2>/dev/null || shasum -a 256 "$file") | tr -d '\\' | cut -c1-64)"
  [ "$got" = "$sum" ] || { echo "Wrong checksum: $file $got"; exit 1; }
done < "$from/smoketest/mods.txt"
