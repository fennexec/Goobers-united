package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.BatteryClaim;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.BatteryClaims;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.energy.EnergyStorageState;
import dev.nextech.mod.persist.DataFiles;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Commands of the battery-claims crash and save-order harness (scripts/claims-crash-test.sh,
 * docs/BATTERY_BANKS.md §12 C). Registered only with {@code -Dnextech.claimcrash=true}. Players are
 * connected server-side test players (an embedded channel), so their inventories are saved to and
 * loaded from {@code playerdata/} like anyone's.
 *
 * <pre>
 * /nextechclaim pid                         JVM pid (for kill -9)
 * /nextechclaim join &lt;name&gt;                connect a survival player near the test chunk (loads its saved data)
 * /nextechclaim op &lt;name&gt;                  make a joined player an operator
 * /nextechclaim charge &lt;pos&gt; &lt;fe&gt; &lt;mode&gt;   set a bound battery's charge and mode, stored as the game does
 * /nextechclaim break &lt;pos&gt; &lt;name&gt;         survival break: the drop stays on the ground
 * /nextechclaim pickup &lt;name&gt;              move every battery item entity into the player's inventory
 * /nextechclaim copy &lt;name&gt;                duplicate the first claimed battery in the inventory (creative copy)
 * /nextechclaim place &lt;pos&gt; &lt;name&gt;         place the first battery of the inventory at pos (on the block below)
 * /nextechclaim placepacket &lt;pos&gt; &lt;name&gt;   place through the server's use-item packet handler (spawn protection, reach)
 * /nextechclaim placesave &lt;pos&gt; &lt;name&gt;     place, then save everything in the same tick (before the bind)
 * /nextechclaim corrupt &lt;claim&gt;            write F to disk with that claim's mode made invalid
 * /nextechclaim audit                       cells, claims, battery states, items, E(F)
 * </pre>
 */
final class ClaimCrashCommands {
	private ClaimCrashCommands() {
	}

