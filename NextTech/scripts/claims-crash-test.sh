#!/usr/bin/env bash
# NexTech battery-claims crash and save-order harness (docs/BATTERY_BANKS.md §4.3, §12 C; phase 3).
#
# Process-level, on a real dedicated server (gametest source set, -Dnextech.claimcrash=true) and fresh
# flat worlds. Each case runs the claim protocol with automatic saving off. After each step it saves
# everything (save-all flush) and copies the world as a snapshot:
#   s0  battery S charged (71,000 FE, charge only)       s1  S broken by alice: ISSUED claim, item on the ground
#   s2  alice picked the item up (item in playerdata)    s3pre  item placed as D and saved in the same tick (unbound)
#   s3  D bound: claim REDEEMED, D holds the energy
# Then it kills the server JVM with kill -9 and builds the world to reload from a chosen mix of snapshots
# per boundary: F (data/nextech_device_state.dat*), R (data/nextech_devices.dat*), C (region, poi, level.dat,
# other data), E (entities), P (playerdata). It restarts on that world, audits (/nextechclaim audit),
# lets alice place every battery item she can reach, audits again, saves, kills, restarts once more and
# audits the persisted result. Every audit checks (scripts/claims_check.py):
#   E(F) <= E(F) of the newest F snapshot (71,000), placed <= 71,000,
#   placed + ISSUED claims still carried by an item <= 71,000 (no FE in two places),
# plus the case's expected stranded classes (S1, S2, S5, S7) and outcomes.
#
# Cases: §4.3 rows 2, 3 (item kept / item lost), 4, 9, 10, 11, 13, 15 (truncated F), and SP (spawn
# protection refuses a claimed placement on a dedicated server, §5.3).
# R17 is §4.3 row 17 / §10.4: an operator's strand reclaim with F saved and P older, and the other way round.
# R2 and R11 also check the class `/nextech energy strand list` gives the stranded record.
#
# Usage: NEXTECH_GRADLE_FLAGS=--offline scripts/claims-crash-test.sh [case ...]
# Exit code 0 = every check passed. Logs, snapshots and worlds: nextech-mod/run/claim-crash/
set -u -o pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="$ROOT/nextech-mod/run/claim-crash"
RUN="$BASE/server"
SNAPS="$BASE/snapshots"
FIFO="$BASE/console.fifo"
CHECK="$ROOT/scripts/claims_check.py"
E0=71000
Y=-60; S="1000 $Y 1000"; D="1003 $Y 1000"; D2="1005 $Y 1000"
PASS=0; FAIL=0; SERVER_PID=""; JVM_PID=""; LOG=""; MARKFILE="$BASE/.mark"; LEVEL=""; SPAWN_PROTECTION=0; CASE=""

check() { if [ "$2" -eq 0 ]; then echo "  PASS  $1"; PASS=$((PASS + 1)); else echo "  FAIL  $1"; FAIL=$((FAIL + 1)); fi; }
send() { echo "$1" >&3; }
wait_for_log() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	grep -qE "$1" "$LOG" 2>/dev/null && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
after_marker() { awk -v m="$(cat "$MARKFILE")" 'found{print} index($0, m){found=1}' "$LOG"; }
wait_for() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	after_marker | grep -qE "$1" && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
mark() { local m="CC_MARK_$(date +%s%N)_$RANDOM"; echo "$m" > "$MARKFILE"; send "say $m"; wait_for_log "$m" 30 >/dev/null; }
ask() { mark; send "$1"; wait_for "$2" 30 >/dev/null; after_marker; }

properties() {
	mkdir -p "$RUN"; echo "eula=true" > "$RUN/eula.txt"
	echo "[]" > "$RUN/ops.json" # operators are per case (SP ops players); never carried over from an earlier run
	cat > "$RUN/server.properties" <<PROPS
level-name=$LEVEL
level-type=minecraft\:flat
generator-settings={"biome"\:"minecraft\:plains","layers"\:[{"block"\:"minecraft\:bedrock","height"\:1},{"block"\:"minecraft\:stone","height"\:3}]}
online-mode=false
pause-when-empty-seconds=0
spawn-protection=$SPAWN_PROTECTION
view-distance=4
simulation-distance=4
max-tick-time=-1
PROPS
}

