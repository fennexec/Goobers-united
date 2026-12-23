#!/usr/bin/env bash
# NexTech battery banks with two real players (docs/BATTERY_BANKS.md §12 F4–F7; phase 5 acceptance).
#
# A real dedicated server and two real game clients: PlayerA (operator) and PlayerB (ordinary player), the
# same setup as scripts/multiplayer-test.sh. The clients only press "use" when asked
# (BatteryBankMultiplayerClientTest), so every owned battery is placed through the real client, network and
# placement path and is owned by that player. The rest is driven on the server with /nextechmp (test source
# set, operators only). Automations are created for the online players as the laptop stores them (owner id
# and name); making them in the laptop's Automate app is tested by BankLaptopGameTests and BankLaptopClientTest.
#
# Checks:
#   F4  A's and B's adjacent cells form two banks (seam); a cable and lamp on B's empty bank draw nothing from
#       A's charged bank over 200 ticks.
#   authorization: B's bank action on A's bank is refused; on B's own bank it applies; B's per-cell BATTERY
#       action changes one cell only; a cell of B's bank given to A leaves the bank at once and B's bank action
#       then changes only B's cells.
#   F6  ownerless cells group only with each other; B's bank action on them is refused, the operator's applies.
#   unknown ownership: two adjacent unknown cells stay single; the bank action is refused for the operator too.
#   F7  a provenance change (unknown, then resolved to A) regroups the cell; the three cells' energy is unchanged.
#   split/merge: a merged bank's action changes all its cells once; after a split the same rule kind changes only
#       the target's piece; earlier rules never run again.
#   F5  B places a charged item that came from A's cell: the cell is B's, holds the energy and mode, and joins
#       only B's cells.
#   readings: a condition on a bank member reads the bank's total; a falling trigger does not fire when a merge
#       drops the total, and fires once on a real fall.
#
# Usage: NEXTECH_GRADLE_FLAGS=--offline scripts/bank-multiplayer-test.sh
# Exit code 0 = every check passed. Logs: nextech-mod/run/mp-bank-results/
set -u -o pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MOD="$ROOT/nextech-mod"
SRV="$MOD/run/mp-server"
SYNC="$MOD/run/mp-sync"
OUT="$MOD/run/mp-bank-results"
FIFO="$OUT/console.fifo"
FLAGS="${NEXTECH_GRADLE_FLAGS:-}"
SERVER_PID=""; LOG=""; MARKFILE="$OUT/.mark"; PASS=0; FAIL=0; A_PID=""; B_PID=""
Y=-60; Z=3000
declare -A CLICKS=([A]=0 [B]=0)

rm -rf "${SRV:?}" "${SYNC:?}" "${OUT:?}"
mkdir -p "$SRV" "$SYNC" "$OUT"
touch "$SYNC/scenario-bank"
cat > "$SRV/server.properties" <<EOF
online-mode=false
server-port=25599
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
difficulty=peaceful
view-distance=6
simulation-distance=6
enforce-secure-profile=false
pause-when-empty-seconds=0
motd=NexTech bank multiplayer test
EOF
echo "eula=true" > "$SRV/eula.txt"
python3 -I - "$SRV/ops.json" <<'EOF'
import hashlib, json, sys, uuid
u = uuid.UUID(bytes=hashlib.md5(b"OfflinePlayer:PlayerA").digest(), version=3)
json.dump([{"uuid": str(u), "name": "PlayerA", "level": 4, "bypassesPlayerLimit": False}], open(sys.argv[1], "w"))
EOF

