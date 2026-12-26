#!/usr/bin/env bash
# NexTech dedicated-server integration test (M1 identity + M3 energy + M5.1 network admission + M5.2 handlers).
#
# Starts a real headless dedicated server several times on a throw-away flat world in
# nextech-mod/run/integration and drives it through its console. Verifies, against the
# server's own output:
#   1. dedicated-server startup with NexTech loaded
#   2. device creation (UUID assignment) via /setblock
#   3. duplicate UUID resolution via a real /clone
#   4. real chunk unload (/forceload remove) -> DORMANT, reload -> ACTIVE with the same id
#   5. persistence across a server restart
#   6. recovery from a corrupted nextech_devices.dat using the last-known-good copy
#   7. repair of missing registry entries after the registry files are deleted
#   M3 energy (circuit A crosses the chunk border x=10048; circuit B is a breaker circuit):
#   8. generator -> cable -> lamp delivery, battery charging, switch, automatic breaker trip, reset
#   9. real chunk unload of half of circuit A: the server reports the chunk unloaded, nodes leave the
#      grid, the chunk is NOT loaded again by NexTech, reload rebuilds the cross-border connection,
#      battery charge is exactly preserved, no device record or node is duplicated
#  10. battery charge, breaker trip and switch state survive a restart, registry corruption and
#      registry deletion (state is keyed by device UUID)
#  11. performance with ~4 300 energy blocks (session 5), recorded from /nextech energy stats
#   M5.1 network admission (through the diagnostic device's read-only network line):
#  12. the diagnostic device and its clone are admitted and online; the reloaded device is admitted
#      again; nextech_network.dat restores both after a restart and after the registry is deleted
#      (the offline state while DORMANT is not visible from the console: the GameTests check it)
#   M5.2 handler installation (through the diagnostic device's read-only handlers line):
#  13. API 1.2 at startup; the diagnostic device, its clone and the reloaded device each get an
#      installation (no handlers, as the diagnostic device declares none) once online, and again
#      after a restart
#   M11.1 servers (sessions 6 and 7):
#  14. a server placed by a command is a powered network device online without a laptop (12 FE/t),
#      has no owner (serves nothing), and keeps its UUID, name and listing across a restart; removed by
#      /setblock its record is orphaned
#
# Usage: scripts/server-integration-test.sh            (from the repository root)
#        NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh   (no network access)
# Exit code 0 = all checks passed. Logs: nextech-mod/run/integration/it-*.log
set -u -o pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RUN="$ROOT/nextech-mod/run/integration"
WORLD="$RUN/nextech-it-world"
FIFO="$RUN/console.fifo"
X=10000; Y=100; Z=10000          # far from spawn, so only /forceload keeps the chunk loaded
X2=$((X + 2))
# Chunk loading. Vanilla gives a forced chunk ticket level 31 and propagates it +1 per chunk of
# Chebyshev distance: its 8 neighbours sit at level 32 (block ticking) and the next ring at 33 (full,
# loaded). Only chunks 3 or more chunks away from every forced chunk (level >= 34) unload. Chunk 625
# (x 10000..10015) stays forced after the identity test, so chunks 626 and 627 cannot unload while it
# is. Circuit A therefore crosses the border between chunk 627 (distance 2: stays loaded at level 33,
# like the edge of a player's view) and chunk 628 (distance 3: unloads once its own forceload goes).
# Circuit A (z=ZA): gen 10044, copper 10045 (+ lamp on top), switch 10046, copper 10047 | border | reinforced 10048, battery 10049
ZA=10008; GEN_A=10044; LAMP_A_X=10045; LAMP_A_Y=$((Y + 1)); SW_A=10046; CU_A2=10047; RC_A=10048; BAT_A=10049
CHUNK_A2_X=10048; CHUNK_A2_Z=10000   # a block column in chunk [628, 625], the battery side, for /forceload
# Circuit B (z=ZB): 4 generators around reinforced 10002, breaker 10003, reinforced 10004, battery 10005 (512 FE/t -> trips)
ZB=10004; BRK_B=10003; BAT_B=10005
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

network_status() { # prints the diagnostic device's network line (M5.1; shown only while the device is ACTIVE)
	mark; send "nextech device info $1"
	wait_for "network: |No such device" 10 >/dev/null
	after_marker | grep -oE "network: (online|offline|not registered)" | head -1
}
net_online() { [ "$(network_status "$1")" == "network: online" ]; }

