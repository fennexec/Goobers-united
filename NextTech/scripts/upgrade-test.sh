#!/usr/bin/env bash
# Updating a world: the released OLD jar builds one on a clean production Fabric server, then the NEW jar opens it.
# No development classpath, no test code: exactly what a server owner does by replacing the file in mods/.
#
# Usage: scripts/upgrade-test.sh <work dir> <fabric server launcher jar> <fabric api jar> <old nextech jar> <new nextech jar>
#   The work dir is created and wiped. Exit code 0 = every check passed.
set -u -o pipefail
[ $# -eq 5 ] || { sed -n 2,8p "$0"; exit 2; }
WORK="$1"; LAUNCHER="$(realpath "$2")"; FAPI="$(realpath "$3")"; OLD="$(realpath "$4")"; NEW="$(realpath "$5")"
[ -e "$WORK" ] && [ ! -e "$WORK/.upgrade-test" ] && { echo "$WORK exists and is not a work dir of this test"; exit 2; }
rm -rf "$WORK"; mkdir -p "$WORK/mods"; touch "$WORK/.upgrade-test"; cd "$WORK" || exit 2
FIFO="$PWD/console.fifo"; PASS=0; FAIL=0; PID=""; N=0; LOG=""
trap 'exec 3>&- 2>/dev/null; [ -n "$PID" ] && kill "$PID" 2>/dev/null; rm -f "$FIFO"' EXIT
check() { if [ "$2" -eq 0 ]; then echo "  PASS  $1"; PASS=$((PASS + 1)); else echo "  FAIL  $1"; FAIL=$((FAIL + 1)); fi; }
send() { echo "$1" >&3; }
wait_log() { local d=$((SECONDS + $2)); while [ $SECONDS -lt $d ]; do grep -qE "$1" "$LOG" 2>/dev/null && return 0; kill -0 "$PID" 2>/dev/null || return 1; sleep 0.3; done; return 1; }
ask() { # ask <command> [seconds] : what the server printed for it
	local a="UP_${RANDOM}_$SECONDS" b; b="${a}_end"; send "say $a"; send "$1"; sleep "${2:-0.4}"; send "say $b"; wait_log "$b" 30
	awk -v a="$a" -v b="$b" 'index($0, b){exit} f{print} index($0, a){f=1}' "$LOG"; }
until_ok() { local d=$((SECONDS + $1)); shift; while [ $SECONDS -lt $d ]; do "$@" && return 0; sleep 1; done; return 1; }
start() { # start <nextech jar>
	N=$((N + 1)); LOG="$PWD/server-$N.log"; rm -f mods/*.jar; cp "$FAPI" "$1" mods/; rm -f "$FIFO"; mkfifo "$FIFO"
	java -Xmx1500M -jar "$LAUNCHER" nogui < "$FIFO" > "$LOG" 2>&1 & PID=$!; exec 3>"$FIFO"
	wait_log 'Done \(' 300 || { echo "server did not start"; tail -20 "$LOG"; exit 2; }; sleep 1; }
stop() { send "save-all flush"; sleep 2; send stop; local d=$((SECONDS + 90)); while kill -0 "$PID" 2>/dev/null && [ $SECONDS -lt $d ]; do sleep 0.3; done; exec 3>&-; wait "$PID"; PID=""; }
echo "eula=true" > eula.txt
cat > server.properties <<P
level-type=minecraft\:flat
online-mode=false
server-port=25597
pause-when-empty-seconds=0
view-distance=4
simulation-distance=4
max-tick-time=-1
generate-structures=false
spawn-monsters=false
P
Y=100
id_at() { ask "nextech device at $1 $2 $3" | grep -oE "Device [0-9a-f-]{36}" | head -1 | cut -d' ' -f2; }
node() { ask "nextech energy node $1 $2 $3" | grep -oE "$4" | head -1; }
charge() { node "$1" "$2" "$3" "battery: [0-9]+" | grep -oE "[0-9]+"; }
status() { ask "nextech net status $1 $2 $3"; }
is_block() { ask "execute if block $1 $2 $3 $4" | grep -q "Test passed"; }
errors() { grep -hE "ERROR|Exception" "$LOG" | grep -vE "yggdrasil|api.minecraftservices.com|NoSuchFileException: server.properties|Failed to load properties"; }
# far from spawn; the energy line crosses a chunk border (x 1007|1008), a second place stays unloaded at first
CELLS="1003 1004 1005 1007 1008 1009"
DEVICES="gen:1002:1000 switch:1006:1000 switch2:1010:1000 lamp:1011:1000 battery:1008:1001 breaker:1003:1001 router:1002:1008 netswitch:1005:1008 ap:1002:1005 term1:1005:1011 term2:1008:1008"

echo "== the old version builds a world"
start "$OLD"
send "forceload add 1000 1000 1016 1016"; send "forceload add 1200 1000"; sleep 2
send "fill 999 $((Y - 1)) 999 1017 $((Y - 1)) 1017 minecraft:stone"
send "setblock 1002 $Y 1000 nextech:generator"; for x in $CELLS; do send "setblock $x $Y 1000 nextech:copper_cable"; done
send "setblock 1009 $Y 1000 nextech:reinforced_cable"
send "setblock 1006 $Y 1000 nextech:power_switch[closed=true]"; send "setblock 1010 $Y 1000 nextech:power_switch[closed=true]"; send "setblock 1011 $Y 1000 nextech:electric_lamp"
send "setblock 1008 $Y 1001 nextech:battery"; send "setblock 1003 $Y 1001 nextech:circuit_breaker"
send "setblock 1200 $Y 1000 nextech:generator"; send "setblock 1201 $Y 1000 nextech:copper_cable"; send "setblock 1202 $Y 1000 nextech:electric_lamp"
send "setblock 1002 $Y 1008 nextech:router"; send "setblock 1005 $Y 1008 nextech:network_switch"; send "setblock 1002 $Y 1005 nextech:access_point"
send "setblock 1005 $Y 1011 nextech:terminal"; send "setblock 1008 $Y 1008 nextech:terminal"; sleep 3
for c in "1003 1008" "1004 1008" "1002 1007" "1002 1006" "1005 1009" "1005 1010" "1006 1008" "1007 1008"; do send "nextech cable place ${c% *} $Y ${c#* }"; done
# generators burn fuel and network devices need power since alpha.2 (alpha.1 does not know the command and needs neither)
send "nextech energy fuel 1002 $Y 1000 2560000"
for p in "1002 1008" "1005 1008" "1002 1005" "1005 1011" "1008 1008"; do send "setblock ${p% *} $((Y + 1)) ${p#* } nextech:generator"; send "nextech energy fuel ${p% *} $((Y + 1)) ${p#* } 2560000"; done
sleep 8
declare -A ID; for d in $DEVICES; do IFS=: read -r n x z <<< "$d"; ID[$n]="$(id_at "$x" $Y "$z")"; done
check "all devices there" "$(for n in "${!ID[@]}"; do [ -n "${ID[$n]}" ] || exit 1; done; echo $?)"
check "the lamp is lit" "$(is_block 1011 $Y 1000 'nextech:electric_lamp[lit=true]'; echo $?)"
ADDR="$(status 1005 $Y 1011 | grep -oE 'address: [0-9.]+')"; check "a terminal has an address ($ADDR)" "$([ -n "$ADDR" ]; echo $?)"
send "nextech energy switch 1010 $Y 1000 open"; send "nextech energy switch 1006 $Y 1000 open"; sleep 1 # nothing left to charge or drain it
CHARGE="$(charge 1008 $Y 1001)"; check "the battery is charged ($CHARGE FE)" "$([ "${CHARGE:-0}" -gt 0 ]; echo $?)"
send "forceload remove 1200 1000"; sleep 3
stop; cp -r world world-old

echo "== the new version opens it"
start "$NEW"; sleep 4
check "no error while loading" "$([ -z "$(errors)" ]; echo $?)"; errors | head -5
same() { local d n x z; for d in $DEVICES; do IFS=: read -r n x z <<< "$d"; [ "$(id_at "$x" $Y "$z")" == "${ID[$n]}" ] || { echo "$n changed" >&2; return 1; }; done; }
check "every device keeps its identity" "$(same; echo $?)"
check "cable blocks are gone" "$(for x in $CELLS; do is_block $x $Y 1000 minecraft:air || exit 1; done; echo $?)"
check "nothing dropped" "$(ask 'execute if entity @e[type=item]' | grep -q 'Test failed'; echo $?)"
check "the battery kept its charge" "$([ "$(charge 1008 $Y 1001)" == "$CHARGE" ]; echo $?)"
check "the switch is still open" "$(node 1006 $Y 1000 'switch: [a-z]+' | grep -q open; echo $?)"
verified() { ask "nextech energy verify" | grep -q "verify: OK"; }
check "the energy grid is consistent" "$(verified; echo $?)"
send "nextech energy fuel 1002 $Y 1000 2560000"; send "nextech energy switch 1006 $Y 1000 close"; send "nextech energy switch 1010 $Y 1000 close"; sleep 3
check "with fuel the lamp burns through the converted cables" "$(is_block 1011 $Y 1000 'nextech:electric_lamp[lit=true]'; echo $?)"
charging() { [ "$(charge 1008 $Y 1001)" -gt "$CHARGE" ]; }; check "and the battery charges" "$(until_ok 10 charging; echo $?)"
for p in "1002 1008" "1005 1008" "1002 1005" "1005 1011" "1008 1008"; do send "setblock ${p% *} $((Y + 1)) ${p#* } nextech:generator"; send "nextech energy fuel ${p% *} $((Y + 1)) ${p#* } 2560000"; done
addressed() { status 1005 $Y 1011 | grep -qF "$ADDR"; }
check "powered, the terminal is back at its address over the old network cables" "$(until_ok 20 addressed; echo $?)"
check "the other terminal is connected" "$(status 1008 $Y 1008 | grep -qE 'connected: cable'; echo $?)"
send "forceload add 1200 1000"; sleep 4; send "nextech energy fuel 1200 $Y 1000 1000000"; sleep 2
check "an area first loaded later converts too" "$(is_block 1201 $Y 1000 minecraft:air && is_block 1202 $Y 1000 'nextech:electric_lamp[lit=true]'; echo $?)"
stop

echo "== and once more"
start "$NEW"; sleep 4
check "every device keeps its identity" "$(same; echo $?)"
check "the lamp still burns" "$(is_block 1011 $Y 1000 'nextech:electric_lamp[lit=true]'; echo $?)"
check "the energy grid is consistent" "$(verified; echo $?)"
check "the terminal keeps its address" "$(until_ok 20 addressed; echo $?)"
check "no errors" "$([ -z "$(errors)" ]; echo $?)"; errors | head -5
stop
echo; echo "Upgrade test: $PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
