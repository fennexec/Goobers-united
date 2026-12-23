#!/usr/bin/env bash
# Another mod's energy cable over real server restarts (docs/NETWORK_SYSTEM.md §17.16): laid and carrying, its mod
# removed (nothing carried, cables kept), its mod back (carrying), the world's table lost (its copy is used), both lost (nothing guessed).
#
# Usage: scripts/addon-cable-test.sh   (about a minute; NEXTECH_GRADLE_FLAGS=--offline for no network access)
# Exit code 0 = every check passed. Logs: nextech-mod/run/cable-compat/addon-*.log
set -u -o pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; BASE="$ROOT/nextech-mod/run/cable-compat"; RUN="$BASE/server"; LEVEL="addon-cable-world"
FIFO="$BASE/addon.fifo"; PASS=0; FAIL=0; PID=""; LOG=""; X=20000; Y=100; Z=20008
trap 'exec 3>&- 2>/dev/null; [ -n "$PID" ] && kill "$PID" 2>/dev/null; rm -f "$FIFO"' EXIT
check() { if [ "$2" -eq 0 ]; then echo "  PASS  $1"; PASS=$((PASS + 1)); else echo "  FAIL  $1"; FAIL=$((FAIL + 1)); fi; }
send() { echo "$1" >&3; }
wait_log() { local d=$((SECONDS + $2)); while [ $SECONDS -lt $d ]; do grep -qE "$1" "$LOG" && return 0; kill -0 "$PID" 2>/dev/null || return 1; sleep 0.2; done; return 1; }
ask() { local a="AC_${RANDOM}_$SECONDS"; send "say $a"; send "$1"; send "say ${a}_end"; wait_log "${a}_end" 20
	awk -v a="$a" 'index($0, a "_end"){exit} f{print} index($0, a){f=1}' "$LOG"; }
until_ok() { local d=$((SECONDS + 10)); while [ $SECONDS -lt $d ]; do "$@" && return 0; sleep 0.5; done; return 1; }
start() { # start <log name> <java options>
	LOG="$BASE/addon-$1.log"; rm -f "$FIFO"; mkfifo "$FIFO"
	(cd "$ROOT" && JAVA_TOOL_OPTIONS="$2" exec ./gradlew --console=plain -q ${NEXTECH_GRADLE_FLAGS:-} :nextech-mod:runCableCompatServer < "$FIFO" > "$LOG" 2>&1) &
	PID=$!; exec 3>"$FIFO"; wait_log 'Done \(' 120 || { echo "server did not start (see $LOG)"; tail -20 "$LOG"; exit 2; }; }
stop() { send stop; exec 3>&-; wait "$PID"; PID=""; }
feeds() { ask "nextech energy stats" | grep -qE "consumed $1,"; } # the lamp asks for 32 FE/t, the cable carries 16
info() { ask "nextech cable info $((X + 2)) $Y $Z"; }

mkdir -p "$RUN"; rm -rf "${RUN:?}/$LEVEL"; echo "eula=true" > "$RUN/eula.txt"
cat > "$RUN/server.properties" <<P
level-name=$LEVEL
level-type=minecraft\:flat
online-mode=false
server-port=25598
pause-when-empty-seconds=0
view-distance=4
simulation-distance=4
max-tick-time=-1
P
TABLE="$RUN/$LEVEL/data/nextech_cable_types.txt"

echo "== laid"
start 1 ""
send "forceload add $X $Z"; sleep 1
send "setblock $X $Y $Z nextech:generator"; send "setblock $((X + 4)) $Y $Z nextech:electric_lamp"; send "nextech energy fuel $X $Y $Z 100000000"
check "nothing stored before the first cable" "$([ ! -e "$TABLE" ]; echo $?)"
for d in 1 2 3; do ask "nextechtest cable thin $((X + d)) $Y $Z" > /dev/null; done
check "the lamp gets the 16 FE/t the cable carries" "$(until_ok feeds 16; echo $?)"
check "the table is stored at once" "$(grep -q '^3 nextech-gametest:thin_cable$' "$TABLE"; echo $?)"
stop
echo "== its mod removed"
start 2 "-Dnextech.test.nocable=true"
check "the log says so" "$(grep -q 'thin_cable is not installed any more' "$LOG"; echo $?)"
check "the lamp gets nothing" "$(until_ok feeds 0; echo $?)"
check "the cables are still there" "$(info | grep -q 'energy nextech-gametest:thin_cable (its mod is not installed) 3'; echo $?)"
check "the grid is consistent" "$(ask 'nextech energy verify' | grep -q 'verify: OK'; echo $?)"
stop
echo "== its mod back, the table lost"
rm "$TABLE"; start 3 ""
check "its copy is used" "$(grep -q 'its copy .* is used' "$LOG"; echo $?)"
check "the lamp gets 16 FE/t again" "$(until_ok feeds 16; echo $?)"
stop
echo "== table and copy damaged"
echo broken > "$TABLE"; echo broken > "$TABLE.nextech-bak"; start 4 ""
check "the lamp gets nothing" "$(until_ok feeds 0; echo $?)"
check "none can be laid" "$(ask "nextechtest cable thin $((X + 1)) $((Y + 1)) $Z" | grep -q 'no such cable here'; echo $?)"
check "the cables are still there" "$(info | grep -q '(its mod is not installed) 3'; echo $?)"
stop
rm -rf "${RUN:?}/$LEVEL"
echo "Addon cable test: $PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
