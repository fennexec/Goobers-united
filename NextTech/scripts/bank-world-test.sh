#!/usr/bin/env bash
# NexTech battery banks, world-level acceptance (docs/BATTERY_BANKS.md §12 E1, E5; phase 4).
#
# Real dedicated servers (gametest source set, -Dnextech.claimcrash=true, /nextechbank commands that never
# load a chunk), fresh worlds, no players.
#
# E1  A bank of 8 cells across the border of chunks 64 and 65 (x 1036..1043). Chunk 62 is force-loaded all
#     the time, chunk 65 only at first. Removing chunk 65's ticket drops it below FULL (level 34, vanilla
#     ticket propagation), so its 4 cells go dormant: the 4 loaded cells must work as a PARTIAL bank of 4,
#     the dormant cells keep their records and charge, and no chunk is loaded meanwhile. Re-adding the
#     ticket: one COMPLETE bank of 8 with the same total. Then every ticket goes: the chunks really unload
#     (CHUNK_UNLOAD events), every cell is dormant with its charge, nothing loads while they are away; the
#     tickets come back: one COMPLETE bank of 8 again.
# E5  A world built by NexTech 0.1.0-alpha.1 (git archive of the tag, built in the run directory, with a
#     scratch-only /legacy command that places batteries as named players): owned groups of alice and bob,
#     two ownerless cells, a 70-cell group of alice and a lone cell. Loaded by this build: every cell keeps
#     its charge; legacy owners stay owners (alice's 3 and bob's 2 are separate banks), ownerless legacy
#     cells are OWNERSHIP_UNKNOWN and single, the 70-cell group is OVERSIZED with every cell single, the
#     lone cell single. The same after a save and a restart.
#
# Usage: NEXTECH_GRADLE_FLAGS=--offline scripts/bank-world-test.sh [E1] [E5]
# Exit code 0 = every check passed. Logs and worlds: nextech-mod/run/bank-world/
set -u -o pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="$ROOT/nextech-mod/run/bank-world"
RUN="$ROOT/nextech-mod/run/claim-crash/server" # the runClaimCrashServer run directory
LEGACY="$BASE/legacy-src"
FIFO="$BASE/console.fifo"
Y=-60
PASS=0; FAIL=0; SERVER_PID=""; JVM_PID=""; LOG=""; MARKFILE="$BASE/.mark"; LEVEL=""; PROPS_DIR="$RUN"
GRADLE_DIR="$ROOT"; TASK=":nextech-mod:runClaimCrashServer"

check() { if [ "$2" -eq 0 ]; then echo "  PASS  $1"; PASS=$((PASS + 1)); else echo "  FAIL  $1"; FAIL=$((FAIL + 1)); fi; }
send() { echo "$1" >&3; }
wait_for_log() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	grep -qE "$1" "$LOG" 2>/dev/null && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
after_marker() { awk -v m="$(cat "$MARKFILE")" 'found{print} index($0, m){found=1}' "$LOG"; }
wait_for() { local deadline=$((SECONDS + $2)); while [ $SECONDS -lt $deadline ]; do
	after_marker | grep -qE "$1" && return 0; kill -0 "$SERVER_PID" 2>/dev/null || return 1; sleep 0.5; done; return 1; }
mark() { local m="BW_MARK_$(date +%s%N)_$RANDOM"; echo "$m" > "$MARKFILE"; send "say $m"; wait_for_log "$m" 30 >/dev/null; }
ask() { mark; send "$1"; wait_for "$2" 30 >/dev/null; after_marker; }
nb() { ask "nextechbank $1" "nb: " | grep -oE "nb: .*" | tail -1; }

