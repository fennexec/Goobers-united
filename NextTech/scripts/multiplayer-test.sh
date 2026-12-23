#!/usr/bin/env bash
# NexTech two-client multiplayer test: a real dedicated server and two real game clients
# (PlayerA = operator and owner, PlayerB = ordinary player), driven by NexTechMultiplayerClientTest.
# Opens two game windows for a few minutes. Covers cable placement/removal between players, cable
# analyzer results, router/switch connectivity, wireless range, terminal ping and redstone signals,
# permissions and ownership, chunk unload/reload, disconnect/reconnect and a server restart.
#
# Usage: NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh
# Exit code 0 = every MP-CHECK passed. Logs: nextech-mod/run/mp-results/
set -u -o pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MOD="$ROOT/nextech-mod"
SRV="$MOD/run/mp-server"
SYNC="$MOD/run/mp-sync"
OUT="$MOD/run/mp-results"
FIFO="$OUT/console.fifo"
FLAGS="${NEXTECH_GRADLE_FLAGS:-}"
SERVER_PID=""; SESSION=0; LOG=""

rm -rf "$SRV" "$SYNC" "$OUT" "$MOD/run/mp-client-a/screenshots" "$MOD/run/mp-client-b/screenshots"
mkdir -p "$SRV" "$SYNC" "$OUT"
cat > "$SRV/server.properties" <<EOF
online-mode=false
server-port=25599
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
difficulty=peaceful
view-distance=10
simulation-distance=10
enforce-secure-profile=false
motd=NexTech multiplayer test
EOF
echo "eula=true" > "$SRV/eula.txt"
python3 - "$SRV/ops.json" <<'EOF'
import hashlib, json, sys, uuid
u = uuid.UUID(bytes=hashlib.md5(b"OfflinePlayer:PlayerA").digest(), version=3)
json.dump([{"uuid": str(u), "name": "PlayerA", "level": 4, "bypassesPlayerLimit": False}], open(sys.argv[1], "w"))
EOF

send() { echo "$1" >&3; }
wait_for_log() { # wait_for_log <regex> <seconds>
	local deadline=$((SECONDS + $2))
	while [ $SECONDS -lt $deadline ]; do
		grep -qE "$1" "$LOG" 2>/dev/null && return 0
		kill -0 "$SERVER_PID" 2>/dev/null || return 1
		sleep 0.5
	done
	return 1
}
start_server() {
	SESSION=$((SESSION + 1))
	LOG="$OUT/server-$SESSION.log"
	rm -f "$FIFO"; mkfifo "$FIFO"
	(cd "$ROOT" && exec ./gradlew --console=plain -q $FLAGS :nextech-mod:runMpServer < "$FIFO" > "$LOG" 2>&1) &
	SERVER_PID=$!
	exec 3>"$FIFO"
	if ! wait_for_log 'Done \(' 300; then echo "Server did not start (see $LOG)"; tail -30 "$LOG"; exit 2; fi
	echo "server session $SESSION up"
}
stop_server() {
	send "save-all flush"; sleep 2
	send "stop"
	local deadline=$((SECONDS + 120))
	while kill -0 "$SERVER_PID" 2>/dev/null && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
	exec 3>&-
	kill -0 "$SERVER_PID" 2>/dev/null && { echo "server did not stop; killing"; kill "$SERVER_PID"; }
	wait "$SERVER_PID" 2>/dev/null
	rm -f "$FIFO"
}

(cd "$ROOT" && ./gradlew --console=plain -q $FLAGS :nextech-mod:gametestClasses) || exit 2
start_server
# Keep the network's chunks out of the spawn area, so only players keep them loaded.
send "setworldspawn 3000 -60 3000"
send "gamerule spawnChunkRadius 0"
sleep 2

(cd "$ROOT" && exec ./gradlew --console=plain -q $FLAGS :nextech-mod:runMpClientA > "$OUT/client-a.log" 2>&1) &
A_PID=$!
sleep 20
(cd "$ROOT" && exec ./gradlew --console=plain -q $FLAGS :nextech-mod:runMpClientB > "$OUT/client-b.log" 2>&1) &
B_PID=$!

deadline=$((SECONDS + 1500))
while [ ! -f "$SYNC/restart-request" ] && [ $SECONDS -lt $deadline ] && kill -0 "$A_PID" 2>/dev/null; do sleep 1; done
if [ -f "$SYNC/restart-request" ]; then
	echo "restart requested"
	stop_server
	start_server
	touch "$SYNC/server-up-2"
else
	echo "no restart request: player A's client ended or took over 25 minutes; stopping"
	kill "$A_PID" "$B_PID" 2>/dev/null
fi

deadline=$((SECONDS + 1200))
while { kill -0 "$A_PID" 2>/dev/null || kill -0 "$B_PID" 2>/dev/null; } && [ $SECONDS -lt $deadline ]; do sleep 1; done
kill "$A_PID" "$B_PID" 2>/dev/null
wait "$A_PID"; A_EXIT=$?
wait "$B_PID"; B_EXIT=$?
stop_server

cp -r "$MOD/run/mp-client-a/screenshots" "$OUT/screenshots-a" 2>/dev/null
cp -r "$MOD/run/mp-client-b/screenshots" "$OUT/screenshots-b" 2>/dev/null
# PlayerA's log lists every check once: A's own and the results B reports back (B's log has B's too).
echo "== checks"
grep -h "MP-CHECK" "$OUT/client-a.log" | sed 's/.*MP-CHECK /  /'
PASS=$(grep -h "MP-CHECK PASS" "$OUT/client-a.log" | wc -l)
FAIL=$(grep -h "MP-CHECK FAIL" "$OUT/client-a.log" | wc -l)
ERRORS=$(cat "$OUT"/server-*.log | grep -E "ERROR|Exception" | grep -ic "nextech")
echo "== server log lines with ERROR/Exception mentioning nextech: $ERRORS"
cat "$OUT"/server-*.log | grep -E "ERROR|Exception" | grep -i "nextech" | head -10
echo "Multiplayer test: $PASS passed, $FAIL failed; client exits A=$A_EXIT B=$B_EXIT"
[ "$FAIL" -eq 0 ] && [ "$A_EXIT" -eq 0 ] && [ "$B_EXIT" -eq 0 ] && [ "$ERRORS" -eq 0 ] && [ "$PASS" -gt 0 ]
