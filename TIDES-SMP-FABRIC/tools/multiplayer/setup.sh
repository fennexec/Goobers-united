#!/usr/bin/env bash
# Make a throwaway copy of the project with the test driver in it.
# Usage: tools/multiplayer/setup.sh <empty scratch directory>
set -euo pipefail
src=$(cd "$(dirname "$0")/../.." && pwd)
dest=${1:?give a scratch directory}
mkdir -p "$dest/run/client" "$dest/run/client2" "$dest/run/server/world/datapacks" "$dest/run/server/config"
cp -r "$src"/{build.gradle,settings.gradle,gradle.properties,gradlew,gradle,libs,src,scripts} "$dest/"
cp "$src"/tools/multiplayer/{drive.py,common.py,start.sh} "$dest/"
cp "$src/tools/multiplayer/Driver.java" "$dest/src/client/java/dev/grimm/tides/client/"
sed -i 's/public void onInitializeClient() {/public void onInitializeClient() {\n\t\tDriver.init();/' \
	"$dest/src/client/java/dev/grimm/tides/client/TidesSMPClient.java"
cp -r "$src/tools/testkit" "$dest/run/server/world/datapacks/testkit"
# The copy needs no test source sets.
python3 -I - "$dest/build.gradle" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read().replace('-Xmx2G', '-Xmx1G')
s = re.sub(r'\ntest \{.*?\n\}\n', '\n', s, flags=re.S)
a = s.index('fabricApi {'); i = s.index('{', a); depth = 0
while True:
    depth += s[i] == '{'; depth -= s[i] == '}'; i += 1
    if depth == 0: break
s = s[:a] + s[i:]
s = s.replace('testImplementation "net.fabricmc:fabric-loader-junit:${project.loader_version}"', '')
open(p, 'w').write(s)
PY
echo 'eula=true' > "$dest/run/server/eula.txt"   # already accepted by the owner for local development
cat > "$dest/run/server/server.properties" <<'PROPS'
online-mode=false
server-ip=127.0.0.1
server-port=25599
white-list=false
enforce-secure-profile=false
level-type=minecraft\:flat
difficulty=easy
spawn-protection=0
spawn-monsters=false
view-distance=6
PROPS
cat > "$dest/run/server/config/tides.json" <<'JSON'
{ "combat": { "playerSeconds": 5, "mobSeconds": 5 },
  "lifesteal": { "pairCooldownMinutes": 1, "windowMinutes": 5, "minVictimPlayMinutes": 0 },
  "domain": { "chargeSeconds": 60 },
  "abilities": { "bloodSight": 10, "parry": 10, "longHunt": 10, "jaws": 10, "jawsMiss": 5, "spark": 5,
    "stepCharge": 5, "cleanse": 10, "rekindle": 10, "rekindleAscended": 8, "headRecharge": 10, "rebirth": 60 } }
JSON
echo "Ready: $dest  (./start.sh server, then ./start.sh clients)"