properties() {
	mkdir -p "$PROPS_DIR"; echo "eula=true" > "$PROPS_DIR/eula.txt"; echo "[]" > "$PROPS_DIR/ops.json"
	cat > "$PROPS_DIR/server.properties" <<PROPS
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
	LOG="$BASE/$1.log"; : > "$MARKFILE"; properties
	rm -f "$FIFO"; mkfifo "$FIFO"
	(cd "$GRADLE_DIR" && exec ./gradlew --console=plain -q ${NEXTECH_GRADLE_FLAGS:-} "$TASK" < "$FIFO" > "$LOG" 2>&1) &
	SERVER_PID=$!
	exec 3>"$FIFO"
	if ! wait_for_log 'Done \(' 900; then echo "Server did not start (see $LOG)"; tail -30 "$LOG"; exit 2; fi
	sleep 1; mark
}
stop() { # a clean stop: the server saves everything
	send "stop"
	local deadline=$((SECONDS + 180))
	while kill -0 "$SERVER_PID" 2>/dev/null && [ $SECONDS -lt $deadline ]; do sleep 0.5; done
	exec 3>&-; kill -0 "$SERVER_PID" 2>/dev/null && kill "$SERVER_PID"; wait "$SERVER_PID" 2>/dev/null; SERVER_PID=""; rm -f "$FIFO"
}
trap 'exec 3>&- 2>/dev/null; [ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null; rm -f "$FIFO" "$MARKFILE"' EXIT
field() { echo "$1" | grep -oE "$2 [^ ]+" | head -1 | awk '{print $2}'; } # field <line> <key>: the word after the key
until_nb() { # until_nb <command> <regex> <seconds>
	local deadline=$((SECONDS + $3)) out
	while [ $SECONDS -lt $deadline ]; do out=$(nb "$1"); echo "$out" | grep -qE "$2" && return 0; sleep 1; done
	echo "      (last: $out)"; return 1
}
uuid_of() { python3 -I -c "import hashlib,uuid,sys; h=bytearray(hashlib.md5(('OfflinePlayer:'+sys.argv[1]).encode()).digest()); h[6]=h[6]&0x0f|0x30; h[8]=h[8]&0x3f|0x80; print(uuid.UUID(bytes=bytes(h)))" "$1"; }

case_E1() {
	echo "== E1: real chunk unload and reload"
	LEVEL="bw-e1"; rm -rf "${RUN:?}/${LEVEL:?}"
	start E1
	send "forceload add 992 1000"; send "forceload add 1040 1000"; sleep 3
	local ids=() i x
	for i in 0 1 2 3 4 5 6 7; do send "setblock $((1036 + i)) $Y 1000 nextech:battery"; done
	sleep 4
	for i in 0 1 2 3 4 5 6 7; do ask "nextechclaim charge $((1036 + i)) $Y 1000 $(( (i + 1) * 1000 )) both" "cc: charged" > /dev/null; done
	sleep 2
	local c; c=$(nb "cell 1036 $Y 1000"); echo "      $c"
	echo "$c" | grep -q "status COMPLETE bank 8 36000 COMPLETE"; check "E1: one COMPLETE bank of 8 cells across chunks 64|65, 36,000 FE" $?
	for x in 1040 1041 1042 1043; do ids+=("$(field "$(nb "cell $x $Y 1000")" id)"); done
	local l0; l0=$(nb loads); echo "      $l0"
	send "forceload remove 1040 1000"
	until_nb "chunk 65 62" "full false" 60; check "E1: chunk 65 left FULL after its ticket went" $?
	sleep 3
	c=$(nb "cell 1036 $Y 1000"); echo "      $c"
	echo "$c" | grep -q "status PARTIAL bank 4 10000 PARTIAL"; check "E1: the 4 loaded cells work as a PARTIAL bank of 4 (10,000 FE)" $?
	local ok=0 r; i=0
	for id in "${ids[@]}"; do r=$(nb "record $id"); echo "      $r"
		echo "$r" | grep -q "DORMANT stored $(( (i + 5) * 1000 ))" || ok=1; i=$((i + 1)); done
	check "E1: the 4 cells in chunk 65 are DORMANT with their charge in F" $ok
	sleep 5
	local l1; l1=$(nb loads)
	[ "$(field "$l1" loads)" = "$(field "$l0" loads)" ]; check "E1: no chunk loaded while partial ($l0 -> $l1)" $?
	nb "chunk 65 62" | grep -q "full false"; check "E1: chunk 65 still not FULL after the group queries" $?
	send "forceload add 1040 1000"
	until_nb "cell 1036 $Y 1000" "status COMPLETE bank 8 36000 COMPLETE" 60; check "E1: reloaded: one COMPLETE bank of 8 with the same 36,000 FE" $?
	echo "      after reload: $(nb loads)"
	# every ticket gone: a real unload
	local u0; u0=$(nb loads)
	send "forceload remove all"
	until_nb "chunk 64 62" "full false" 120; check "E1: chunk 64 unloaded without tickets" $?
	until_nb "loads" "unloads ($(( $(field "$u0" unloads) + 1 ))|[0-9]{2,})" 120
	local u1; u1=$(nb loads); echo "      $u1"
	[ "$(field "$u1" unloads)" -gt "$(field "$u0" unloads)" ]; check "E1: CHUNK_UNLOAD events fired (real unload)" $?
	sleep 5
	local u2; u2=$(nb loads)
	[ "$(field "$u2" loads)" = "$(field "$u1" loads)" ]; check "E1: no chunk loaded while the bank was unloaded ($u1 -> $u2)" $?
	send "forceload add 992 1000"; send "forceload add 1040 1000"
	until_nb "cell 1036 $Y 1000" "status COMPLETE bank 8 36000 COMPLETE" 90; check "E1: back after a full unload: COMPLETE bank of 8, 36,000 FE" $?
	ask "nextech energy verify" "OK|problem|invariant" | grep -oE "\[Server thread/INFO\].*" | tail -2 | sed 's/^/      /'
	stop
}