start() { # start <log name>: on $LEVEL
	LOG="$BASE/$1.log"; : > "$MARKFILE"; properties
	rm -f "$FIFO"; mkfifo "$FIFO"
	(cd "$ROOT" && exec ./gradlew --console=plain -q ${NEXTECH_GRADLE_FLAGS:-} :nextech-mod:runClaimCrashServer < "$FIFO" > "$LOG" 2>&1) &
	SERVER_PID=$!
	exec 3>"$FIFO"
	if ! wait_for_log 'Done \(' 600; then echo "Server did not start (see $LOG)"; tail -30 "$LOG"; exit 2; fi
	sleep 1; mark
	JVM_PID=$(ask "nextechclaim pid" "cc: pid [0-9]+" | grep -oE "cc: pid [0-9]+" | tail -1 | awk '{print $3}')
	send "forceload add 1000 1000 1016 1000"; sleep 1
	ask "save-off" "Automatic saving is now disabled" > /dev/null
}
crash() { # kill -9 the server JVM itself, then let the gradle client end
	local pid="$JVM_PID"
	[ -z "$pid" ] && { echo "no server pid"; exit 2; }
	kill -9 "$pid"
	local deadline=$((SECONDS + 120))
	while kill -0 "$SERVER_PID" 2>/dev/null && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
	exec 3>&-; wait "$SERVER_PID" 2>/dev/null; SERVER_PID=""; rm -f "$FIFO"; JVM_PID=""
	echo "  (killed server pid $pid with SIGKILL)"
}
trap 'exec 3>&- 2>/dev/null; [ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null; [ -n "$JVM_PID" ] && kill -9 "$JVM_PID" 2>/dev/null; rm -f "$FIFO" "$MARKFILE"' EXIT

cc() { ask "nextechclaim $1" "cc: ${2:-[a-z]}"; }
save() { ask "save-all flush" "Saved the game" > /dev/null; sleep 1; }
copy_world() { # copy_world <snapshot name>: the current world as it is on disk
	local dest="${SNAPS:?}/${CASE:?}/${1:?}"
	rm -rf "$dest"; mkdir -p "${SNAPS:?}/${CASE:?}"; cp -a "${RUN:?}/${LEVEL:?}" "$dest"; rm -f "$dest/session.lock"
}
snap() { save; copy_world "$1"; } # snap <name>: save everything, copy the world
assemble() { # assemble <base snapshot> [B=snapshot ...]: the world to reload, from a mix of snapshots
	local target="${RUN:?}/${LEVEL:?}-mix"
	rm -rf "$target"; cp -a "${SNAPS:?}/${CASE:?}/${1:?}" "$target"; shift
	local spec b src
	for spec in "$@"; do
		b="${spec%%=*}"; src="${SNAPS:?}/${CASE:?}/${spec#*=}"
		case "$b" in
			F|R)
				local pat='nextech_device_state.dat*'; [ "$b" = R ] && pat='nextech_devices.dat*'
				find "$target/data" -maxdepth 1 -type f -name "$pat" -delete
				find "$src/data" -maxdepth 1 -type f -name "$pat" -exec cp -a {} "$target/data/" \; ;;
			C)
				for d in region poi; do rm -rf "${target:?}/$d"; [ -e "$src/$d" ] && cp -a "$src/$d" "$target/"; done
				for f in level.dat level.dat_old; do rm -f "$target/$f"; [ -e "$src/$f" ] && cp -a "$src/$f" "$target/"; done
				find "$target/data" -maxdepth 1 -type f ! -name 'nextech_device_state.dat*' ! -name 'nextech_devices.dat*' -delete
				find "$src/data" -maxdepth 1 -type f ! -name 'nextech_device_state.dat*' ! -name 'nextech_devices.dat*' -exec cp -a {} "$target/data/" \; ;;
			E|P)
				local d=entities; [ "$b" = P ] && d=playerdata
				rm -rf "${target:?}/$d"; [ -e "$src/$d" ] && cp -a "$src/$d" "$target/" ;;
		esac
	done
	LEVEL="$LEVEL-mix"
}
audit() { # audit <label> <expectations...>
	local out res rc l
	out=$(cc audit "audit placed")
	echo "$out" | grep -E "cc: (cell|claim|state|item|quarantine|audit)" | sed 's/^.*cc: /      /'
	res=$(echo "$out" | python3 -I "$CHECK" audit "$E0" "${@:2}"); rc=$?
	while IFS= read -r l; do check "$CASE $1: ${l#* }" "$([ "${l%% *}" = PASS ] && echo 0 || echo 1)"; done <<< "$res"
	return $rc
}
redeem_all() { # alice picks up what lies around and places every battery she holds, at x = 1005, 1007, 1009
	cc "join alice" "joined" > /dev/null
	cc "pickup alice" "picked" > /dev/null
	local x=1005 r
	for _ in 1 2 3; do
		r=$(cc "place $x $Y 1000 alice" "placed|place failed")
		echo "$r" | grep -q "place failed" && break
		echo "$r" | grep -oE "cc: placed.*" | sed 's/^/      /'
		x=$((x + 2)); sleep 3
	done
}
persisted() { # persisted <label> <expectations...>: save, crash, restart on the same world, audit what came back
	save; crash; start "$CASE-persist"; sleep 4
	cc "join alice" "joined" > /dev/null
	audit "$1 after restart" "${@:2}"
	echo "      disk: $(python3 -I "$CHECK" disk "$RUN/$LEVEL")"
}

