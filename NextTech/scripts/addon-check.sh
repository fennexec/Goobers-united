#!/usr/bin/env bash
# Does NexTech still work for addons? Compares the public API with api/nextech.txt, publishes this NexTech into a folder of its
# own (never ~/.m2) and builds the example addon against it, as a separate project, with its tests in a real server world.
#
# Usage: scripts/addon-check.sh [--pictures]   (under a minute; --pictures also starts the game and takes the example's pictures)
#        NEXTECH_GRADLE_FLAGS=--offline for no network access
# Exit code 0 = addons are fine.
set -eu -o pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; REPO="$ROOT/build/addon-check/m2"; EXAMPLE="$ROOT/examples/moodlamp"
VERSION="$(sed -n 's/^mod_version=//p' "$ROOT/gradle.properties")"
for name in minecraft_version loader_version loom_version fabric_api_version; do
	[ "$(grep "^$name=" "$ROOT/gradle.properties")" = "$(grep "^$name=" "$EXAMPLE/gradle.properties")" ] || { echo "FAIL  $name differs from NexTech's in $EXAMPLE/gradle.properties"; exit 1; }
done
grep -qx "nextech_version=$VERSION" "$EXAMPLE/gradle.properties" || { echo "FAIL  nextech_version in $EXAMPLE/gradle.properties is not $VERSION"; exit 1; }
if grep -rhoE 'dev\.nextech\.(core|mod)\.[A-Za-z.]+' "$EXAMPLE/src" | grep -vE '^dev\.nextech\.mod\.(api\.|device\.DeviceHostBlock)'; then
	echo "FAIL  the example uses the internal classes above"; exit 1
fi
rm -rf "$REPO"
cd "$ROOT"; ./gradlew ${NEXTECH_GRADLE_FLAGS:-} --console=plain -q "-Dmaven.repo.local=$REPO" apiCheck publishToMavenLocal
echo "PASS  the API is what api/nextech.txt says"
# Loom keeps the NexTech it once prepared for a version; the content may be new under the same version
rm -rf "$EXAMPLE/.gradle/loom-cache/remapped_mods"
cd "$EXAMPLE"; ./gradlew ${NEXTECH_GRADLE_FLAGS:-} --console=plain "-Dmaven.repo.local=$REPO" build $([ "${1:-}" = --pictures ] && echo runClientGameTest) > "$ROOT/build/addon-check/example.log" 2>&1 \
	|| { grep -E 'error:|required tests failed|   - |went wrong|AssertionError' -A3 "$ROOT/build/addon-check/example.log" | head -40; echo "FAIL  the example addon (log: build/addon-check/example.log)"; exit 1; }
echo "PASS  the example addon builds and its tests pass"
