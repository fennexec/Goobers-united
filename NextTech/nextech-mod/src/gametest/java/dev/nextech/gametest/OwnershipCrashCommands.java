package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.PlacementClaimNbt;
import dev.nextech.mod.device.persist.DeviceRegistrySavedData;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.device.state.OwnershipStore;
import dev.nextech.mod.persist.DataFiles;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelStorageSource;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Console commands for the process-level ownership crash harness (scripts/ownership-crash-test.sh),
 * registered only with {@code -Dnextech.ownershipcrash=true}. They let the harness decide exactly which
 * persistence boundary reaches disk before it kills the server with {@code kill -9}: region chunks
 * only (C), the registry file only (R), the device state file only (F), {@code level.dat} only. Each
 * write is the same in-place write vanilla does, done synchronously. Test-only: never in the shipped mod.
 *
 * <pre>
 * /nextechcrash place &lt;pos&gt; &lt;player name&gt;   battery placed through setPlacedBy by a real player object
 * /nextechcrash id &lt;pos&gt;                      device id, ownership, claim of the host
 * /nextechcrash save chunks|r|f|leveldat
 * /nextechcrash pid
 * /nextechcrash fail conflict|fallback        arm the store's failure hooks once
 * /nextechcrash snapshot-owner &lt;id&gt; &lt;uuid&gt;   overwrite a snapshot's owner in memory (a corrupted F)
 * /nextechcrash readback                      run the BEFORE_SAVE read-back now
 * </pre>
 */
final class OwnershipCrashCommands {
	private OwnershipCrashCommands() {
	}

	static void register() {
		if (!Boolean.getBoolean("nextech.ownershipcrash")) {
			return;
		}
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(Commands.literal("nextechcrash")
				.requires(Commands.hasPermission(2))
				.then(Commands.literal("place").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("player", StringArgumentType.word()).executes(OwnershipCrashCommands::place))))
				.then(Commands.literal("id").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(OwnershipCrashCommands::id)))
				.then(Commands.literal("save").then(Commands.argument("what", StringArgumentType.word()).executes(OwnershipCrashCommands::save)))
				.then(Commands.literal("pid").executes(ctx -> say(ctx, "pid " + ProcessHandle.current().pid())))
				.then(Commands.literal("fail").then(Commands.argument("what", StringArgumentType.word()).executes(ctx -> {
					String what = StringArgumentType.getString(ctx, "what");
					if (what.equals("conflict")) {
						OwnershipStore.failNextConflictWrite = true;
					} else {
						OwnershipStore.failNextFallback = true;
					}
					return say(ctx, "armed " + what);
				})))
				.then(Commands.literal("snapshot-owner").then(Commands.argument("id", StringArgumentType.word())
						.then(Commands.argument("owner", StringArgumentType.word()).executes(OwnershipCrashCommands::snapshotOwner))))
				.then(Commands.literal("readback").executes(ctx -> {
					manager().readBackNow();
					return say(ctx, "readback done");
				}))));
	}

	private static DeviceManager manager() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static int say(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal("crash: " + text), false);
		return 1;
	}

	private static int place(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		String name = StringArgumentType.getString(ctx, "player");
		UUID uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
		ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(uuid, name), ClientInformation.createDefault());
		BlockState state = EnergyContent.BATTERY.defaultBlockState();
		level.setBlockAndUpdate(pos, state);
		EnergyContent.BATTERY.setPlacedBy(level, pos, state, player, new ItemStack(EnergyContent.BATTERY.asItem()));
		return say(ctx, "placed by " + uuid);
	}

	private static int id(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		if (!(ctx.getSource().getLevel().getBlockEntity(pos) instanceof DeviceHostBlockEntity host)) {
			return say(ctx, "id none");
		}
		String claim = host.placementClaim().map(c -> PlacementClaimNbt.encode(c).toString()).orElse("none");
		String rec = host.deviceId().flatMap(i -> manager().registry().get(i)).map(DeviceRecord::toString).orElse("unbound");
		return say(ctx, "id " + host.deviceId().map(DeviceId::toString).orElse("none") + " record " + rec + " claim " + claim);
	}

	private static int save(CommandContext<CommandSourceStack> ctx) {
		MinecraftServer server = ctx.getSource().getServer();
		String what = StringArgumentType.getString(ctx, "what");
		try {
			switch (what) {
				case "chunks" -> {
					for (ServerLevel level : server.getAllLevels()) {
						level.getChunkSource().save(true);
					}
				}
				case "r" -> write(server, DeviceRegistrySavedData.NAME, manager().registryData().write());
				case "f" -> write(server, DeviceStateSavedData.NAME, manager().states().write());
				case "leveldat" -> {
					Field field = MinecraftServer.class.getDeclaredField("storageSource");
					field.setAccessible(true);
					LevelStorageSource.LevelStorageAccess access = (LevelStorageSource.LevelStorageAccess) field.get(server);
					access.saveDataTag(server.registryAccess(), server.getWorldData(), null);
				}
				default -> {
					return say(ctx, "unknown save target " + what);
				}
			}
		} catch (ReflectiveOperationException | java.io.IOException e) {
			return say(ctx, "save " + what + " failed: " + e);
		}
		return say(ctx, "saved " + what + " at game time " + server.overworld().getGameTime());
	}

	/** Writes a saved-data file as vanilla does: {@code {DataVersion, data}}, compressed, in place. */
	private static void write(MinecraftServer server, String name, CompoundTag data) throws java.io.IOException {
		CompoundTag file = new CompoundTag();
		file.put("data", data);
		NbtUtils.addCurrentDataVersion(file);
		Path path = DataFiles.globalDataFolder(server).resolve(name + ".dat");
		NbtIo.writeCompressed(file, path);
	}

	private static int snapshotOwner(CommandContext<CommandSourceStack> ctx) {
		DeviceId id = DeviceId.parse(StringArgumentType.getString(ctx, "id"));
		UUID owner = UUID.fromString(StringArgumentType.getString(ctx, "owner"));
		OwnershipStore store = manager().states().ownership();
		OwnershipStore.Snapshot s = store.snapshot(id).orElseThrow();
		store.putSnapshot(OwnershipStore.Snapshot.of(id, s.state(), owner, s.location(), s.placedAt(), s.origin(), s.at()));
		return say(ctx, "snapshot owner of " + id + " set to " + owner);
	}
}
