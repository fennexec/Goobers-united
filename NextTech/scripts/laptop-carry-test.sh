#!/usr/bin/env bash
# Carried laptops across real restarts, a crash and mismatched files (docs/COMPUTER_SYSTEM.md §2.13), on a dedicated server.
#   1  a used laptop is broken: its item lies in the world, the laptop is STOWED; both survive a restart
#   2  a crash (kill -9) right after a pickup, before the world was saved: carried, or back where it stood; never lost
#   3  the area is older than the registry (block back, registry says carried): the block is the laptop again
#   4  the registry is older than the area (block gone, registry says placed): missing, and an operator can list it
# Usage: NEXTECH_GRADLE_FLAGS=--offline scripts/laptop-carry-test.sh      Exit code 0 = every check passed.
set -u -o pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RUN="$ROOT/nextech-mod/run/integration"
WORLD="$RUN/nextech-it-world"
FIFO="$RUN/console.fifo"
PASS=0; FAIL=0; SERVER_PID=""; SESSION=0; LOG=""

check() { # check <description> <condition-exit-status>
	if [ "$2" -eq 0 ]; then echo "  PASS  $1"; PASS=$((PASS + 1)); else echo "  FAIL  $1"; FAIL=$((FAIL + 1)); fi
}

send() { echo "$1" >&3; }

wait_for() { # wait_for <regex> <timeout-seconds> ; searches the log after the last marker
	local deadline=$((SECONDS + $2))
	while [ $SECONDS -lt $deadline ]; do
		if after_marker | grep -qE "$1"; then return 0; fi
		if ! kill -0 "$SERVER_PID" 2>/dev/null; then return 1; fi
		sleep 0.5
	done
	return 1
}

# Markers segment the log so each query only reads output produced after it. The current marker
# lives in a file because the query helpers run in $(...) subshells.
MARKFILE=""
mark() {
	local m="IT_MARK_$(date +%s%N)_$RANDOM"
	echo "$m" > "$MARKFILE"
	send "say $m"
	wait_for_log "$m" 30 >/dev/null
}
after_marker() { awk -v m="$(cat "$MARKFILE")" 'found{print} index($0, m){found=1}' "$LOG"; }

start_server() {
	SESSION=$((SESSION + 1))
	LOG="$RUN/it-$SESSION.log"
	MARKFILE="$RUN/.it-mark"; : > "$MARKFILE"
	rm -f "$FIFO"; mkfifo "$FIFO"
	(cd "$ROOT" && exec ./gradlew --console=plain -q ${NEXTECH_GRADLE_FLAGS:-} :nextech-mod:runIntegrationServer < "$FIFO" > "$LOG" 2>&1) &
	SERVER_PID=$!
	exec 3>"$FIFO"
	if ! wait_for_log 'Done \(' 300; then echo "Server did not start (see $LOG)"; tail -30 "$LOG"; exit 2; fi
	sleep 1
	mark
}

wait_for_log() { # whole-log search (before any marker exists)
	local deadline=$((SECONDS + $2))
	while [ $SECONDS -lt $deadline ]; do
		grep -qE "$1" "$LOG" 2>/dev/null && return 0
		kill -0 "$SERVER_PID" 2>/dev/null || return 1
		sleep 0.5
	done
	return 1
}

stop_server() {
	send "save-all flush"; sleep 2
	send "stop"
	local deadline=$((SECONDS + 120))
	while kill -0 "$SERVER_PID" 2>/dev/null && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
	exec 3>&-
	kill -0 "$SERVER_PID" 2>/dev/null && { echo "Server did not stop; killing"; kill "$SERVER_PID"; }
	wait "$SERVER_PID" 2>/dev/null
	rm -f "$FIFO"
}

device_at() { # prints the device id reported by /nextech device at
	mark; send "nextech device at $1 $2 $3"
	wait_for "Device [0-9a-f-]{36}|No such device" 20 >/dev/null
	after_marker | grep -oE "Device [0-9a-f-]{36}" | head -1 | cut -d' ' -f2
}

status_of() { # prints the status line for an id
	mark; send "nextech device info $1"
	wait_for "status: |No such device" 20 >/dev/null
	after_marker | grep -oE "status: [A-Z]+( \([A-Z_]+\))?|No such device" | head -1
}


crash_server() { # kill -9 the server's own JVM (the one running in $RUN)
	local p
	for p in $(pgrep -u "$(id -u)" java); do
		[ "$(readlink "/proc/$p/cwd" 2>/dev/null)" == "$RUN" ] && kill -9 "$p"
	done
	exec 3>&-
	wait "$SERVER_PID" 2>/dev/null
	rm -f "$FIFO"
}
carried() { # the lines of /nextech laptop carried
	mark; send "nextech laptop carried"
	wait_for "laptop\(s\) carried or missing" 20 >/dev/null; sleep 0.5
	after_marker | grep -E "laptop-[0-9a-f]{4} "
}
is_status() { [[ "$(status_of "$1")" == "status: $2"* ]]; }
used_laptop() { # used_laptop <x> : a laptop that charges from a generator under it
	send "setblock $1 $Y $Z nextech:laptop"
	send "setblock $1 $((Y - 1)) $Z nextech:generator"
	send "nextech energy fuel $1 $((Y - 1)) $Z 2560000"
	sleep 4
}
AX=10002; BX=10005; CX=10008; DX=10011; Y=100; Z=10002

