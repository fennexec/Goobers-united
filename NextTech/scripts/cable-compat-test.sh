#!/usr/bin/env bash
# NexTech cable format compatibility test (H1): the typed cable attachment against the real
# v0.1.0-alpha.1 build.
#
#   1. New build (gametest source set, -Dnextech.compat): a flat world with three force-loaded chunks,
#      each holding two diagnostic devices linked by four network cables (one inside stone).
#        A (chunk 1250,1250): network only, stored as format version 1;
#        B (chunk 1252,1250): plus an energy copper cell (on a network cell's position) and an energy
#                             reinforced cell, written by the new encoder: format version 2;
#        C (chunk 1258,1250): the same as B, far enough from A and B to unload on its own.
#      Dump D0 (scripts/cable_compat_dump.py: the raw attachment fields and tag types, the region
#      timestamps, and the saved `wired` links of nextech_network.dat).
#   2. v0.1.0-alpha.1 (built from the tag with `git archive`, read-only on this repository) loads the
#      world: A's cables trace; B's read unknown; a cable placement and a removal in B are refused;
#      an unrelated block in B is changed (the chunk is saved again); C is loaded and unloaded without
#      any change; save and stop. The log must not contain "Skipping invalid attachments". Dump D1.
#   3. New build reloads: B and C read as version 2 with both energy cells and their network cables
#      still connected. Dump D2.
#   H3: a router hung from the ceiling (face=ceiling, facing=west) in A keeps its device identity
#   through alpha.1 (which has no mounting: it sees a plain router and saves it without the mount)
#   and comes back on the new build with the deliberate default, floor / north.
#   Pass: the cable attachment of A, B and C (every field, value and tag type) and the saved wired
#   links are identical in D0, D1 and D2, and B's region timestamp shows it was rewritten by alpha.1.
#
# Usage: scripts/cable-compat-test.sh   (NEXTECH_GRADLE_FLAGS=--offline for no network access)
#        NEXTECH_ALPHA_DIR=<dir> reuses an existing alpha.1 source tree.
# Exit code 0 = all checks passed. Logs: nextech-mod/run/cable-compat/*.log
set -u -o pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="$ROOT/nextech-mod/run/cable-compat"
NEW_RUN="$BASE/server"
ALPHA="${NEXTECH_ALPHA_DIR:-$BASE/alpha1}"
ALPHA_RUN="$ALPHA/nextech-mod/run/integration"
LEVEL="compat-world"
FIFO="$BASE/console.fifo"
DUMP="$ROOT/scripts/cable_compat_dump.py"
Y=100; Z=20008
AX=20000; BX=20032; CX=20128            # chunks 1250, 1252 and 1258 (z chunk 1250)
CHUNKS="1250,1250 1252,1250 1258,1250"
PASS=0; FAIL=0; SERVER_PID=""; LOG=""; MARKFILE="$BASE/.mark"

check() { if [ "$2" -eq 0 ]; then echo "  PASS  $1"; PASS=$((PASS + 1)); else echo "  FAIL  $1"; FAIL=$((FAIL + 1)); fi; }
send() { echo "$1" >&3; }
wait_for_log() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	grep -qE "$1" "$LOG" 2>/dev/null && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
after_marker() { awk -v m="$(cat "$MARKFILE")" 'found{print} index($0, m){found=1}' "$LOG"; }
wait_for() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	after_marker | grep -qE "$1" && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
mark() { local m="CC_MARK_$(date +%s%N)_$RANDOM"; echo "$m" > "$MARKFILE"; send "say $m"; wait_for_log "$m" 30 >/dev/null; }
ask() { # ask <command> <regex to wait for> ; prints the output after the marker
	mark; send "$1"; wait_for "$2" 20 >/dev/null; after_marker; }

start() { # start <project dir> <gradle task> <log name>
	LOG="$BASE/$3.log"; : > "$MARKFILE"
	rm -f "$FIFO"; mkfifo "$FIFO"
	(cd "$1" && exec ./gradlew --console=plain -q ${NEXTECH_GRADLE_FLAGS:-} "$2" < "$FIFO" > "$LOG" 2>&1) &
	SERVER_PID=$!
	exec 3>"$FIFO"
	if ! wait_for_log 'Done \(' 600; then echo "Server did not start (see $LOG)"; tail -30 "$LOG"; exit 2; fi
	sleep 1; mark
}
stop() {
	send "save-all flush"; sleep 2; send "stop"
	local deadline=$((SECONDS + 120))
	while kill -0 "$SERVER_PID" 2>/dev/null && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
	exec 3>&-
	kill -0 "$SERVER_PID" 2>/dev/null && { echo "Server did not stop; killing"; kill "$SERVER_PID"; }
	wait "$SERVER_PID" 2>/dev/null; SERVER_PID=""; rm -f "$FIFO"
}
trap 'exec 3>&- 2>/dev/null; [ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null; rm -f "$FIFO" "$MARKFILE"' EXIT