legacy_build() { # the 0.1.0-alpha.1 sources with a scratch-only /legacy command (never in the repository)
	rm -rf "${LEGACY:?}"; mkdir -p "$LEGACY"
	git -C "$ROOT" archive v0.1.0-alpha.1 | tar -x -C "$LEGACY"
	cat > "$LEGACY/nextech-mod/src/gametest/java/dev/nextech/gametest/LegacyWorldCommands.java" <<'JAVA'
package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Scratch-only: builds a legacy world for scripts/bank-world-test.sh E5. */
final class LegacyWorldCommands {
	static void register() {
		CommandRegistrationCallback.EVENT.register((d, r, e) -> d.register(Commands.literal("legacy").requires(Commands.hasPermission(2))
				.then(Commands.literal("place").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("name", StringArgumentType.word()).executes(LegacyWorldCommands::place))))
				.then(Commands.literal("charge").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("fe", LongArgumentType.longArg(0)).executes(LegacyWorldCommands::charge))))));
	}

	private static int say(CommandContext<CommandSourceStack> ctx, String s) {
		ctx.getSource().sendSuccess(() -> Component.literal("lg: " + s), false);
		return 1;
	}

	private static int place(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		String name = StringArgumentType.getString(ctx, "name");
		UUID uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
		ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(uuid, name), ClientInformation.createDefault());
		BlockState state = EnergyContent.BATTERY.defaultBlockState();
		level.setBlockAndUpdate(pos, state);
		EnergyContent.BATTERY.setPlacedBy(level, pos, state, player, new ItemStack(EnergyContent.BATTERY.asItem()));
		return say(ctx, "placed by " + uuid);
	}

	private static int charge(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		if (!(ctx.getSource().getLevel().getBlockEntity(pos) instanceof DeviceHostBlockEntity h)) {
			return say(ctx, "charge failed");
		}
		return h.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(s -> {
			((SimpleEnergyStorage) s).restore(LongArgumentType.getLong(ctx, "fe"), 0);
			return say(ctx, "charged " + s.stored());
		}).orElseGet(() -> say(ctx, "charge failed: unbound"));
	}
}
JAVA
	python3 -I - "$LEGACY/nextech-mod/src/gametest/java/dev/nextech/gametest/TestNetworkContent.java" <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
a = "FabricBlockEntityTypeBuilder.create(TestEndpointBlockEntity::new, TEST_ENDPOINT).build());\n\t}"
assert s.count(a) == 1
open(p, "w").write(s.replace(a, a[:-2] + "\n\t\tLegacyWorldCommands.register();\n\t}"))
PY
}