handler_status() { # prints the diagnostic device's handlers line (M5.2)
	mark; send "nextech device info $1"
	wait_for "handlers: |No such device" 10 >/dev/null
	after_marker | grep -oE "handlers: [a-z, 0-9]+" | head -1
}
installed_no_handlers() { [ "$(handler_status "$1")" == "handlers: installed, no handlers" ]; }

energy_line() { # energy_line <x> <y> <z> <regex> ; first match in /nextech energy node output
	mark; send "nextech energy node $1 $2 $3"
	wait_for "Energy node |No active energy node" 20 >/dev/null
	sleep 0.5
	after_marker | grep -oE "$4" | head -1
}
battery_charge() { energy_line "$1" "$2" "$3" "battery: [0-9]+ / " | grep -oE '[0-9]+' | head -1; }
battery_flow() { energy_line "$1" "$2" "$3" "battery exchange last tick: [+-]?[0-9]+" | grep -oE '[+-]?[0-9]+$'; }
lamp_received() { energy_line "$LAMP_A_X" "$LAMP_A_Y" "$ZA" "received last tick [0-9]+/[0-9]+" | grep -oE '[0-9]+/[0-9]+'; }
breaker_state() { energy_line "$BRK_B" "$Y" "$ZB" "breaker: (TRIPPED \\([a-z]+|closed)"; }
switch_state() { energy_line "$SW_A" "$Y" "$ZA" "switch: (open|closed)"; }
network_of() { energy_line "$1" "$2" "$3" "network: (#[0-9]+|none)"; }
energy_verify() { # prints the verify line
	mark; send "nextech energy verify"
	wait_for "Energy verify:" 20 >/dev/null
	after_marker | grep -oE "Energy verify: .*" | head -1
}
chunk_report() { # chunk_report <x> <y> <z> ; server-side load state, ticket level, tickets, players
	mark; send "nextech chunk $1 $2 $3"
	wait_for " players: " 20 >/dev/null
	after_marker | grep -E "Chunk \[| forced chunks: | holding ticket: | tickets keeping it loaded: | players: " | sed -E 's/^.*\(Minecraft\) //'
}
chunk_loaded() { chunk_report "$1" "$2" "$3" | grep -oE "loaded=(true|false)" | head -1; }
chunk_unloaded() { [ "$(chunk_loaded "$1" "$2" "$3")" == "loaded=false" ]; }
chunk_is_loaded() { [ "$(chunk_loaded "$1" "$2" "$3")" == "loaded=true" ]; }
chunk_diag() { # chunk_diag <label> <x> <y> <z> ; prints /forceload query and /nextech chunk as info lines
	local q
	q="$(mark; send "forceload query"; wait_for "force loaded chunk" 20 >/dev/null; after_marker | grep -oE "(No|A|[0-9]+) force loaded chunks? (was|were) found.*" | head -1)"
	echo "  info  [$1] $q"
	chunk_report "$2" "$3" "$4" | sed "s/^/  info  [$1] /"
}
device_total() { # total number of device records
	mark; send "nextech device stats"
	wait_for "Devices: " 20 >/dev/null
	after_marker | grep -oE "Devices: [0-9]+ total" | grep -oE "[0-9]+" | head -1
}
wait_until() { # wait_until <seconds> <command...> ; retries a check function once per second
	local n=$1; shift
	for _ in $(seq 1 "$n"); do if "$@"; then return 0; fi; sleep 1; done
	return 1
}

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

echo "== Session 1: fresh world"
start_server
check "dedicated server started with NexTech" "$(grep -q 'NexTech API' "$LOG"; echo $?)"
check "NexTech API 1.2 (addons)" "$(grep -q 'NexTech API 1.2 ready' "$LOG"; echo $?)"
# M4.5/M4.6: the network world restores nextech_network.dat at start (empty in a fresh world).
check "network world started (nextech_network loaded)" "$(grep -q 'Network ready: 0 devices' "$LOG"; echo $?)"
send "forceload add $X $Z"; sleep 2
send "setblock $X $Y $Z nextech:diagnostic_device"; sleep 1
ID1="$(device_at $X $Y $Z)"
check "placed device received a UUID ($ID1)" "$([ -n "$ID1" ]; echo $?)"
check "new device is ACTIVE" "$([[ "$(status_of "$ID1")" == "status: ACTIVE" ]]; echo $?)"
# M5.1: the diagnostic device declares nextech:network_device and is admitted to the network.
check "diagnostic device admitted to the network and online" "$(wait_until 10 net_online "$ID1"; echo $?)"
check "its handlers are installed (none declared)" "$(wait_until 10 installed_no_handlers "$ID1"; echo $?)"

