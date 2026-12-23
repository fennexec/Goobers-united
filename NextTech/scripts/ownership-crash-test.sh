#!/usr/bin/env bash
# NexTech ownership crash harness (docs/BATTERY_BANKS.md §8.3, §8.7; phase 2).
#
# Process-level: a real dedicated server (gametest source set, -Dnextech.ownershipcrash=true) on its
# own flat worlds. For every case the harness
#   1. starts the server on a fresh world, force-loads one chunk, saves everything once (baseline),
#      and turns automatic saving off (/save-off), so nothing reaches disk unless the harness asks;
#   2. places a battery as a real player object through setPlacedBy (/nextechcrash place);
#   3. writes exactly the chosen persistence boundaries (/nextechcrash save chunks|r|f|leveldat:
#      region chunks C, registry R, device state F, level.dat), each with vanilla's own in-place write;
#   4. kills the server JVM with kill -9 (its own pid, from /nextechcrash pid);
#   5. restarts it on the same world, reads the device's ownership through
#      /nextech device ownership show, flushes a save, and reads R and F back from the files on disk
#      (scripts/ownership_dump.py) to check the ownership state and the retained evidence.
#
# Cases:
#   A  the seven-step crash: C saved after the bind, R F level.dat not  -> unknown, claim kept as evidence
#   B  C and level.dat saved after placement, R and F lost              -> owner recovered from the claim
#   C  C and R saved, F lost                                            -> owner kept, F backfilled
#   D  C and F saved, R lost, level.dat older than the claim            -> owner recovered from the valid F
#                                                                          snapshot; the expired claim adds nothing
#   D2 C, F and level.dat saved, R lost                                 -> owner recovered (F and claim agree)
#   E  conflict write fails, fallback retained, saved, crash            -> unknown, fallback fields on disk
#   F1 conflict and fallback fail (NOT_RETAINED), crash before a save   -> unknown again after restart
#   F2 NOT_RETAINED, then a flushed save, crash                         -> R unknown on disk absorbs F
#
# Usage: NEXTECH_GRADLE_FLAGS=--offline scripts/ownership-crash-test.sh [case ...]
# Exit code 0 = every check passed. Logs and worlds: nextech-mod/run/ownership-crash/
set -u -o pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="$ROOT/nextech-mod/run/ownership-crash"
RUN="$BASE/server"
FIFO="$BASE/console.fifo"
DUMP="$ROOT/scripts/ownership_dump.py"
X=1000; Y=-60; Z=1000; CX=1006
PASS=0; FAIL=0; SERVER_PID=""; JVM_PID=""; LOG=""; MARKFILE="$BASE/.mark"; LEVEL=""

check() { if [ "$2" -eq 0 ]; then echo "  PASS  $1"; PASS=$((PASS + 1)); else echo "  FAIL  $1"; FAIL=$((FAIL + 1)); fi; }
send() { echo "$1" >&3; }
wait_for_log() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	grep -qE "$1" "$LOG" 2>/dev/null && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
after_marker() { awk -v m="$(cat "$MARKFILE")" 'found{print} index($0, m){found=1}' "$LOG"; }
wait_for() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	after_marker | grep -qE "$1" && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
mark() { local m="OC_MARK_$(date +%s%N)_$RANDOM"; echo "$m" > "$MARKFILE"; send "say $m"; wait_for_log "$m" 30 >/dev/null; }
ask() { mark; send "$1"; wait_for "$2" 30 >/dev/null; after_marker; }