case_E5() {
	echo "== E5: a world built by NexTech 0.1.0-alpha.1"
	legacy_build
	local alice bob; alice=$(uuid_of alice); bob=$(uuid_of bob)
	# 1. build the world with the legacy server
	GRADLE_DIR="$LEGACY"; TASK=":nextech-mod:runMpServer"; PROPS_DIR="$LEGACY/nextech-mod/run/mp-server"
	LEVEL="legacy-e5"; rm -rf "${PROPS_DIR:?}/${LEVEL:?}"
	start E5-legacy
	send "forceload add 992 992 1023 1023"; sleep 3
	local x z
	for x in 1000 1001 1002; do send "legacy place $x $Y 1000 alice"; done           # A: alice, 3
	for x in 1003 1004; do send "legacy place $x $Y 1000 bob"; done                  # B: bob, 2 (touching A)
	for x in 1000 1001; do send "setblock $x $Y 1002 nextech:battery"; done          # C: ownerless, 2
	send "legacy place 1010 $Y 1000 alice"                                             # E: alice, lone
	for x in $(seq 1000 1006); do for z in $(seq 1004 1013); do send "legacy place $x $Y $z alice"; done; done # D: 70
	sleep 5
	ask "legacy charge 1000 $Y 1000 10000" "lg: charged" > /dev/null; ask "legacy charge 1001 $Y 1000 20000" "lg: charged" > /dev/null
	ask "legacy charge 1002 $Y 1000 30000" "lg: charged" > /dev/null
	ask "legacy charge 1003 $Y 1000 7000" "lg: charged" > /dev/null; ask "legacy charge 1004 $Y 1000 8000" "lg: charged" > /dev/null
	ask "legacy charge 1000 $Y 1002 5000" "lg: charged" > /dev/null; ask "legacy charge 1001 $Y 1002 6000" "lg: charged" > /dev/null
	ask "legacy charge 1010 $Y 1000 42000" "lg: charged" | grep -q "lg: charged 42000"
	check "E5: the 0.1.0-alpha.1 server (with the scratch /legacy command) built the world" $?
	for x in $(seq 1000 1006); do for z in $(seq 1004 1013); do send "legacy charge $x $Y $z 1000"; done; done
	sleep 3
	stop
	# 2. load it with this build
	GRADLE_DIR="$ROOT"; TASK=":nextech-mod:runClaimCrashServer"; PROPS_DIR="$RUN"
	rm -rf "${RUN:?}/${LEVEL:?}"; mkdir -p "$RUN"; cp -a "$LEGACY/nextech-mod/run/mp-server/$LEVEL" "$RUN/$LEVEL"; rm -f "$RUN/$LEVEL/session.lock"
	local round
	for round in "first load" "after a restart"; do
		start "E5-$(echo "$round" | tr ' ' '-')"; sleep 5
		local c
		for x in 1000 1001 1002; do c=$(nb "cell $x $Y 1000"); echo "      $c"
			echo "$c" | grep -q "own KNOWN_OWNER $alice stored $(( (x - 999) * 10000 )) .*status COMPLETE bank 3 60000 COMPLETE"
			check "E5 $round: alice's cell $x keeps $(( (x - 999) * 10000 )) FE and her owner, in her bank of 3 (60,000)" $?; done
		for x in 1003 1004; do c=$(nb "cell $x $Y 1000"); echo "      $c"
			echo "$c" | grep -q "own KNOWN_OWNER $bob stored $(( (x - 996) * 1000 )) .*status COMPLETE bank 2 15000 COMPLETE"
			check "E5 $round: bob's cell $x keeps its charge, in his own bank of 2 (15,000), not alice's" $?; done
		for x in 1000 1001; do c=$(nb "cell $x $Y 1002"); echo "      $c"
			echo "$c" | grep -q "own OWNERSHIP_UNKNOWN - stored $(( (x - 995) * 1000 )) .*status OWNERSHIP_UNKNOWN bank 0 0 -"
			check "E5 $round: ownerless legacy cell $x is OWNERSHIP_UNKNOWN and single, charge kept" $?; done
		c=$(nb "cell 1010 $Y 1000"); echo "      $c"
		echo "$c" | grep -q "own KNOWN_OWNER $alice stored 42000 .*status SINGLE bank 0 0 -"; check "E5 $round: the lone cell is single with 42,000 FE" $?
		c=$(nb "region 1000 1004 1006 1013 $Y"); echo "      $c"
		echo "$c" | grep -q "region cells 70 stored 70000 {OVERSIZED=70}"; check "E5 $round: the 70-cell group: every cell OVERSIZED (single), 70,000 FE kept" $?
		stop
	done
}

mkdir -p "$BASE"
CASES=("$@"); [ ${#CASES[@]} -eq 0 ] && CASES=(E1 E5)
for c in "${CASES[@]}"; do "case_$c"; done
echo
echo "Bank world test: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