send "clone $X $Y $Z $X $Y $Z $X2 $Y $Z"; sleep 1
ID2="$(device_at $X2 $Y $Z)"
check "cloned device received a different UUID ($ID2)" "$([ -n "$ID2" ] && [ "$ID2" != "$ID1" ]; echo $?)"
check "original keeps its UUID after clone" "$([ "$(device_at $X $Y $Z)" == "$ID1" ]; echo $?)"
check "the clone is admitted as its own network device" "$(wait_until 10 net_online "$ID2"; echo $?)"
check "the clone gets its own installation" "$(wait_until 10 installed_no_handlers "$ID2"; echo $?)"

chunk_diag "before identity unload" $X $Y $Z
send "forceload remove $X $Z"
# DORMANT is only asserted once the server itself reports the chunk unloaded.
check "server reports chunk [625, 625] unloaded" "$(wait_until 40 chunk_unloaded $X $Y $Z; echo $?)"
chunk_diag "after identity unload" $X $Y $Z
DORMANT=1
for _ in $(seq 1 20); do
	if [[ "$(status_of "$ID1")" == "status: DORMANT" ]]; then DORMANT=0; break; fi
	sleep 1
done
check "real chunk unload makes the device DORMANT (record kept)" "$DORMANT"

send "forceload add $X $Z"
ACTIVE=1
for _ in $(seq 1 20); do
	sleep 1
	if [[ "$(status_of "$ID1")" == "status: ACTIVE" ]]; then ACTIVE=0; break; fi
done
check "chunk reload restores the same identity as ACTIVE" "$ACTIVE"
check "the reloaded device is admitted again and online" "$(wait_until 10 net_online "$ID1"; echo $?)"
check "the reloaded device is installed again" "$(wait_until 10 installed_no_handlers "$ID1"; echo $?)"

echo "== Session 1 (energy): circuits across a chunk border"
send "forceload add $CHUNK_A2_X $CHUNK_A2_Z"   # chunk 628; chunk 627 is loaded as its neighbour
check "chunks 627 and 628 (both halves of circuit A) are loaded" \
	"$(wait_until 20 chunk_is_loaded $GEN_A $Y $ZA && wait_until 20 chunk_is_loaded $BAT_A $Y $ZA; echo $?)"
send "setblock $GEN_A $Y $ZA nextech:generator"
send "nextech energy fuel $GEN_A $Y $ZA 2560000" # generators burn fuel
send "setblock $LAMP_A_X $Y $ZA nextech:copper_cable"
send "setblock $LAMP_A_X $LAMP_A_Y $ZA nextech:electric_lamp"
send "setblock $SW_A $Y $ZA nextech:power_switch[closed=true]"
send "setblock $CU_A2 $Y $ZA nextech:copper_cable"
send "setblock $RC_A $Y $ZA nextech:reinforced_cable"
send "setblock $BAT_A $Y $ZA nextech:battery"
send "setblock 10002 $Y $ZB nextech:reinforced_cable"
send "setblock 10001 $Y $ZB nextech:generator"
send "nextech energy fuel 10001 $Y $ZB 2560000" # generators burn fuel
send "setblock 10002 $((Y + 1)) $ZB nextech:generator"
send "nextech energy fuel 10002 $((Y + 1)) $ZB 2560000" # generators burn fuel
send "setblock 10002 $((Y - 1)) $ZB nextech:generator"
send "nextech energy fuel 10002 $((Y - 1)) $ZB 2560000" # generators burn fuel
send "setblock 10002 $Y $((ZB - 1)) nextech:generator"
send "nextech energy fuel 10002 $Y $((ZB - 1)) 2560000" # generators burn fuel
send "setblock $BRK_B $Y $ZB nextech:circuit_breaker"
send "setblock 10004 $Y $ZB nextech:reinforced_cable"
send "setblock $BAT_B $Y $ZB nextech:battery"
sleep 2
check "generator -> cables -> lamp delivers 32/32 FE/t" "$([ "$(lamp_received)" == "32/32" ]; echo $?)"
check "battery A charges from the surplus (+96 FE/t)" "$([ "$(battery_flow $BAT_A $Y $ZA)" == "+96" ]; echo $?)"
check "cross-border cable joins the battery to the generator's network" \
	"$([ "$(network_of $CU_A2 $Y $ZA)" == "$(network_of $BAT_A $Y $ZA)" ] && [ "$(network_of $BAT_A $Y $ZA)" != "network: none" ]; echo $?)"