prefix() { # prefix <case> [protection]: fresh world, S charged (s0), broken (s1), picked up (s2)
	CASE="$1"; SPAWN_PROTECTION="${2:-0}"; LEVEL="cc-$1"
	rm -rf "${RUN:?}/${LEVEL:?}" "${RUN:?}/${LEVEL:?}-mix" "${SNAPS:?}/${CASE:?}"
	echo "== $1"
	start "$1-before"
	send "setblock $S nextech:battery"; sleep 3
	cc "charge $S $E0 input_only" "charged|charge failed" | grep -q "charged $E0 INPUT_ONLY"; check "$CASE: S charged" $?
	cc "join alice" "joined" > /dev/null
	snap s0
	cc "break $S alice" "broken" > /dev/null
	snap s1
	cc "pickup alice" "picked up 1" > /dev/null
	snap s2
}
rejoin() { cc "join alice" "joined" > /dev/null; }
strand() { # strand <orphaned|dormant>: prints the listing's line about the one stranded record
	ask "nextech energy strand list $1" "battery record\(s\) with energy" | grep -oE "[0-9a-f-]{36} (ORPHANED|DORMANT) .*" | head -1
}
place_D() { cc "place $D alice" "placed" | grep -q "placed true"; check "$CASE: placed D" $?; sleep 3; }

