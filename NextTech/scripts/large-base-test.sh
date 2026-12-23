#!/bin/bash
# What a very large base costs the server: 4,096 cables and about 1,600 devices in 16 chunks, on a real dedicated server.
#
# Usage: NEXTECH_GRADLE_FLAGS=--offline scripts/large-base-test.sh     (about a minute)
# Exit code 0 = within the limits below. Log: nextech-mod/run/claim-crash/large-base.log
# Uses the run directory of claims-crash-test.sh and bank-world-test.sh: do not run them at the same time.
set -u -o pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; RUN="$ROOT/nextech-mod/run/claim-crash/server"; LOG="$ROOT/nextech-mod/run/claim-crash/large-base.log"
FIFO="$(dirname "$LOG")/large-base.fifo"; LEVEL=large-base; PASS=0; FAIL=0; PID=""
MAX_TICK_MS=15   # mean tick with everything running (a tick has 50 ms)
MAX_VIEW_US=10000 # one laptop screen or app view (asked for at most four times a second per player)
check() { if [ "$2" -eq 0 ]; then echo "  PASS  $1"; PASS=$((PASS + 1)); else echo "  FAIL  $1"; FAIL=$((FAIL + 1)); fi; }
wait_for() { local end=$((SECONDS + $2)); while [ $SECONDS -lt $end ]; do tail -n +"$FROM" "$LOG" | grep -qE "$1" && return 0; kill -0 "$PID" 2>/dev/null || return 1; sleep 0.3; done; return 1; }
ask() { FROM=$(($(wc -l < "$LOG") + 1)); echo "$1" >&3; wait_for "$2" "${3:-30}"; tail -n +"$FROM" "$LOG" | sed 's/^.*(Minecraft) //'; }
trap 'exec 3>&- 2>/dev/null; [ -n "$PID" ] && kill "$PID" 2>/dev/null; rm -f "$FIFO"' EXIT
mkdir -p "$RUN"; rm -rf "${RUN:?}/${LEVEL:?}"; echo "eula=true" > "$RUN/eula.txt"
cat > "$RUN/server.properties" <<P
level-name=$LEVEL
level-type=minecraft\:flat
online-mode=false
server-port=25596
pause-when-empty-seconds=0
view-distance=4
simulation-distance=4
spawn-monsters=false
max-tick-time=-1
P
rm -f "$FIFO"; mkfifo "$FIFO"; : > "$LOG"; FROM=1
(cd "$ROOT" && exec ./gradlew --console=plain -q ${NEXTECH_GRADLE_FLAGS:-} :nextech-mod:runClaimCrashServer < "$FIFO" > "$LOG" 2>&1) & PID=$!
exec 3>"$FIFO"
wait_for 'Done \(' 300 || { echo "Server did not start (see $LOG)"; tail -20 "$LOG"; exit 2; }
ask "forceload add 0 0 63 63" "force" > /dev/null; sleep 6
ticks() { ask "nextechload ticks" "nl: ticks" | grep -oE 'ticks mean.*'; }
sleep 5; echo "      empty world: $(ticks)"
ask "nextechload build" "nl: built" 120 | grep 'nl:'; sleep 4
ask "nextechload start" "nl: started" | grep 'nl:'; sleep 12
C=$(ask "nextechload count" "nl: devices" | grep -oE 'nl: devices.*'); echo "      $C"
[ "$(echo "$C" | awk '{print $3}')" -ge 1600 ] && [ "$(echo "$C" | awk '{print $5}')" -ge 250 ] && [ "$(echo "$C" | awk '{print $7}')" -eq 64 ] && [ "$(echo "$C" | awk '{print $9}')" -ge 32 ]
# 299 to 307 of the 384 machines were working when counted: some are between two items or short of power
check "the base runs: all devices bound, machines working, laptops on and connected" $?
Q=$(ticks); echo "      full base: $Q"; FULL=$(echo "$Q" | awk '{print $3}')
awk -v f="${FULL:-999}" -v m=$MAX_TICK_MS 'BEGIN{exit !(f <= m)}'; check "mean tick ${FULL:-?} ms (at most $MAX_TICK_MS)" $?
ask "nextech energy stats" "Timing" | sed 's/^/      /'
L=$(ask "nextechload laptop" "cost end" 60 | grep -oE 'cost [^ ]+ [0-9]+'); echo "$L" | sed 's/^/      /'
W=$(echo "$L" | awk '{if($3>m)m=$3} END{print m+0}'); [ "$W" -gt 0 ] && [ "$W" -le $MAX_VIEW_US ]; check "slowest laptop view $W us (at most $MAX_VIEW_US)" $?
ask "setblock 32 -60 1 nextech:copper_cable" "hanged|ould not" > /dev/null
echo "nextech cable remove 8 -59 56" >&3; sleep 3
ask "nextech energy verify" "OK|problem|onsistent" | tail -2 | sed 's/^/      /'
S0=$(date +%s%N); ask "save-all flush" "Saved the game" 60 > /dev/null; echo "      saving everything: $((($(date +%s%N) - S0) / 1000000)) ms"
grep -cE "Can't keep up" "$LOG" | sed "s/^/      ticks behind reported: /"
echo "stop" >&3; END=$((SECONDS + 60)); while kill -0 "$PID" 2>/dev/null && [ $SECONDS -lt $END ]; do sleep 0.3; done
if ! kill -0 "$PID" 2>/dev/null; then PID=""; fi
echo "Large base test: $PASS passed, $FAIL failed"; [ $FAIL -eq 0 ]