check() { if [ "$2" -eq 0 ]; then echo "  MP-CHECK PASS $1"; PASS=$((PASS + 1)); else echo "  MP-CHECK FAIL $1"; FAIL=$((FAIL + 1)); fi; }
send() { echo "$1" >&3; }
wait_for_log() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	grep -qE "$1" "$LOG" 2>/dev/null && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
after_marker() { awk -v m="$(cat "$MARKFILE")" 'found{print} index($0, m){found=1}' "$LOG"; }
wait_for() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	after_marker | grep -qE "$1" && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
mark() { local m="MPB_MARK_$(date +%s%N)_$RANDOM"; echo "$m" > "$MARKFILE"; send "say $m"; wait_for_log "$m" 30 >/dev/null; }
ask() { mark; send "$1"; wait_for "$2" 30 >/dev/null; after_marker; }
mp() { ask "nextechmp $1" "mp: " | grep -oE "mp: .*" | tail -1; }
cell() { mp "cell $1 $Y $Z"; }
cellz() { mp "cell $1 $Y $2"; }
rule() { mp "rule $*" | grep -oE "[0-9a-f-]{36}"; } # rule <player> bank|battery x y z mode [sx sy sz percent]: prints the id
result() { # result <id>: waits until it ran, prints "runs N last …"
	local r deadline=$((SECONDS + 30))
	while [ $SECONDS -lt $deadline ]; do r=$(mp "result $1"); echo "$r" | grep -q "runs [1-9]" && break; sleep 1; done
	echo "$r" | sed 's/^mp: result [0-9a-f-]* //'
}
expect() { # expect <label> <text> <regex>
	echo "      $2"; echo "$2" | grep -qE "$3"; check "$1" $?
}
click_once() { # click_once <A|B> <x> <z> [keep]
	local who="Player$1" n
	CLICKS[$1]=$((CLICKS[$1] + 1)); n=${CLICKS[$1]}
	send "tp $who $(( $2 )).5 $Y $(( $3 + 2 )).5 180 39" # two blocks south, looking north at the floor's top face
	[ "${4:-}" = keep ] || mp "hold $who" > /dev/null
	sleep 1
	touch "$SYNC/click-$1-$n"
	local deadline=$((SECONDS + 60))
	while [ ! -f "$SYNC/clicked-$1-$n" ] && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
	[ -f "$SYNC/clicked-$1-$n" ] || { echo "      (client $1 did not click $n)"; return 1; }
	sleep 1
	# out of the way: a player left standing at an aiming spot would take the other player's click
	if [ "$1" = A ]; then send "tp $who 2995.5 $Y 2990.5"; else send "tp $who 3015.5 $Y 2990.5"; fi
}
click() { # click <A|B> <x> <z> [keep]: the player places a plain battery (with keep: what it holds) at (x, Y, z); one retry
	local try
	for try in 1 2; do
		click_once "$@"
		mp "cell $2 $Y $3" | grep -q " none$" || return 0
		echo "      (click $1 at $2 $3 placed nothing; retrying: the client's first input after a teleport can be lost)"
		sleep 1
	done
	return 1
}
cleanup() { touch "$SYNC/done" 2>/dev/null; exec 3>&- 2>/dev/null; [ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null; rm -f "$FIFO" "$MARKFILE"; }
trap cleanup EXIT

(cd "$ROOT" && ./gradlew --console=plain -q $FLAGS :nextech-mod:gametestClasses) || exit 2
LOG="$OUT/server.log"; : > "$MARKFILE"
rm -f "$FIFO"; mkfifo "$FIFO"
(cd "$ROOT" && exec ./gradlew --console=plain -q $FLAGS :nextech-mod:runMpServer < "$FIFO" > "$LOG" 2>&1) &
SERVER_PID=$!
exec 3>"$FIFO"
wait_for_log 'Done \(' 300 || { echo "Server did not start (see $LOG)"; tail -30 "$LOG"; exit 2; }
send "setworldspawn 3007 $Y $Z"; send "gamerule spawnChunkRadius 0"; send "gamerule doDaylightCycle false"
send "forceload add 3000 2990 3020 3010"
sleep 2
(cd "$ROOT" && exec ./gradlew --console=plain -q $FLAGS :nextech-mod:runMpClientA > "$OUT/client-a.log" 2>&1) &
A_PID=$!
sleep 20
(cd "$ROOT" && exec ./gradlew --console=plain -q $FLAGS :nextech-mod:runMpClientB > "$OUT/client-b.log" 2>&1) &
B_PID=$!
deadline=$((SECONDS + 900))
while { [ ! -f "$SYNC/joined-A" ] || [ ! -f "$SYNC/joined-B" ]; } && [ $SECONDS -lt $deadline ]; do sleep 1; done
[ -f "$SYNC/joined-A" ] && [ -f "$SYNC/joined-B" ] || { echo "clients did not join"; exit 2; }
send "gamemode survival PlayerA"; send "gamemode survival PlayerB"
sleep 3

echo "== placement by the real clients"
for x in 3005 3006 3007; do click A $x $Z; done
for x in 3008 3009; do click B $x $Z; done
sleep 2
expect "A's three cells: one bank of A" "$(cell 3005)" "own KNOWN_OWNER PlayerA .*status COMPLETE bank 3 "
expect "B's two cells next to them: one bank of B (a seam, not one bank of five)" "$(cell 3008)" "own KNOWN_OWNER PlayerB .*status COMPLETE bank 2 "

echo "== F4: a cable on B's bank draws nothing from A's bank"
for x in 3005 3006 3007; do mp "charge $x $Y $Z 50000" > /dev/null; done
send "setblock 3009 $Y $((Z - 1)) nextech:copper_cable"; send "setblock 3009 $Y $((Z - 2)) nextech:electric_lamp"
sleep 10
expect "F4: A's bank keeps its 150,000 FE" "$(cell 3006)" "bank 3 150000$"
expect "F4: B's bank stays empty" "$(cell 3009)" "bank 2 0$"
ask "execute if block 3009 $Y $((Z - 2)) nextech:electric_lamp[lit=false]" "Test passed|Test failed" | grep -q "Test passed"
check "F4: the lamp on B's cable stays dark" $?

echo "== authorization"
expect "B's bank action on A's bank is refused" "$(result "$(rule PlayerB bank 3006 $Y $Z disabled)")" "last skipped: its owner may no longer configure the target$"
expect "A's cells unchanged" "$(cell 3005)" "mode BOTH"
expect "B's bank action on B's bank applies" "$(result "$(rule PlayerB bank 3008 $Y $Z input_only)")" "runs 1 last bank of 2 cells set to charge only$"
expect "B's per-cell BATTERY action changes one cell" "$(result "$(rule PlayerB battery 3009 $Y $Z output_only)")" "runs 1 last battery set to discharge only$"
expect "the other cell of B's bank keeps its mode" "$(cell 3008)" "mode INPUT_ONLY"
mp "owner 3009 $Y $Z PlayerA" > /dev/null; sleep 1
expect "a cell given to A leaves B's bank at once" "$(cell 3009)" "own KNOWN_OWNER PlayerA .*status SINGLE"
expect "B's bank action now changes B's cell only" "$(result "$(rule PlayerB bank 3008 $Y $Z both)")" "runs 1 last bank of 1 cell set to normal$"
expect "the cell now A's was not changed by B's rule" "$(cell 3009)" "mode OUTPUT_ONLY"
mp "owner 3009 $Y $Z PlayerB" > /dev/null; sleep 1
expect "given back: B's bank of 2 again" "$(cell 3009)" "own KNOWN_OWNER PlayerB .*status COMPLETE bank 2 "

echo "== F6: ownerless cells; unknown ownership"
send "setblock 3005 $Y $((Z + 4)) nextech:battery"; send "setblock 3006 $Y $((Z + 4)) nextech:battery"
send "setblock 3005 $Y $((Z + 6)) nextech:battery"; send "setblock 3006 $Y $((Z + 6)) nextech:battery"
sleep 2
mp "owner 3005 $Y $((Z + 6)) unknown" > /dev/null; mp "owner 3006 $Y $((Z + 6)) unknown" > /dev/null
sleep 1
expect "F6: ownerless cells group with each other" "$(cellz 3005 $((Z + 4)))" "own KNOWN_UNOWNED - .*status COMPLETE bank 2 "
expect "F6: B's bank action on ownerless cells is refused" "$(result "$(rule PlayerB bank 3005 $Y $((Z + 4)) disabled)")" "last skipped: its owner may no longer configure the target$"
expect "F6: the operator's bank action on them applies" "$(result "$(rule PlayerA bank 3006 $Y $((Z + 4)) disabled)")" "runs 1 last bank of 2 cells set to off$"
expect "unknown cells never group, not even with each other" "$(cellz 3005 $((Z + 6)))" "own OWNERSHIP_UNKNOWN - .*status OWNERSHIP_UNKNOWN bank 0 0$"
expect "unknown: the operator's bank action is refused" "$(result "$(rule PlayerA bank 3005 $Y $((Z + 6)) disabled)")" "last skipped: battery ownership unknown$"
expect "unknown: B's bank action is refused" "$(result "$(rule PlayerB bank 3006 $Y $((Z + 6)) disabled)")" "last skipped: its owner may no longer configure the target$"
expect "unknown cells unchanged" "$(cellz 3006 $((Z + 6)))" "mode BOTH"

echo "== F7: a provenance change regroups; energy unchanged"
mp "owner 3006 $Y $Z unknown" > /dev/null; sleep 1
expect "F7: the unknown cell leaves A's bank" "$(cell 3006)" "own OWNERSHIP_UNKNOWN - stored 50000 .*status OWNERSHIP_UNKNOWN"
expect "F7: its former neighbours work singly, energy kept" "$(cell 3005)" "stored 50000 .*status SINGLE"
mp "owner 3006 $Y $Z PlayerA" > /dev/null; sleep 1
expect "F7: resolved to A, it rejoins: one bank of 150,000 FE" "$(cell 3007)" "status COMPLETE bank 3 150000$"

echo "== split and merge"
click B 3010 $Z
sleep 1
expect "merge: B's bank of 3" "$(cell 3010)" "own KNOWN_OWNER PlayerB .*status COMPLETE bank 3 "
R1=$(rule PlayerB bank 3010 $Y $Z disabled)
expect "the merged bank's action changes all three once" "$(result "$R1")" "runs 1 last bank of 3 cells set to off$"
mp "breakas PlayerB 3009 $Y $Z" > /dev/null; sleep 1
expect "split: 3008 alone" "$(cell 3008)" "status SINGLE"
expect "after the split the bank action changes only the target's piece" "$(result "$(rule PlayerB bank 3010 $Y $Z both)")" "runs 1 last bank of 1 cell set to normal$"
expect "the other piece keeps the earlier mode" "$(cell 3008)" "mode DISABLED"
expect "A's bank was never touched by B's rules" "$(cell 3006)" "mode BOTH .*bank 3 150000$"
sleep 2
expect "the merged-bank rule ran exactly once" "$(result "$R1")" "runs 1 "
send "kill @e[type=item]"

echo "== F5: B places a charged item that came from A's cell"
mp "charge 3007 $Y $Z 40000 input_only" > /dev/null
expect "A breaks the charged cell" "$(mp "breakas PlayerA 3007 $Y $Z")" "broken true"
expect "the drop carries a claim" "$(mp "hold PlayerB pickup")" "holding 1 claimed"
click B 3007 $Z keep
sleep 1
expect "F5: the cell is B's, with A's 40,000 FE and its mode, in a bank with B's cell 3008 only" "$(cell 3007)" "own KNOWN_OWNER PlayerB stored 40000 mode INPUT_ONLY status COMPLETE bank 2 40000$"
expect "F5: A's bank is the other two cells" "$(cell 3006)" "own KNOWN_OWNER PlayerA .*bank 2 100000$"

echo "== readings: conditions and triggers on bank totals"
mp "charge 3008 $Y $Z 0 disabled" > /dev/null; mp "charge 3007 $Y $Z 40000 disabled" > /dev/null # B's bank: 40,000 / 200,000 = 20 %
sleep 1
C1=$(rule PlayerB battery 3008 $Y $Z disabled 3008 $Y $Z 15); echo "      rule $C1"
expect "a condition on 3008 (itself empty) reads its bank: 20 % >= 15 %" "$(result "$C1")" "runs 1 last battery already off$"
C2=$(rule PlayerB battery 3008 $Y $Z disabled 3008 $Y $Z 30); echo "      rule $C2"
expect "the same at 30 % is not met, naming the bank" "$(result "$C2")" "last skipped: condition not met \(bank of 2 cells 20%\)$"
mp "charge 3007 $Y $Z 80000 disabled" > /dev/null; mp "charge 3008 $Y $Z 80000 disabled" > /dev/null # 80 %
T=$(mp "trigger PlayerB 3008 $Y $Z 50 3008 $Y $Z" | grep -oE "[0-9a-f-]{36}")
sleep 2
click B 3009 $Z # bridges to B's 3010: the bank of 4 holds 160,000 / 400,000 = 40 %, below 50 % by a merge
sleep 3
expect "a merge across the threshold fires nothing" "$(mp "result $T")" "runs 0 "
for x in 3007 3008 3009 3010; do mp "charge $x $Y $Z 90000 disabled" > /dev/null; done # 90 %: armed again
sleep 2
for x in 3007 3008 3009 3010; do mp "charge $x $Y $Z 10000 disabled" > /dev/null; done # a real fall to 10 %
sleep 3
expect "a real fall fires once" "$(mp "result $T")" "runs 1 "
sleep 2
expect "and only once" "$(mp "result $T")" "runs 1 "

touch "$SYNC/done"
deadline=$((SECONDS + 120))
while { kill -0 "$A_PID" 2>/dev/null || kill -0 "$B_PID" 2>/dev/null; } && [ $SECONDS -lt $deadline ]; do sleep 1; done
kill "$A_PID" "$B_PID" 2>/dev/null
wait "$A_PID"; A_EXIT=$?
wait "$B_PID"; B_EXIT=$?
send "save-all flush"; sleep 2; send "stop"
deadline=$((SECONDS + 120))
while kill -0 "$SERVER_PID" 2>/dev/null && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
ERRORS=$(grep -E "ERROR|Exception" "$LOG" | grep -ic "nextech")
echo "== server log lines with ERROR/Exception mentioning nextech: $ERRORS"
grep -E "ERROR|Exception" "$LOG" | grep -i "nextech" | head -5
echo "Bank multiplayer test: $PASS passed, $FAIL failed; client exits A=$A_EXIT B=$B_EXIT"
[ "$FAIL" -eq 0 ] && [ "$A_EXIT" -eq 0 ] && [ "$B_EXIT" -eq 0 ] && [ "$ERRORS" -eq 0 ]