case_R2() { # take; F older, C and E saved: energy stays in the removed source's state (S5), the item is unknown
	prefix R2; crash; assemble s1 F=s0; start R2-after; sleep 4
	rejoin; audit "reload" placed=0 issued=0 S5=1 unknown=1 items=1
	strand dormant | grep -q "DORMANT 71,000 FE charge only: no registry record"; check "$CASE: strand list: S5 without a known position is DORMANT" $?
	redeem_all; sleep 2
	audit "after placing" placed=0 S5=1
	persisted "persisted" placed=0 S5=1
}
case_R3() { # take; C older, F saved, item saved: block back empty, claim ISSUED; the item redeems once; a copy never
	prefix R3; crash; assemble s1 C=s0; start R3-after; sleep 4
	rejoin; audit "reload" placed=0 issued=$E0 items=1 S1=0
	cc "join alice" "joined" > /dev/null; cc "pickup alice" "picked" > /dev/null; cc "copy alice" "copied" > /dev/null
	cc "place $D alice" "placed" > /dev/null; sleep 3
	audit "redeemed" placed=$E0 issued=0 redeemed=1 items=1
	persisted "persisted" placed=$E0 redeemed=1 items=1
	redeem_all; sleep 2
	audit "copy placed after restart" placed=$E0 redeemed=1 items=0
}
case_R3L() { # take; C older, F saved, item not saved (E, P older): S1
	prefix R3L; crash; assemble s1 C=s0 E=s0 P=s0; start R3L-after; sleep 4
	rejoin; audit "reload" placed=0 issued=$E0 items=0 S1=1
	persisted "persisted" placed=0 S1=1
}
case_R4() { # take; E and P older, F and C saved: claim ISSUED, no item (S1)
	prefix R4; crash; assemble s1 E=s0 P=s0; start R4-after; sleep 4
	rejoin; audit "reload" placed=0 issued=$E0 items=0 S1=1
	persisted "persisted" placed=0 S1=1
}
case_R9() { # placement saved before the bind (C), P older: the block redeems, the item back in the inventory gets nothing
	prefix R9
	cc "placesave $D alice" "placed" | grep -q "placed true.*saved"; check "$CASE: placed and saved before the bind" $?
	copy_world s3pre
	crash; assemble s3pre P=s2; start R9-after; sleep 4
	rejoin; audit "reload" placed=$E0 redeemed=1 items=1
	redeem_all; sleep 2
	audit "item placed" placed=$E0 redeemed=1 items=0
	persisted "persisted" placed=$E0 redeemed=1
}
case_R10() { # destination saved, F rolled back: the bind redeems again (correct), nothing duplicated
	prefix R10; place_D; snap s3
	crash; assemble s3 F=s2; start R10-after; sleep 4
	rejoin; audit "reload" placed=$E0 issued=0 redeemed=1 items=0
	persisted "persisted" placed=$E0 redeemed=1
}
case_R11() { # F saved the redemption, destination chunk not (C, R, E, P older): S2, the item back places empty
	prefix R11; place_D; snap s3
	crash; assemble s2 F=s3; start R11-after; sleep 4
	rejoin; audit "reload" placed=0 issued=0 redeemed=1 S2=1 items=1
	strand orphaned | grep -q "ORPHANED 71,000 FE charge only"; check "$CASE: strand list: S2 is ORPHANED" $?
	redeem_all; sleep 2
	audit "item placed" placed=0 redeemed=1 S2=1 items=0
	persisted "persisted" placed=0 S2=1
}
case_R13() { # malformed claim: quarantined (S7); the item places empty; restore makes it redeemable once
	prefix R13
	local id; id=$(cc audit "audit placed" | grep -oE "cc: claim [0-9a-f-]+" | awk '{print $3}')
	cc "corrupt $id" "corrupted" | grep -q "corrupted $id true"; check "$CASE: F written with a malformed claim" $?
	crash; start R13-after; sleep 4
	rejoin; audit "reload" placed=0 issued=0 quarantine=1 unknown=1
	redeem_all; sleep 2
	audit "item placed" placed=0 quarantine=1
	ask "nextech energy claims list quarantined" "quarantined claim" | grep -q "TURBO"; check "$CASE: claims list shows the raw quarantined claim" $?
	ask "nextech energy claims restore 1 $E0 charge_only --confirm" "Restored|quarantined" | grep -q "Restored as ISSUED claim $id: 71,000 FE created"
	check "$CASE: restore recreates the claim with its id" $?
	ask "nextech energy claims give $id alice" "Gave|not ISSUED" | grep -q "Gave"; check "$CASE: give hands out the restored claim" $?
	cc "place 1011 $Y 1000 alice" "placed" | grep -q "placed true"; check "$CASE: restored item placed" $?; sleep 3
	audit "restored and redeemed" placed=$E0 issued=0 redeemed=1 quarantine=1
	persisted "persisted" placed=$E0 redeemed=1 quarantine=1
}
case_R15() { # F main file truncated after the redemption: the known-good copy (one save earlier) loads; no duplication
	prefix R15; place_D; save
	crash
	local f="${RUN:?}/${LEVEL:?}/data/nextech_device_state.dat"
	head -c 64 "$f" > "$BASE/trunc" && mv "$BASE/trunc" "$f"
	start R15-after; sleep 4
	grep -q "Recovered nextech_device_state from its last-known-good copy" "$LOG"; check "$CASE: known-good copy loaded" $?
	rejoin; audit "reload" placed=$E0 issued=0 redeemed=1
	persisted "persisted" placed=$E0 redeemed=1
}
case_R17() { # §10.4: a stranded record (S2) reclaimed by alice; then F saved with P older, and P saved with F older
	prefix R17; place_D; snap s3
	crash; assemble s2 F=s3 P=s0; start R17-strand; sleep 4; rejoin
	audit "stranded" placed=0 issued=0 S2=1 items=0
	local id; id=$(strand orphaned | cut -d' ' -f1)
	snap t0
	ask "execute as alice run nextech energy strand reclaim $id --confirm" "Reclaimed|Not reclaimed" | grep -q "Reclaimed 71,000 FE of $id"
	check "$CASE: reclaimed" $?
	audit "reclaimed" placed=0 issued=$E0 items=1
	snap t1; crash
	local base="$LEVEL"
	assemble t1 P=t0; start R17-F; sleep 4; rejoin
	audit "F saved, P older" placed=0 issued=$E0 items=0 S1=1
	local claim; claim=$(cc audit "audit placed" | grep -oE "cc: claim [0-9a-f-]+ ISSUED" | awk '{print $3}')
	ask "nextech energy strand reclaim $id --uncertain --confirm" "Reclaimed|Not reclaimed" | grep -q "already reclaimed into claim $claim"
	check "$CASE: a second reclaim is refused after the restart" $?
	ask "nextech energy claims give $claim alice" "Gave|not ISSUED" | grep -q "Gave"; check "$CASE: claims give replaces the lost item" $?
	redeem_all; sleep 2
	audit "given item placed" placed=$E0 issued=0
	persisted "F saved, P older: persisted" placed=$E0 issued=0
	crash; LEVEL="$base"
	assemble t1 F=t0; start R17-P; sleep 4; rejoin
	audit "P saved, F older" placed=0 issued=0 unknown=1 items=1
	redeem_all; sleep 2
	audit "the unknown item places empty" placed=0 issued=0
	ask "execute as alice run nextech energy strand reclaim $id --confirm" "Reclaimed|Not reclaimed" | grep -q "Reclaimed 71,000 FE of $id"
	check "$CASE: reclaimed again" $?
	cc "place 1007 $Y 1000 alice" "placed" | grep -q "placed true"; check "$CASE: its item placed" $?; sleep 3
	audit "once in the world" placed=$E0 issued=0
}
case_SP() { # spawn protection (§5.3): a non-operator's claimed placement near spawn is refused; item and claim untouched
	prefix SP 16
	send "setworldspawn $S"; sleep 1
	cc "join bob" "joined" > /dev/null; cc "op bob" "op" > /dev/null
	cc "placepacket $D alice" "placed|place failed" | grep -q "placed false stack unchanged true"; check "$CASE: refused under spawn protection, stack unchanged" $?
	audit "refused" placed=0 issued=$E0 items=1 S1=0
	cc "op alice" "op" > /dev/null
	cc "placepacket $D alice" "placed|place failed" | grep -q "placed true"; check "$CASE: the same packet places for an operator (control)" $?; sleep 3
	audit "operator placed" placed=$E0 issued=0 redeemed=1 items=0
}

mkdir -p "$BASE" "$SNAPS"
CASES=("$@"); [ ${#CASES[@]} -eq 0 ] && CASES=(R2 R3 R3L R4 R9 R10 R11 R13 R15 R17 SP)
for c in "${CASES[@]}"; do "case_$c"; [ -n "$SERVER_PID" ] && crash > /dev/null; done
echo
echo "Claims crash test: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