V="$(energy_verify)"
check "energy invariants hold ($V)" "$([[ "$V" == "Energy verify: OK (15 nodes"* ]]; echo $?)"
trip_overload() { [[ "$(breaker_state)" == "breaker: TRIPPED (overload" ]]; }
check "breaker B trips on sustained overload (>= 512 FE/t for 20 ticks)" "$(wait_until 15 trip_overload; echo $?)"
check "tripped breaker stops the flow into battery B" "$([ "$(battery_flow $BAT_B $Y $ZB)" == "+0" ]; echo $?)"
send "nextech energy breaker $BRK_B $Y $ZB reset"; sleep 0.3
check "manual reset restores the flow (+512 FE/t)" "$([ "$(battery_flow $BAT_B $Y $ZB)" == "+512" ]; echo $?)"
check "breaker trips again while still overloaded" "$(wait_until 15 trip_overload; echo $?)"

send "nextech energy switch $SW_A $Y $ZA open"; sleep 1
check "open switch isolates battery A (+0)" "$([ "$(battery_flow $BAT_A $Y $ZA)" == "+0" ]; echo $?)"
check "lamp on the generator side stays powered" "$([ "$(lamp_received)" == "32/32" ]; echo $?)"
C1="$(battery_charge $BAT_A $Y $ZA)"
BAT_ID="$(device_at $BAT_A $Y $ZA)"
check "battery A holds a charge ($C1 FE)" "$([ -n "$C1" ] && [ "$C1" -gt 0 ]; echo $?)"

DEV_TOTAL="$(device_total)"
bat_dormant() { [[ "$(status_of "$BAT_ID")" == "status: DORMANT" ]]; }
chunk_diag "before battery unload" $BAT_A $Y $ZA
send "forceload remove $CHUNK_A2_X $CHUNK_A2_Z"
# DORMANT and node removal are only asserted once the server itself reports the chunk unloaded.
check "server reports chunk [628, 625] unloaded" "$(wait_until 40 chunk_unloaded $BAT_A $Y $ZA; echo $?)"
chunk_diag "after battery unload" $BAT_A $Y $ZA
check "chunk 627 (generator side) stays loaded" "$(chunk_is_loaded $GEN_A $Y $ZA; echo $?)"
check "real chunk unload makes battery A DORMANT" "$(wait_until 20 bat_dormant; echo $?)"
check "unloaded battery is no longer an energy node" \
	"$(energy_line $BAT_A $Y $ZA "No active energy node" | grep -q 'No active'; echo $?)"
V="$(energy_verify)"
check "invariants hold with half the circuit unloaded ($V)" "$([[ "$V" == "Energy verify: OK (13 nodes"* ]]; echo $?)"
check "lamp on the loaded side stays powered while the battery side is unloaded" "$([ "$(lamp_received)" == "32/32" ]; echo $?)"
sleep 10
check "NexTech does not load the chunk again (still unloaded 10 s later)" "$(chunk_unloaded $BAT_A $Y $ZA; echo $?)"
check "battery A still DORMANT 10 s later" "$(bat_dormant; echo $?)"

send "forceload add $CHUNK_A2_X $CHUNK_A2_Z"
check "server reports chunk [628, 625] loaded again" "$(wait_until 20 chunk_is_loaded $BAT_A $Y $ZA; echo $?)"
bat_active() { [[ "$(status_of "$BAT_ID")" == "status: ACTIVE" ]]; }
check "chunk reload restores battery A as ACTIVE" "$(wait_until 20 bat_active; echo $?)"
sleep 1
check "battery A keeps its UUID through unload and reload" "$([ "$(device_at $BAT_A $Y $ZA)" == "$BAT_ID" ]; echo $?)"
check "unload and reload create or lose no device record ($DEV_TOTAL total)" "$([ -n "$DEV_TOTAL" ] && [ "$(device_total)" == "$DEV_TOTAL" ]; echo $?)"
check "battery A charge preserved exactly through the real unload ($C1 FE)" "$([ "$(battery_charge $BAT_A $Y $ZA)" == "$C1" ]; echo $?)"
V="$(energy_verify)"
check "reload rebuilds all 15 nodes without duplicates ($V)" "$([[ "$V" == "Energy verify: OK (15 nodes"* ]]; echo $?)"
send "nextech energy switch $SW_A $Y $ZA close"; sleep 1
check "cross-border connection rebuilt: battery A charges again (+96)" "$([ "$(battery_flow $BAT_A $Y $ZA)" == "+96" ]; echo $?)"
send "nextech energy switch $SW_A $Y $ZA open"; sleep 1
C2="$(battery_charge $BAT_A $Y $ZA)"
echo "  info  battery A charge before restart: $C2 FE"
stop_server
check "registry file written" "$([ -f "$WORLD/data/nextech_devices.dat" ]; echo $?)"

energy_persisted() { # energy_persisted <label>
	sleep 1
	check "$1: battery A charge persisted exactly ($C2 FE)" "$([ "$(battery_charge $BAT_A $Y $ZA)" == "$C2" ]; echo $?)"
	check "$1: breaker B still tripped (overload)" "$([[ "$(breaker_state)" == "breaker: TRIPPED (overload" ]]; echo $?)"
	check "$1: switch still open" "$([ "$(switch_state)" == "switch: open" ]; echo $?)"
	check "$1: lamp powered" "$([ "$(lamp_received)" == "32/32" ]; echo $?)"
	local v; v="$(energy_verify)"
	check "$1: grid rebuilt with 15 nodes, no duplicates ($v)" "$([[ "$v" == "Energy verify: OK (15 nodes"* ]]; echo $?)"
}
echo "== Session 2: restart"
start_server
check "UUID persisted across restart" "$([ "$(device_at $X $Y $Z)" == "$ID1" ]; echo $?)"
check "clone's UUID persisted across restart" "$([ "$(device_at $X2 $Y $Z)" == "$ID2" ]; echo $?)"
check "network world restored both network devices after the restart" "$(grep -q 'Network ready: 2 devices' "$LOG"; echo $?)"
check "network file migrated or written as schema 2 without issues" "$(! grep -qE 'Network restore|Could not migrate nextech_network' "$LOG"; echo $?)"
check "restored device admitted again and online after the restart" "$(wait_until 15 net_online "$ID1"; echo $?)"
check "restored clone admitted again and online after the restart" "$(wait_until 15 net_online "$ID2"; echo $?)"
check "both are installed again after the restart (handlers are never saved)" \
	"$(wait_until 10 installed_no_handlers "$ID1" && wait_until 10 installed_no_handlers "$ID2"; echo $?)"
energy_persisted "restart"
send "save-all flush"; sleep 2   # BEFORE_SAVE refreshes the last-known-good copy
stop_server
check "last-known-good copy exists" "$([ -f "$WORLD/data/nextech_devices.dat.nextech-bak" ]; echo $?)"

echo "== Session 3: corrupted registry file"
# Persistence invariant (BATTERY_BANKS §16.4, §16.7): a source file that does not decode is never promoted to
# the known-good copy, by any read-back attempt (retries included), and the copy keeps the expected data.
MAIN="$WORLD/data/nextech_devices.dat"
BAK="$WORLD/data/nextech_devices.dat.nextech-bak"
kg_holds() { # kg_holds <file> <device id>: the file is complete gzip (CRC checked) and names the device
	python3 -I -c 'import gzip,sys; d=gzip.open(sys.argv[1]).read(); sys.exit(0 if sys.argv[2].encode() in d else 1)' "$1" "$2"; }
sha_of() { sha256sum "$1" | cut -d' ' -f1; }
check "session 3: a known-good copy exists before the corruption, decodes and holds the device" "$(kg_holds "$BAK" "$ID1"; echo $?)"
KG_BEFORE=$(sha_of "$BAK")
head -c 300 /dev/urandom > "$MAIN"
CORRUPT_SUM=$(sha_of "$MAIN")
start_server
# Pin the failure at once (vanilla has read the corrupt file and recovered from the copy): vanilla cannot
# rewrite the source, so every read-back attempt (and both retries, 1 s and 3 s) meets the corrupt bytes.
chmod 444 "$MAIN"
check "corruption detected and original preserved" "$(ls "$WORLD/nextech/backups/" 2>/dev/null | grep -q 'nextech_devices-unreadable-'; echo $?)"
check "registry recovered from last-known-good copy" "$(grep -q 'Recovered nextech_devices from its last-known-good copy' "$LOG"; echo $?)"
check "UUID intact after recovery" "$([ "$(device_at $X $Y $Z)" == "$ID1" ]; echo $?)"
energy_persisted "registry recovered"
send "save-all flush"; sleep 9   # BEFORE_SAVE read-back with its retries; nothing may be promoted meanwhile
check "session 3: the source stayed corrupt through the read-back and its retries" "$([ "$(sha_of "$MAIN")" == "$CORRUPT_SUM" ]; echo $?)"
check "session 3: corrupt source bytes were not promoted: the known-good copy is byte-identical to before" \
	"$([ "$(sha_of "$BAK")" == "$KG_BEFORE" ]; echo $?)"
check "session 3: the known-good copy still decodes and holds the device" "$(kg_holds "$BAK" "$ID1"; echo $?)"
chmod 644 "$MAIN"
stop_server
check "session 3: after vanilla rewrote the source, the known-good copy is valid, holds the device and is never the corrupt bytes" \
	"$(kg_holds "$BAK" "$ID1" && [ "$(sha_of "$BAK")" != "$CORRUPT_SUM" ]; echo $?)"

echo "== Session 4: registry files deleted"
rm -f "$WORLD/data/nextech_devices.dat" "$WORLD/data/nextech_devices.dat.nextech-bak"
start_server
check "missing registry entries repaired from hosts" "$(grep -q 'had no registry record; repaired from its host' "$LOG"; echo $?)"
check "repaired device keeps its UUID" "$([ "$(device_at $X $Y $Z)" == "$ID1" ]; echo $?)"
check "repaired clone keeps its UUID" "$([ "$(device_at $X2 $Y $Z)" == "$ID2" ]; echo $?)"
check "network kept the configuration of devices whose registry records were lost" "$(grep -q 'Network ready: 2 devices' "$LOG"; echo $?)"
check "repaired device admitted to the network again" "$(wait_until 15 net_online "$ID1"; echo $?)"
check "repaired battery keeps its UUID" "$([ "$(device_at $BAT_A $Y $ZA)" == "$BAT_ID" ]; echo $?)"
energy_persisted "registry repaired"
stop_server

echo "== Session 5: performance with a large grid"
start_server
send "forceload add 10000 10000 10063 10063"; sleep 3
# 64 x 64 copper cable plane (4096 cables), with 64 generators (8192 FE/t), 64 batteries and 64 lamps on top.
# The 64 touching batteries are one bank, so one grid node (docs/BATTERY_BANKS.md §2): 4240 nodes: 4096 cables,
# 64 generators, 64 lamps, 15 older ones and the bank. Cable blocks become hidden cables, so 202 device hosts remain.
send "fill 10000 110 10000 10063 110 10063 nextech:copper_cable"
# Neighbours face opposite ways, so they stay 64 single generators: placed all at once the same way round, they would
# become twin generators in the order of their random ids, and the number of nodes would differ from run to run.
for i in $(seq 0 63); do send "setblock $((10000 + i)) 111 10000 nextech:generator[facing=$([ $((i % 2)) -eq 0 ] && echo north || echo south)]"; done
send "fill 10000 111 10031 10063 111 10031 nextech:battery"
send "fill 10000 111 10063 10063 111 10063 nextech:electric_lamp"
sleep 15
mark; send "nextech energy stats"; wait_for "Since start:" 20 >/dev/null; sleep 0.5
after_marker | grep -E "Energy: |Last tick|Timing|Since start" | sed -E 's/^.*\(Minecraft\) /  stats /'
STATS="$(after_marker | grep -oE 'Energy: [0-9]+ nodes' | head -1)"
check "large grid built ($STATS)" "$([[ "$STATS" == "Energy: 4240 nodes" ]]; echo $?)"
V="$(energy_verify)"
check "large grid invariants hold ($V)" "$([[ "$V" == "Energy verify: OK (4240 nodes, 202 live energy hosts,"* ]]; echo $?)"
mark; send "tick query"; sleep 2
after_marker | grep -iE "tick|ms" | sed -E 's/^.*\(Minecraft\) /  tick /' | head -6
mark; send "nextech energy networks"; wait_for "Networks simulated" 20 >/dev/null; sleep 0.5
after_marker | grep -E " #[0-9]+:" | sed -E 's/^.*\(Minecraft\) /  net /' | head -5
stop_server

echo "== Session 6: a server (M11.1)"
SRV_X=10020; SRV_Z=10016
server_line() { # server_line <regex> ; first match in /nextech net status of the server
	mark; send "nextech net status $SRV_X $Y $SRV_Z"
	wait_for "access: |No loaded NexTech" 20 >/dev/null
	after_marker | grep -oE "$1" | head -1
}
server_online() { [ "$(server_line 'status: [a-z: ]+')" == "status: online" ]; }
start_server
send "setblock $SRV_X $((Y + 1)) $SRV_Z nextech:generator"
send "nextech energy fuel $SRV_X $((Y + 1)) $SRV_Z 2560000"
send "setblock $SRV_X $Y $SRV_Z nextech:server[facing=north]"; sleep 2
SRV_ID="$(device_at $SRV_X $Y $SRV_Z)"
check "server placed with its own UUID ($SRV_ID)" "$([ -n "$SRV_ID" ]; echo $?)"
check "the server is a powered network device, online without a laptop" "$(wait_until 15 server_online; echo $?)"
check "it uses 12 FE/t" "$([ "$(server_line 'power: on, using [0-9]+ FE/t')" == "power: on, using 12 FE/t" ]; echo $?)"
send "nextech net server $SRV_X $Y $SRV_Z name \"Plant control\""
send "nextech net server $SRV_X $Y $SRV_Z hide"; sleep 1
check "named" "$([ "$(server_line 'name: [A-Za-z ]+')" == "name: Plant control" ]; echo $?)"
check "hidden" "$([ "$(server_line 'listed: [a-z ()]+')" == "listed: no (hidden)" ]; echo $?)"
check "a server placed by a command has no owner and serves nothing" "$(server_line 'access: .*' | grep -q 'no owner: serves nothing'; echo $?)"
stop_server

echo "== Session 7: the server's settings after a restart"
start_server
check "server keeps its UUID across the restart" "$([ "$(device_at $SRV_X $Y $SRV_Z)" == "$SRV_ID" ]; echo $?)"
check "server online again after the restart" "$(wait_until 15 server_online; echo $?)"
check "its name persisted" "$([ "$(server_line 'name: [A-Za-z ]+')" == "name: Plant control" ]; echo $?)"
check "its listing persisted" "$([ "$(server_line 'listed: [a-z ()]+')" == "listed: no (hidden)" ]; echo $?)"
send "setblock $SRV_X $Y $SRV_Z minecraft:air"; sleep 1
# a console /setblock bypasses the block's removal callback: as for every device, the record is kept as
# ORPHANED (HOST_LOST), never left active (a player breaking it deletes it: ServerGameTests)
srv_orphaned() { [[ "$(status_of "$SRV_ID")" == "status: ORPHANED"* ]]; }
check "a server removed by /setblock is no longer active (orphaned)" "$(wait_until 10 srv_orphaned; echo $?)"
stop_server
check "no errors or exceptions in sessions 6, 7" "$(! grep -hE 'Exception|ERROR' "$RUN/it-6.log" "$RUN/it-7.log" \
	| grep -vE 'Failed to request yggdrasil public key|api\.minecraftservices\.com' | grep -q .; echo $?)"

# Sessions 1, 2, 4 and 5 must be error-free. Vanilla's Yggdrasil public-key fetch is ignored: it fails
# without internet access (not needed with online-mode=false) and is unrelated to NexTech. Session 3 corrupts a file on purpose, so vanilla's read
# error, vanilla's failed write to the read-only source and NexTech's refusal to promote it are expected there.
check "no errors or exceptions in sessions 1, 2, 4, 5" "$(! grep -hE 'Exception|ERROR' "$RUN/it-1.log" "$RUN/it-2.log" "$RUN/it-4.log" "$RUN/it-5.log" \
	| grep -vE 'NoSuchFileException: server.properties|Failed to load properties from file' \
	| grep -vE 'Failed to request yggdrasil public key|api\.minecraftservices\.com' | grep -q .; echo $?)"

echo
echo "Integration test: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
