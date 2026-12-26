#!/bin/bash
# How many big factories, players and open laptops one server carries. Every factory: 40 magma cream lines (40 melters, 40 mixers,
# 80 bottlers, 40 pumps, 320 pipes, 120 chests, 40 hoppers), 560 solar panels, 64 generators, 64 batteries, 8 laptops, 4,096 cables,
# and 32 diesel generators on one pipe that feed 64 machines (NEXTECH_LOAD_NOHALL=true leaves them out).
# Players are logged in by the server's own code and get chunks, entities and packets; only the network wire is missing.
#
# Usage: NEXTECH_GRADLE_FLAGS=--offline scripts/factory-load-test.sh [factories:players ...]
#   Default stages: 0:0 0:40 1:40 5:40 10:40 (about 4 minutes). Nothing else should run meanwhile.
#   NEXTECH_LOAD_HEAP=4G  memory of the server      NEXTECH_LOAD_COPPER=true  copper cable (256 FE/t, close to its limits)
#   QUICK=1  only the stages: no network, building, saving or laptop checks     WARM=25  seconds before each measurement
#   PORT=25595      for two servers side by side
#   SECONDS_EACH=20  length of each measurement      PROFILE=file.jfr  records the last stage
# Exit code 0 = every stage kept 20 ticks per second and made magma cream. Log: nextech-mod/run/factory-load/server.log
set -u -o pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; BASE="$ROOT/nextech-mod/run/factory-load"; RUN="$BASE/server"; LOG="$BASE/server.log"
FIFO="$BASE/console.fifo"; LEVEL=factory-load; PID=""; FAIL=0; EACH="${SECONDS_EACH:-20}"
[ $# -gt 0 ] || set -- 0:0 0:40 1:40 5:40 10:40
wait_for() { local end=$((SECONDS + $2)); while [ $SECONDS -lt $end ]; do tail -n +"$FROM" "$LOG" | grep -qE "$1" && return 0; kill -0 "$PID" 2>/dev/null || return 1; sleep 0.3; done; return 1; }
ask() { FROM=$(($(wc -l < "$LOG") + 1)); echo "$1" >&3; wait_for "$2" "${3:-60}" || echo "no answer to: $1" >&2; tail -n +"$FROM" "$LOG" | grep -E "$2" | sed 's/^.*(Minecraft) //'; }
trap 'exec 3>&- 2>/dev/null; [ -n "$PID" ] && kill "$PID" 2>/dev/null; rm -f "$FIFO"' EXIT
mkdir -p "$RUN"; rm -rf "${RUN:?}/${LEVEL:?}"; echo "eula=true" > "$RUN/eula.txt"
cat > "$RUN/server.properties" <<P
level-name=$LEVEL
level-type=minecraft\:flat
generate-structures=false
online-mode=false
server-port=${PORT:-25595}
pause-when-empty-seconds=0
max-players=200
view-distance=10
simulation-distance=10
spawn-monsters=false
max-tick-time=-1
P
rm -f "$FIFO"; mkfifo "$FIFO"; : > "$LOG"; FROM=1
(cd "$ROOT" && exec ./gradlew --console=plain -q ${NEXTECH_GRADLE_FLAGS:-} :nextech-mod:runFactoryLoadServer < "$FIFO" > "$LOG" 2>&1) & PID=$!
exec 3>"$FIFO"
wait_for 'Done \(' 300 || { echo "Server did not start (see $LOG)"; tail -20 "$LOG"; exit 2; }
echo "gamerule doDaylightCycle false" >&3; echo "gamerule doWeatherCycle false" >&3; echo "time set noon" >&3
echo "gamerule doMobSpawning false" >&3 # slimes of the flat world would only blur the numbers
for stage in "$@"; do
	F="${stage%:*}"; P="${stage#*:}"
	ask "nextechfactory grow $F" "nf: factories" 300 > /dev/null; sleep 2; ask "nextechfactory players $P" "nf: players" 120 > /dev/null
	sleep "${WARM:-25}" # chunks are sent, pipes fill, the compiler warms up
	ask "nextechfactory reset" "nf: reset" > /dev/null; sleep "$EACH"
	R="$(ask "nextechfactory report" "nf: report" 120)"; echo "$R"
	TPS="$(echo "$R" | grep -oE 'tps [0-9.]+' | cut -d' ' -f2)"; CREAM="$(echo "$R" | grep -oE 'cream/min [0-9]+' | cut -d' ' -f2)"
	awk -v t="${TPS:-0}" -v f="$F" -v c="${CREAM:-0}" 'BEGIN{exit !(t >= 19.5 && (f == 0 || c > 0))}' || { echo "  FAIL  $stage"; FAIL=$((FAIL + 1)); }
	ask "nextech energy stats" "Timing" | sed 's/^/      /'
done
if [ -z "${QUICK:-}" ]; then
ask "nextechfactory bytes 1" "nf: bytes" > /dev/null; ask "nextechfactory reset" "nf: reset" > /dev/null; sleep 8
{ ask "nextechfactory report" "nf: report" 120; tail -n +"$FROM" "$LOG" | grep "nf: kind"; } | grep -oE 'packets/s/player.*laptops|kind .*' | sed 's/ | melters.*//; s/^/      network: /'; ask "nextechfactory bytes 0" "nf: bytes" > /dev/null
ask "nextechfactory edits 1" "nf: edits" > /dev/null; ask "nextechfactory reset" "nf: reset" > /dev/null; sleep 10
ask "nextechfactory report" "nf: report" 120 | grep -oE 'tick mean.*tps [0-9.]+' | sed 's/^/      while players build (5 cable changes a second): /'; ask "nextechfactory edits 0" "nf: edits" > /dev/null
fi
if [ -n "${PROFILE:-}" ]; then
	JAVA="$(for p in $(pgrep -f 'nextech.factoryload=true'); do [ "$(readlink -f "/proc/$p/cwd")" = "$(readlink -f "$RUN")" ] && echo "$p"; done | tail -1)"
	jcmd "$JAVA" JFR.start duration=25s filename="$(realpath -m "$PROFILE")" settings=profile > /dev/null; sleep 28
fi
if [ -z "${QUICK:-}" ]; then
ask "nextech net status 10 -59 51" "address|connected|not |No " | head -4 | sed 's/^/      laptop: /'; ask "nextech net status 22 -59 54" "address|connected|not |No " | head -4 | sed 's/^/      access point: /'
ask "nextech energy verify" "verify" | head -3 | sed 's/^/      /'
fi
[ -z "${PROFILE:-}" ] || jcmd "$JAVA" JFR.start name=save filename="$(realpath -m "${PROFILE%.jfr}-save.jfr")" settings=profile > /dev/null
ask "save-all" "Saved the game" 120 > /dev/null; sleep 2; ask "nextechfactory reset" "nf: reset" > /dev/null; for _ in 1 2 3 4; do ask "save-all" "Saved the game" 120 > /dev/null; sleep 1.5; done
[ -z "${PROFILE:-}" ] || jcmd "$JAVA" JFR.stop name=save > /dev/null
ask "nextechfactory report" "nf: report" 120 | grep -oE 'max [0-9.]+ ms' | sed 's/^/      longest tick with an autosave in it: /'
S0=$(date +%s%N); ask "save-all flush" "Saved the game" 120 > /dev/null; echo "      saving everything: $((($(date +%s%N) - S0) / 1000000)) ms, world $(du -sm "$RUN/$LEVEL" | cut -f1) MB"
grep -cE "Can't keep up" "$LOG" | sed "s/^/      ticks behind reported: /"; grep -E "ERROR|Exception" "$LOG" | grep -vE 'yggdrasil|api.minecraftservices' | head -5
echo "stop" >&3; END=$((SECONDS + 90)); while kill -0 "$PID" 2>/dev/null && [ $SECONDS -lt $END ]; do sleep 0.3; done
if ! kill -0 "$PID" 2>/dev/null; then PID=""; fi
echo "Factory load test: $FAIL stage(s) failed"; [ $FAIL -eq 0 ]