properties() {
	mkdir -p "$RUN"; echo "eula=true" > "$RUN/eula.txt"
	cat > "$RUN/server.properties" <<PROPS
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

start() { # start <log name>
	LOG="$BASE/$1.log"; : > "$MARKFILE"
	rm -f "$FIFO"; mkfifo "$FIFO"
	(cd "$ROOT" && exec ./gradlew --console=plain -q ${NEXTECH_GRADLE_FLAGS:-} :nextech-mod:runOwnershipCrashServer < "$FIFO" > "$LOG" 2>&1) &
	SERVER_PID=$!
	exec 3>"$FIFO"
	if ! wait_for_log 'Done \(' 600; then echo "Server did not start (see $LOG)"; tail -30 "$LOG"; exit 2; fi
	sleep 1; mark
	JVM_PID=$(ask "nextechcrash pid" "crash: pid [0-9]+" | grep -oE "crash: pid [0-9]+" | tail -1 | awk '{print $3}')
}
stop() {
	send "save-all flush"; sleep 2; send "stop"
	local deadline=$((SECONDS + 120))
	while kill -0 "$SERVER_PID" 2>/dev/null && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
	exec 3>&-
	kill -0 "$SERVER_PID" 2>/dev/null && { echo "Server did not stop; killing gradle client"; kill "$SERVER_PID"; }
	wait "$SERVER_PID" 2>/dev/null; SERVER_PID=""; rm -f "$FIFO"
	if [ -n "$JVM_PID" ] && kill -0 "$JVM_PID" 2>/dev/null; then echo "Server JVM $JVM_PID still running; killing it"; kill -9 "$JVM_PID"; fi
	JVM_PID=""
}
crash() { # kill -9 the server JVM itself (not the gradle client), then let the client end
	local pid="$JVM_PID"
	if [ -z "$pid" ]; then echo "no server pid"; exit 2; fi
	kill -9 "$pid"
	local deadline=$((SECONDS + 120))
	while kill -0 "$SERVER_PID" 2>/dev/null && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
	exec 3>&-; wait "$SERVER_PID" 2>/dev/null; SERVER_PID=""; rm -f "$FIFO"
	JVM_PID=""
	echo "  (killed server pid $pid with SIGKILL)"
}
trap 'exec 3>&- 2>/dev/null; [ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null; [ -n "$JVM_PID" ] && kill -9 "$JVM_PID" 2>/dev/null; rm -f "$FIFO" "$MARKFILE"' EXIT

boot() { # boot <case>: fresh world, baseline save, automatic saving off
	LEVEL="own-$1"; rm -rf "${RUN:?}/$LEVEL"; properties
	start "$1-before"
	send "forceload add $X $Z"; sleep 2
	ask "save-all flush" "Saved the game" > /dev/null
	ask "save-off" "Automatic saving is now disabled" > /dev/null
}
place() { # place <x>: battery by player alice; prints "<device id> <player uuid>"
	local placed out id
	placed=$(ask "nextechcrash place $1 $Y $Z alice" "crash: placed by" | grep -oE "placed by [0-9a-f-]+" | tail -1 | awk '{print $3}')
	sleep 3
	out=$(ask "nextechcrash id $1 $Y $Z" "crash: id ")
	id=$(echo "$out" | grep -oE "crash: id [0-9a-f-]+" | tail -1 | awk '{print $3}')
	echo "$id $placed"
}
saves() { for w in "$@"; do ask "nextechcrash save $w" "crash: saved $w|failed" > /dev/null; done; }
restart() { # restart <case> <id>: start again on the same world; sets SHOW to the device's ownership show output
	start "$1-after"
	sleep 4
	SHOW=$(ask "nextech device ownership show $2" "evidence: " | grep -E "Device |evidence:|#[0-9]+ |registry fallback|snapshot \(")
	echo "$SHOW" | sed 's/^/    /'
	ask "save-all flush" "Saved the game" > /dev/null
}
dump() { python3 -I "$DUMP" "$RUN/$LEVEL" "$1"; }
jq_py() { python3 -I -c "import json,sys; d=json.loads(sys.argv[1]); print($2)" "$1"; }

case_A() {
	echo "== A: seven-step crash (C saved after bind; R, F, level.dat not)"
	boot A; read -r ID ALICE < <(place $X)
	saves chunks; crash
	restart A "$ID"
	echo "$SHOW" | grep -q "OWNERSHIP_UNKNOWN"; check "A: ownership unknown after restart" $?
	J=$(dump "$ID")
	[ "$(jq_py "$J" "d['record'] and d['record'].get('owner_state')")" = "OWNERSHIP_UNKNOWN" ]; check "A: R on disk: OWNERSHIP_UNKNOWN" $?
	[ "$(jq_py "$J" "any(c['reason']=='CLAIM_UNTRUSTED' and c.get('claim',{}).get('owner')=='$ALICE' for c in (d['conflicts'] or []))")" = "True" ]
	check "A: F on disk: CLAIM_UNTRUSTED conflict holding the claim of the placer" $?
	stop
}
case_B() {
	echo "== B: C and level.dat saved after placement, R and F lost"
	boot B; read -r ID ALICE < <(place $X)
	saves chunks leveldat; crash
	restart B "$ID"
	echo "$SHOW" | grep -q "KNOWN_OWNER $ALICE"; check "B: owner recovered from the trusted claim" $?
	J=$(dump "$ID")
	[ "$(jq_py "$J" "d['record']['owner']")" = "$ALICE" ]; check "B: R on disk: owner alice" $?
	[ "$(jq_py "$J" "d['snapshot']['state']+' '+d['snapshot']['origin']")" = "KNOWN_OWNER RECOVERED" ]; check "B: F on disk: snapshot recovered" $?
	stop
}
case_C() {
	echo "== C: C and R saved, F lost"
	boot C; read -r ID ALICE < <(place $X)
	saves chunks r; crash
	restart C "$ID"
	echo "$SHOW" | grep -q "KNOWN_OWNER $ALICE"; check "C: owner kept (R)" $?
	J=$(dump "$ID")
	[ "$(jq_py "$J" "d['snapshot']['state']+' '+d['snapshot']['owner']+' '+d['snapshot']['origin']")" = "KNOWN_OWNER $ALICE RECOVERED" ]
	check "C: F on disk: snapshot backfilled from R" $?
	[ "$(jq_py "$J" "d['conflicts'] is None")" = "True" ]; check "C: no conflict" $?
	# the next read-back sees the backfilled snapshot (no claim time) next to the claim: not a conflict (§16.7)
	ask "nextechcrash readback" "crash: readback done" > /dev/null
	SHOW2=$(ask "nextech device ownership show $ID" "evidence: ")
	echo "$SHOW2" | grep -q "KNOWN_OWNER $ALICE"; check "C: still owned after the read-back of the backfilled snapshot" $?
	ask "nextechcrash id $X $Y $Z" "crash: id " | grep -q "claim none"; check "C: the claim was dropped (agreeing persisted provenance)" $?
	stop
}
case_D() {
	echo "== D: C and F saved, R lost, level.dat older than the claim"
	boot D; read -r ID ALICE < <(place $X)
	saves chunks f; crash
	restart D "$ID"
	echo "$SHOW" | grep -q "KNOWN_OWNER $ALICE"; check "D: owner recovered from the persisted F snapshot (claim outside the window contributes nothing)" $?
	J=$(dump "$ID")
	[ "$(jq_py "$J" "d['record']['owner_state']+' '+d['record']['owner']")" = "KNOWN_OWNER $ALICE" ]; check "D: R on disk rebuilt KNOWN_OWNER alice" $?
	[ "$(jq_py "$J" "d['conflicts'] is None")" = "True" ]; check "D: no conflict recorded" $?
	stop
}
case_D2() {
	echo "== D2: C, F and level.dat saved, R lost"
	boot D2; read -r ID ALICE < <(place $X)
	saves chunks f leveldat; crash
	restart D2 "$ID"
	echo "$SHOW" | grep -q "KNOWN_OWNER $ALICE"; check "D2: owner recovered (snapshot and claim agree)" $?
	J=$(dump "$ID")
	[ "$(jq_py "$J" "d['record']['owner_state']")" = "KNOWN_OWNER" ]; check "D2: R on disk rebuilt KNOWN_OWNER" $?
	stop
}
case_E() {
	echo "== E: conflict write fails, fallback retained, flushed save, crash"
	boot E; read -r ID ALICE < <(place $X)
	ask "nextechcrash fail conflict" "crash: armed" > /dev/null
	send "clone $X $Y $Z $X $Y $Z $CX $Y $Z"; sleep 3
	COPY=$(ask "nextechcrash id $CX $Y $Z" "crash: id " | grep -oE "crash: id [0-9a-f-]+" | tail -1 | awk '{print $3}')
	ask "save-all flush" "Saved the game" > /dev/null
	crash
	restart E "$COPY"
	echo "$SHOW" | grep -q "OWNERSHIP_UNKNOWN"; check "E: copy unknown after restart" $?
	echo "$SHOW" | grep -q "FALLBACK_RETAINED"; check "E: fallback evidence reported" $?
	J=$(dump "$COPY")
	[ "$(jq_py "$J" "(d['snapshot'].get('prior_claim') or {}).get('owner')")" = "$ALICE" ]; check "E: F on disk: prior_claim of the placer" $?
	[ "$(jq_py "$J" "d['snapshot'].get('evidence_status','').startswith('FALLBACK_RETAINED')")" = "True" ]; check "E: F on disk: evidence_status" $?
	[ "$(jq_py "$J" "d['record'].get('evidence_status','').startswith('FALLBACK_RETAINED')")" = "True" ]; check "E: R on disk: evidence_status" $?
	stop
}
not_retained() { # common start of F1/F2: placed, F written with a corrupted snapshot, mismatch with both failures
	boot "$1"; read -r ID ALICE < <(place $X)
	ask "nextechcrash snapshot-owner $ID 00000000-0000-0000-0000-0000000000bb" "crash: snapshot owner" > /dev/null
	ask "save-all flush" "Saved the game" > /dev/null
	ask "nextechcrash fail conflict" "crash: armed" > /dev/null
	ask "nextechcrash fail fallback" "crash: armed" > /dev/null
	ask "nextechcrash readback" "crash: readback done" > /dev/null
	ask "nextech device ownership show $ID" "evidence: " | grep -q "NOT_RETAINED"
}
case_F1() {
	echo "== F1: NOT_RETAINED (conflict and fallback fail), crash before any save"
	not_retained F1; check "F1: NOT_RETAINED reported before the crash" $?
	crash
	restart F1 "$ID"
	echo "$SHOW" | grep -q "OWNERSHIP_UNKNOWN"; check "F1: unknown again after restart (detected again from unchanged evidence)" $?
	J=$(dump "$ID")
	[ "$(jq_py "$J" "any(c['reason']=='EVIDENCE_DISAGREES' for c in (d['conflicts'] or []))")" = "True" ]; check "F1: F on disk: the disagreement recorded now" $?
	stop
}
case_F2() {
	echo "== F2: NOT_RETAINED, then a flushed save, crash"
	not_retained F2; check "F2: NOT_RETAINED reported" $?
	ask "save-all flush" "Saved the game" > /dev/null
	crash
	restart F2 "$ID"
	echo "$SHOW" | grep -q "OWNERSHIP_UNKNOWN"; check "F2: unknown after restart" $?
	J=$(dump "$ID")
	[ "$(jq_py "$J" "any(c['reason']=='UNKNOWN_PROPAGATED' for c in (d['conflicts'] or []))")" = "True" ]
	check "F2: R's explicit unknown absorbed F's known snapshot (recorded as UNKNOWN_PROPAGATED)" $?
	stop
}

mkdir -p "$BASE"
CASES=("$@"); [ ${#CASES[@]} -eq 0 ] && CASES=(A B C D D2 E F1 F2)
for c in "${CASES[@]}"; do "case_$c"; done
echo
echo "Ownership crash test: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