trap 'exec 3>&- 2>/dev/null; [ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null; rm -f "$FIFO" "$RUN/.it-mark"' EXIT

# ------------------------------------------------------------------ setup
mkdir -p "$RUN"
rm -rf "$WORLD"
echo "eula=true" > "$RUN/eula.txt"
cat > "$RUN/server.properties" <<PROPS
level-name=nextech-it-world
level-type=minecraft\:flat
generator-settings={"biome"\:"minecraft\:plains","layers"\:[{"block"\:"minecraft\:bedrock","height"\:1},{"block"\:"minecraft\:stone","height"\:3}]}
online-mode=false
pause-when-empty-seconds=0
spawn-protection=0
view-distance=4
simulation-distance=4
max-tick-time=-1
PROPS

echo "== a laptop is broken; restart"
start_server
send "forceload add 10000 10000"; sleep 2
send "fill 9999 $((Y - 2)) 9999 10015 $((Y - 2)) 10006 minecraft:stone"
for x in $AX $BX $CX $DX; do used_laptop $x; done
A="$(device_at $AX $Y $Z)"; B="$(device_at $BX $Y $Z)"; C="$(device_at $CX $Y $Z)"; D="$(device_at $DX $Y $Z)"
check "four laptops ($A ...)" "$([ -n "$A" ] && [ -n "$B" ] && [ -n "$C" ] && [ -n "$D" ]; echo $?)"
send "setblock $AX $Y $Z minecraft:air destroy"; sleep 1
check "broken: carried" "$(is_status "$A" STOWED; echo $?)"
send "save-all flush"; sleep 2
mark; send "data get entity @e[type=item,limit=1,sort=arbitrary,nbt={Item:{id:\"nextech:laptop\"}}] Item.components"; sleep 1
check "its item names it" "$(after_marker | grep -q "$A"; echo $?)"
stop_server
cp -r "$WORLD" "$RUN/world-before"

start_server
check "after a restart it is still carried" "$(is_status "$A" STOWED && carried | grep -q "$A.* carried"; echo $?)"
mark; send "data get entity @e[type=item,limit=1,sort=arbitrary,nbt={Item:{id:\"nextech:laptop\"}}] Item.components"; sleep 1
check "and its item still names it" "$(after_marker | grep -q "$A"; echo $?)"

echo "== crash right after a pickup"
send "save-all flush"; sleep 3
send "setblock $BX $Y $Z minecraft:air destroy"; sleep "${CRASH_AFTER:-12}"
check "broken: carried" "$(is_status "$B" STOWED; echo $?)"
crash_server
start_server; sleep 2
# the area may have been saved without the block (the game does so within seconds) or not: either way one laptop, not lost
once() { if is_status "$B" STOWED; then [ "$(device_at $BX $Y $Z)" != "$B" ]; else is_status "$B" ACTIVE && [ "$(device_at $BX $Y $Z)" == "$B" ] && ! carried | grep -q "$B"; fi; }
check "after the crash it is there once: $(status_of "$B")" "$(once; echo $?)"

echo "== the area is older than the registry"
send "setblock $CX $Y $Z minecraft:air destroy"; sleep 1
check "broken: carried" "$(is_status "$C" STOWED; echo $?)"
stop_server
rm -rf "$WORLD/region"; cp -r "$RUN/world-before/region" "$WORLD/region"
start_server; sleep 2
check "the block is the laptop again, once" "$([ "$(device_at $CX $Y $Z)" == "$C" ] && is_status "$C" ACTIVE && ! carried | grep -q "$C"; echo $?)"

echo "== the registry is older than the area"
send "setblock $DX $Y $Z minecraft:air destroy"; sleep 1
stop_server
cp "$RUN"/world-before/data/nextech_device*.dat "$WORLD/data/"
start_server; sleep 3
check "its data is not lost: missing, listed for an operator" "$(is_status "$D" ORPHANED && carried | grep -q "$D.*orphaned"; echo $?)"
stop_server
check "no errors" "$(! grep -hE 'Exception|ERROR' "$RUN"/it-*.log | grep -vE 'NoSuchFileException: server.properties|Failed to load properties from file|yggdrasil public key|api\.minecraftservices\.com' | grep -q .; echo $?)"
rm -rf "$RUN/world-before"

echo
echo "Carried laptop test: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