properties() { # properties <run dir>
	mkdir -p "$1"; echo "eula=true" > "$1/eula.txt"
	cat > "$1/server.properties" <<PROPS
level-name=$LEVEL
level-type=minecraft\:flat
generator-settings={"biome"\:"minecraft\:plains","layers"\:[{"block"\:"minecraft\:bedrock","height"\:1},{"block"\:"minecraft\:stone","height"\:3}]}
online-mode=false
pause-when-empty-seconds=0
spawn-protection=0
view-distance=4
simulation-distance=4
max-tick-time=-1
PROPS
}
dump() { python3 -I "$DUMP" "$1/$LEVEL" $CHUNKS > "$BASE/$2.json"; }
cables_of() { # cables_of <dump name> <chunk> : the attachment fields as one JSON line
	python3 -I -c 'import json,sys; d=json.load(open(sys.argv[1])); print(json.dumps(d["chunks"][sys.argv[2]]["cables"], sort_keys=True))' "$BASE/$1.json" "$2"; }
field_of() { python3 -I -c 'import json,sys; d=json.load(open(sys.argv[1])); c=d["chunks"][sys.argv[2]]
print(next((f["value"] for f in c["cables"] or [] if f["key"]==sys.argv[3]), None) if sys.argv[3]!="timestamp" else c["timestamp"])' "$BASE/$1.json" "$2" "$3"; }
wired_of() { python3 -I -c 'import json,sys; print(json.dumps(json.load(open(sys.argv[1]))["wired"], sort_keys=True))' "$BASE/$1.json"; }

port_connected() { ask "nextech cable info $1 $Y $Z" " port 0: " | grep -q " port 0: connected to "; }
wait_until() { local n=$1; shift; for _ in $(seq 1 "$n"); do if "$@"; then return 0; fi; sleep 1; done; return 1; }

build_chunk() { # build_chunk <x0> : devices at x0+2 and x0+7, cables x0+3..x0+6 (x0+4 inside stone)
	local x0=$1
	send "forceload add $x0 $Z"; sleep 2
	send "setblock $((x0 + 4)) $Y $Z minecraft:stone"
	send "setblock $((x0 + 2)) $Y $Z nextech:diagnostic_device"
	send "setblock $((x0 + 7)) $Y $Z nextech:diagnostic_device"; sleep 2
	local ok=0
	for x in $((x0 + 3)) $((x0 + 4)) $((x0 + 5)) $((x0 + 6)); do
		ask "nextech cable place $x $Y $Z" "Cable placed|cannot|could not|already|not loaded" | grep -q "Cable placed" || ok=1
	done
	check "cables placed in chunk at x=$x0" "$ok"
	check "the two devices at x=$x0 are connected by the cable" "$(wait_until 20 port_connected $((x0 + 2)); echo $?)"
}

mkdir -p "$BASE"
rm -rf "$NEW_RUN/$LEVEL" "$ALPHA_RUN/$LEVEL"

# ------------------------------------------------------------------ alpha.1 source tree
if [ ! -f "$ALPHA/settings.gradle" ]; then
	echo "== Extracting v0.1.0-alpha.1 into $ALPHA"
	mkdir -p "$ALPHA" && git -C "$ROOT" archive v0.1.0-alpha.1 | tar -x -C "$ALPHA" || { echo "cannot extract the tag"; exit 2; }
fi
check "alpha.1 tree has the frozen cable codec" "$(diff -q "$ALPHA/nextech-mod/src/main/java/dev/nextech/mod/cable/CableAttachment.java" \
	<(git -C "$ROOT" show v0.1.0-alpha.1:nextech-mod/src/main/java/dev/nextech/mod/cable/CableAttachment.java) >/dev/null; echo $?)"

# ------------------------------------------------------------------ 1. new build writes v1 and v2
echo "== Session 1: new build"
properties "$NEW_RUN"
start "$ROOT" :nextech-mod:runCableCompatServer new-1
build_chunk $AX; build_chunk $BX; build_chunk $CX
for x0 in $BX $CX; do
	ask "nextechtest cable put $((x0 + 4)) $Y $Z 1 0" "compat: put|compat: no" >/dev/null
	ask "nextechtest cable put $((x0 + 10)) $Y $Z 2 0" "compat: put|compat: no" >/dev/null
done
check "A is stored as version 1" "$(ask "nextechtest cable fields $AX $Y $Z" "compat fields" | grep -q "version=1 "; echo $?)"
check "B is stored as version 2" "$(ask "nextechtest cable fields $BX $Y $Z" "compat fields" | grep -q "version=2 "; echo $?)"
check "C is stored as version 2" "$(ask "nextechtest cable fields $CX $Y $Z" "compat fields" | grep -q "version=2 "; echo $?)"
check "B: network cables still connected beside the energy cells" "$(wait_until 10 port_connected $((BX + 2)); echo $?)"
check "B: the analyzer line shows the layers" "$(ask "nextech cable info $((BX + 4)) $Y $Z" "chunk layers|cable: " | grep -q "chunk layers: format v2, network 4, energy copper 1, energy reinforced 1"; echo $?)"
RX=$((AX + 10))
router_id() { ask "nextech device at $RX $Y $Z" "Device [0-9a-f-]{36}|No such device|No device" | grep -oE "Device [0-9a-f-]{36}" | head -1; }
block_is() { ask "execute if block $RX $Y $Z $1" "Test passed|Test failed" | grep -q "Test passed"; }
send "setblock $RX $((Y + 1)) $Z minecraft:stone"
send "setblock $RX $Y $Z nextech:router[face=ceiling,facing=west]"; sleep 2
ROUTER_ID="$(router_id)"
check "mounted router bound ($ROUTER_ID)" "$([ -n "$ROUTER_ID" ]; echo $?)"
check "mounted router: face=ceiling, facing=west" "$(block_is "nextech:router[face=ceiling,facing=west]"; echo $?)"
stop
dump "$NEW_RUN" d0
cell_count() { python3 -I -c 'import json,sys; d=json.load(open(sys.argv[1])); print(len(next(f["value"] for f in d["chunks"][sys.argv[2]]["cables"] if f["key"]=="cells")))' "$BASE/$1.json" "$2"; }
check "D0: B's attachment is version 2 with 6 cells" "$([ "$(field_of d0 1252,1250 version)" == 2 ] && [ "$(cell_count d0 1252,1250)" == 6 ]; echo $?)"
check "D0: A's attachment is version 1 with 4 cells" "$([ "$(field_of d0 1250,1250 version)" == 1 ] && [ "$(cell_count d0 1250,1250)" == 4 ]; echo $?)"
check "D0: the saved links include all three cables" "$([ "$(python3 -I -c 'import json,sys; print(len(json.load(open(sys.argv[1]))["wired"] or []))' "$BASE/d0.json")" -ge 3 ]; echo $?)"

# ------------------------------------------------------------------ 2. alpha.1 loads, edits, saves
echo "== Session 2: v0.1.0-alpha.1"
properties "$ALPHA_RUN"
cp -r "$NEW_RUN/$LEVEL" "$ALPHA_RUN/$LEVEL"
start "$ALPHA" :nextech-mod:runIntegrationServer alpha-2
check "alpha.1 started" "$(grep -q 'NexTech API' "$LOG"; echo $?)"
send "forceload add $AX $Z"; send "forceload add $BX $Z"; sleep 3
check "alpha.1: A (version 1) still traces its cable" "$(wait_until 20 port_connected $((AX + 2)); echo $?)"
check "alpha.1: B (version 2) reads unknown" "$(ask "nextech cable info $((BX + 5)) $Y $Z" " cable: " | grep -q " cable: unknown"; echo $?)"
check "alpha.1: placing a cable in B is refused" "$(ask "nextech cable place $((BX + 12)) $Y $Z" "Cable placed|not loaded|damaged|cannot|could not" | grep -q "not loaded or its cable data is damaged"; echo $?)"
removal="$(ask "nextech cable remove $((BX + 5)) $Y $Z" "Cable removed|not loaded|damaged|no cable")"
check "alpha.1: removing a cable in B is refused" "$(! grep -q "Cable removed" <<< "$removal" && grep -q "not loaded or its cable data is damaged" <<< "$removal"; echo $?)"
send "setblock $((BX + 13)) $Y $Z minecraft:glass"; sleep 1
check "alpha.1: the mounted router is the same device" "$([ "$(router_id)" == "$ROUTER_ID" ]; echo $?)"
check "alpha.1: it sees a plain router" "$(block_is "nextech:router"; echo $?)"
send "setblock $((AX + 13)) $Y $Z minecraft:glass"; sleep 1 # A is saved again by alpha.1
send "forceload add $CX $Z"; sleep 3
check "alpha.1: C loaded" "$(ask "nextech chunk $CX $Y $Z" " players: " | grep -q "loaded=true"; echo $?)"
send "forceload remove $CX $Z"
unloaded() { ask "nextech chunk $CX $Y $Z" " players: " | grep -q "loaded=false"; }
check "alpha.1: C unloaded again without a change" "$(wait_until 60 unloaded; echo $?)"
sleep 2; stop
check "alpha.1 never skipped an attachment" "$(grep -q 'Skipping invalid attachments' "$LOG"; [ $? -ne 0 ]; echo $?)"
check "alpha.1 logged no cable attachment error" "$(grep -iE 'nextech:cables' "$LOG" | grep -qiE 'error|invalid|fail'; [ $? -ne 0 ]; echo $?)"
dump "$ALPHA_RUN" d1

# ------------------------------------------------------------------ 3. new build reloads
echo "== Session 3: new build again"
rm -rf "$NEW_RUN/$LEVEL"; cp -r "$ALPHA_RUN/$LEVEL" "$NEW_RUN/$LEVEL"
start "$ROOT" :nextech-mod:runCableCompatServer new-3
send "forceload add $AX $Z"; send "forceload add $BX $Z"; send "forceload add $CX $Z"; sleep 3
check "new build: the router is still the same device" "$([ "$(router_id)" == "$ROUTER_ID" ]; echo $?)"
check "new build: its mount came back as the default, floor / north" "$(block_is "nextech:router[face=floor,facing=north]"; echo $?)"
check "new build: B's cables connected again" "$(wait_until 20 port_connected $((BX + 2)); echo $?)"
check "new build: C's cables connected again" "$(wait_until 20 port_connected $((CX + 2)); echo $?)"
check "new build: B's energy cells are back" "$(ask "nextech cable info $((BX + 4)) $Y $Z" "chunk layers|cable: " | grep -q "chunk layers: format v2, network 4, energy copper 1, energy reinforced 1"; echo $?)"
stop
dump "$NEW_RUN" d2

# ------------------------------------------------------------------ comparisons
for c in $CHUNKS; do
	check "chunk $c: attachment identical after alpha.1 (D0 = D1)" "$([ "$(cables_of d0 "$c")" == "$(cables_of d1 "$c")" ] && [ "$(cables_of d0 "$c")" != "null" ]; echo $?)"
	check "chunk $c: attachment identical after the new build again (D1 = D2)" "$([ "$(cables_of d1 "$c")" == "$(cables_of d2 "$c")" ]; echo $?)"
done
check "B was saved again by alpha.1 (region timestamp changed)" "$([ "$(field_of d0 1252,1250 timestamp)" != "$(field_of d1 1252,1250 timestamp)" ]; echo $?)"
echo "  info  C region timestamp D0 $(field_of d0 1258,1250 timestamp), D1 $(field_of d1 1258,1250 timestamp) (alpha.1 may save a loaded chunk without any change)"
check "saved wired links identical (D0 = D1 = D2)" "$([ "$(wired_of d0)" == "$(wired_of d1)" ] && [ "$(wired_of d1)" == "$(wired_of d2)" ]; echo $?)"
check "the eight stored fields and their tag types" "$(python3 -I -c '
import json,sys
d=json.load(open(sys.argv[1]))
want={"version":"int","gen":"long","log_msb":"long","log_lsb":"long","log_seq":"long","crc":"int","cells":"int_array","damaged":"int_array"}
ok=all({f["key"]:f["type"] for f in c["cables"]}=={k:v for k,v in want.items() if k in {f["key"] for f in c["cables"]}} and set(f["key"] for f in c["cables"])<=set(want) for c in d["chunks"].values())
sys.exit(0 if ok else 1)' "$BASE/d1.json"; echo $?)"

echo "Cable compatibility test: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