	static void register() {
		if (!Boolean.getBoolean("nextech.claimcrash")) {
			return;
		}
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(Commands.literal("nextechclaim")
				.requires(Commands.hasPermission(2))
				.then(Commands.literal("pid").executes(ctx -> say(ctx, "pid " + ProcessHandle.current().pid())))
				.then(Commands.literal("join").then(Commands.argument("name", StringArgumentType.word()).executes(ClaimCrashCommands::join)))
				.then(Commands.literal("op").then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
					ServerPlayer p = player(ctx);
					ctx.getSource().getServer().getPlayerList().op(new net.minecraft.server.players.NameAndId(p.getGameProfile()));
					return say(ctx, "op " + p.getName().getString());
				})))
				.then(Commands.literal("charge").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("fe", LongArgumentType.longArg(0, BatteryBlockEntity.CAPACITY))
								.then(Commands.argument("mode", StringArgumentType.word()).executes(ClaimCrashCommands::charge)))))
				.then(Commands.literal("break").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("name", StringArgumentType.word()).executes(ClaimCrashCommands::breakBlock))))
				.then(Commands.literal("pickup").then(Commands.argument("name", StringArgumentType.word()).executes(ClaimCrashCommands::pickup)))
				.then(Commands.literal("copy").then(Commands.argument("name", StringArgumentType.word()).executes(ClaimCrashCommands::copy)))
				.then(Commands.literal("place").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> place(ctx, false)))))
				.then(Commands.literal("placepacket").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("name", StringArgumentType.word()).executes(ClaimCrashCommands::placePacket))))
				.then(Commands.literal("placesave").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> place(ctx, true)))))
				.then(Commands.literal("corrupt").then(Commands.argument("claim", StringArgumentType.word()).executes(ClaimCrashCommands::corrupt)))
				.then(Commands.literal("audit").executes(ClaimCrashCommands::audit))));
	}

	private static DeviceManager manager() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static int say(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal("cc: " + text), false);
		return 1;
	}

	private static UUID uuid(String name) {
		return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
	}

	private static ServerPlayer player(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		String name = StringArgumentType.getString(ctx, "name");
		ServerPlayer p = ctx.getSource().getServer().getPlayerList().getPlayer(uuid(name));
		if (p == null) {
			throw new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(Component.literal("cc: no player " + name)).create();
		}
		return p;
	}

	private static int join(CommandContext<CommandSourceStack> ctx) {
		MinecraftServer server = ctx.getSource().getServer();
		String name = StringArgumentType.getString(ctx, "name");
		if (server.getPlayerList().getPlayer(uuid(name)) != null) {
			return say(ctx, "joined " + name + " (already)");
		}
		ServerLevel level = server.overworld();
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(uuid(name), name), false);
		ServerPlayer p = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
		// a real login loads playerdata/<uuid>.dat before placeNewPlayer; do the same
		boolean loaded = server.getPlayerList().loadPlayerData(p.nameAndId()).map(tag -> {
			p.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, server.registryAccess(), tag));
			return true;
		}).orElse(false);
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		server.getPlayerList().placeNewPlayer(connection, p, cookie);
		p.setGameMode(GameType.SURVIVAL);
		p.snapTo(1000.5, -60, 998.5, Direction.SOUTH.toYRot(), 0);
		return say(ctx, "joined " + name + " items " + batteries(p).size() + (loaded ? " (saved data loaded)" : ""));
	}

	private static int charge(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		if (!(ctx.getSource().getLevel().getBlockEntity(pos) instanceof BatteryBlockEntity battery) || battery.deviceId().isEmpty()) {
			return say(ctx, "charge failed: no bound battery");
		}
		StorageMode mode = StorageMode.valueOf(StringArgumentType.getString(ctx, "mode").toUpperCase(Locale.ROOT));
		SimpleEnergyStorage s = battery.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(SimpleEnergyStorage.class::cast).orElseThrow();
		s.restore(LongArgumentType.getLong(ctx, "fe"), 0);
		s.setMode(mode);
		manager().states().put(battery.deviceId().get(), BatteryBlockEntity.STATE, EnergyStorageState.of(s));
		return say(ctx, "charged " + s.stored() + " " + s.mode());
	}

	private static int breakBlock(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		ServerPlayer p = player(ctx);
		boolean ok = p.gameMode.destroyBlock(pos);
		return say(ctx, "broken " + ok);
	}

	private static int pickup(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerPlayer p = player(ctx);
		int n = 0;
		for (ItemEntity e : ctx.getSource().getLevel().getEntities(EntityType.ITEM, e -> e.getItem().is(EnergyContent.BATTERY.asItem()))) {
			p.getInventory().add(e.getItem().copy());
			e.discard();
			n++;
		}
		return say(ctx, "picked up " + n);
	}

	private static int copy(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerPlayer p = player(ctx);
		for (ItemStack s : batteries(p)) {
			if (s.has(EnergyContent.BATTERY_CLAIM)) {
				p.getInventory().add(s.copyWithCount(1));
				return say(ctx, "copied " + s.get(EnergyContent.BATTERY_CLAIM).claim());
			}
		}
		return say(ctx, "copy failed: no claimed battery");
	}

	private static List<ItemStack> batteries(ServerPlayer p) {
		List<ItemStack> out = new ArrayList<>();
		for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
			ItemStack s = p.getInventory().getItem(i);
			if (s.is(EnergyContent.BATTERY.asItem())) {
				out.add(s);
			}
		}
		return out;
	}

	private static int place(CommandContext<CommandSourceStack> ctx, boolean save) throws CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		ServerPlayer p = player(ctx);
		int slot = -1;
		for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
			if (p.getInventory().getItem(i).is(EnergyContent.BATTERY.asItem())) {
				slot = i;
				break;
			}
		}
		if (slot < 0) {
			return say(ctx, "place failed: no battery item");
		}
		ItemStack stack = p.getInventory().removeItemNoUpdate(slot);
		p.setItemInHand(InteractionHand.MAIN_HAND, stack);
		String claim = stack.has(EnergyContent.BATTERY_CLAIM) ? stack.get(EnergyContent.BATTERY_CLAIM).claim().toString() : "none";
		BlockPos below = pos.below();
		boolean ok = p.gameMode.useItemOn(p, ctx.getSource().getLevel(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(below).add(0, 0.5, 0), Direction.UP, below, false)).consumesAction();
		ItemStack rest = p.getMainHandItem();
		p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		if (!rest.isEmpty()) {
			p.getInventory().add(rest); // a refused placement keeps the item
		}
		if (save) {
			ctx.getSource().getServer().saveEverything(false, true, true); // same tick: the new cell has not bound yet
		}
		return say(ctx, "placed " + ok + " claim " + claim + (save ? " saved" : ""));
	}

	/**
	 * Places the first battery of the inventory as a client's click does: through
	 * {@code ServerGamePacketListenerImpl.handleUseItemOn}, which applies the checks a direct
	 * {@code useItemOn} skips (spawn protection, reach). The test player is marked loaded and its login
	 * teleport accepted, as a real client would have done.
	 */
	private static int placePacket(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		ServerPlayer p = player(ctx);
		int slot = -1;
		for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
			if (p.getInventory().getItem(i).is(EnergyContent.BATTERY.asItem())) {
				slot = i;
				break;
			}
		}
		if (slot < 0) {
			return say(ctx, "place failed: no battery item");
		}
		ItemStack stack = p.getInventory().removeItemNoUpdate(slot);
		ItemStack before = stack.copy();
		p.setItemInHand(InteractionHand.MAIN_HAND, stack);
		p.setClientLoaded(true);
		try {
			java.lang.reflect.Field f = net.minecraft.server.network.ServerGamePacketListenerImpl.class.getDeclaredField("awaitingPositionFromClient");
			f.setAccessible(true);
			f.set(p.connection, null);
		} catch (ReflectiveOperationException e) {
			return say(ctx, "place failed: " + e);
		}
		BlockPos below = pos.below();
		p.connection.handleUseItemOn(new net.minecraft.network.protocol.game.ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(below).add(0, 0.5, 0), Direction.UP, below, false), 0));
		boolean placed = ctx.getSource().getLevel().getBlockState(pos).is(EnergyContent.BATTERY);
		ItemStack rest = p.getMainHandItem();
		boolean unchanged = ItemStack.matches(before, rest);
		p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		if (!rest.isEmpty()) {
			p.getInventory().add(rest);
		}
		return say(ctx, "placed " + placed + " stack unchanged " + unchanged);
	}

	private static int corrupt(CommandContext<CommandSourceStack> ctx) {
		String target = StringArgumentType.getString(ctx, "claim");
		CompoundTag data = manager().states().write();
		ListTag claims = data.getListOrEmpty("claims");
		boolean found = false;
		for (int i = 0; i < claims.size(); i++) {
			CompoundTag c = claims.getCompoundOrEmpty(i);
			if (c.getStringOr("id", "").equals(target)) {
				c.putString("mode", "TURBO");
				claims.set(i, c);
				found = true;
			}
		}
		data.put("claims", claims);
		CompoundTag file = new CompoundTag();
		file.put("data", data);
		NbtUtils.addCurrentDataVersion(file);
		Path path = DataFiles.globalDataFolder(ctx.getSource().getServer()).resolve(DeviceStateSavedData.NAME + ".dat");
		try {
			NbtIo.writeCompressed(file, path);
		} catch (java.io.IOException e) {
			return say(ctx, "corrupt failed: " + e);
		}
		return say(ctx, "corrupted " + target + " " + found);
	}

	private static int audit(CommandContext<CommandSourceStack> ctx) {
		MinecraftServer server = ctx.getSource().getServer();
		ServerLevel level = server.overworld();
		BatteryClaims claims = manager().states().claims();
		long placed = 0;
		Set<DeviceId> liveCells = new HashSet<>();
		List<BlockEntity> found = new ArrayList<>();
		for (int x : new int[] {1000, 1016}) { // the two chunks the harness uses (x 992..1023, z 992..1007)
			found.addAll(level.getChunkAt(new BlockPos(x, -60, 1000)).getBlockEntities().values());
		}
		for (BlockEntity be : found) {
			if (be instanceof BatteryBlockEntity b) {
				long stored = b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(s -> s.stored()).orElse(-1L);
				String mode = b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(s -> ((SimpleEnergyStorage) s).mode().name()).orElse("-");
				b.deviceId().ifPresent(liveCells::add);
				placed += Math.max(0, stored);
				say(ctx, "cell " + b.getBlockPos().toShortString().replace(" ", "") + " " + b.deviceId().map(DeviceId::toString).orElse("unbound")
						+ " " + stored + " " + mode + " ref " + b.claimRef().map(UUID::toString).orElse("none"));
			}
		}
		long issued = 0;
		for (BatteryClaims.Claim c : claims.all()) {
			if (c.state() == BatteryClaims.State.ISSUED) {
				issued += c.stored();
			}
			say(ctx, "claim " + c.id() + " " + c.state() + " " + c.stored() + " " + c.mode() + " by "
					+ (c.redeemedBy() == null ? "none" : c.redeemedBy() + " destlive " + liveCells.contains(c.redeemedBy())));
		}
		long states = 0;
		for (Tag t : manager().states().write().getListOrEmpty("states")) {
			CompoundTag e = t.asCompound().orElseThrow();
			if (!e.getStringOr("type", "").equals("nextech:battery")) {
				continue;
			}
			DeviceId id = DeviceId.parse(e.getStringOr("id", ""));
			long stored = manager().states().get(id, BatteryBlockEntity.STATE).stored();
			states += stored;
			say(ctx, "state " + id + " " + stored + " recorded " + manager().find(id).isPresent() + " live " + liveCells.contains(id));
		}
		int items = 0;
		List<String> where = new ArrayList<>();
		for (ItemEntity e : level.getEntities(EntityType.ITEM, e -> e.getItem().is(EnergyContent.BATTERY.asItem()))) {
			where.add("ground " + claimOf(e.getItem(), claims));
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			for (ItemStack s : batteries(p)) {
				for (int i = 0; i < s.getCount(); i++) {
					where.add(p.getName().getString() + " " + claimOf(s, claims));
				}
			}
		}
		for (String w : where) {
			say(ctx, "item " + w);
			items++;
		}
		say(ctx, "quarantine " + claims.quarantineSize());
		return say(ctx, "audit placed " + placed + " states " + states + " issued " + issued + " EF " + (states + issued) + " items " + items);
	}

	private static String claimOf(ItemStack s, BatteryClaims claims) {
		BatteryClaim c = s.get(EnergyContent.BATTERY_CLAIM);
		if (c == null) {
			return "plain";
		}
		return c.claim() + " " + claims.get(c.claim()).map(r -> r.state().name()).orElse("UNKNOWN");
	}
}
