package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import dev.nextech.core.network.cable.CableChunkData;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.network.cable.CableWorld;
import dev.nextech.mod.cable.CableTypes;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.cable.CableTestAccess;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.CableLayerSetting;
import dev.nextech.mod.network.NetworkWorld;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The cable tool (H2, docs/NETWORK_SYSTEM.md §17.13), driven through the server's real interaction
 * pipeline ({@code ServerPlayerGameMode.useItemOn} / {@code useItem}, so Fabric's use-block hook, the
 * block's own use and the item's own use all run in their real order), with a test player that
 * records its action-bar messages. The old network cable item is checked alongside, unchanged.
 */
public final class CableToolGameTests {
	private static final BlockPos STONE = new BlockPos(2, 1, 2);
	private static final BlockPos LEVER = new BlockPos(2, 2, 2);

	/** A server player with a dummy connection that records what it is told. */
	private static final class Tester extends ServerPlayer {
		final List<String> messages = new ArrayList<>();

		Tester(GameTestHelper helper, CommonListenerCookie cookie) {
			super(helper.getLevel().getServer(), helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		}

		@Override
		public void displayClientMessage(Component component, boolean actionBar) {
			messages.add(component.getString());
			super.displayClientMessage(component, actionBar);
		}

		String last() {
			return messages.isEmpty() ? "" : messages.get(messages.size() - 1);
		}
	}

	private static Tester tester(GameTestHelper helper, GameType mode) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "cable-tool-test"), false);
		Tester player = new Tester(helper, cookie);
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(mode);
		player.getInventory().clearContent();
		aimAtNothing(helper, player);
		return player;
	}

	private static void leave(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	private static CableService cables(GameTestHelper helper) {
		return NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static CablePos cell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		return new CablePos(p.getX(), p.getY(), p.getZ());
	}

	private static int network(GameTestHelper helper, BlockPos relative) {
		return cables(helper).world().cellAt(cell(helper, relative));
	}

	private static ItemStack tool(String layer) {
		ItemStack stack = new ItemStack(NexTechContent.CABLE_TOOL);
		if (layer != null) {
			stack.set(NexTechContent.CABLE_LAYER, layer);
		}
		return stack;
	}

	private static InteractionResult useOn(GameTestHelper helper, ServerPlayer player, BlockPos relative, Direction face, InteractionHand hand) {
		BlockPos abs = helper.absolutePos(relative);
		Vec3 at = Vec3.atCenterOf(abs).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
		return player.gameMode.useItemOn(player, helper.getLevel(), player.getItemInHand(hand), hand, new BlockHitResult(at, face, abs, false));
	}

	private static InteractionResult useAir(GameTestHelper helper, ServerPlayer player, InteractionHand hand) {
		return player.gameMode.useItem(player, helper.getLevel(), player.getItemInHand(hand), hand);
	}

	/** Puts the player's eye at a point (relative to the test) looking at another. */
	private static void aim(GameTestHelper helper, ServerPlayer player, Vec3 eyeRelative, Vec3 targetRelative) {
		Vec3 origin = Vec3.atLowerCornerOf(helper.absolutePos(BlockPos.ZERO));
		Vec3 eye = origin.add(eyeRelative);
		Vec3 d = targetRelative.subtract(eyeRelative).normalize();
		float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
		float pitch = (float) Math.toDegrees(-Math.asin(d.y));
		player.snapTo(eye.x, eye.y - player.getEyeHeight(), eye.z, yaw, pitch);
		player.setYHeadRot(yaw);
	}

	/** Looks along a line of air inside the test area, where no cable lies. */
	private static void aimAtNothing(GameTestHelper helper, ServerPlayer player) {
		aim(helper, player, new Vec3(1.5, 5.5, 0.5), new Vec3(1.5, 5.5, 7.5));
	}

	private static Vec3 center(BlockPos relative) {
		return Vec3.atCenterOf(relative);
	}

	private static boolean success(InteractionResult r) {
		return r instanceof InteractionResult.Success;
	}

	private static boolean fail(InteractionResult r) {
		return r instanceof InteractionResult.Fail;
	}

	private static int cablesHeld(ServerPlayer player) {
		return player.getInventory().countItem(NexTechContent.NETWORK_CABLE);
	}

	private static BlockState floorLever() {
		return Blocks.LEVER.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR);
	}

	private static void clear(GameTestHelper helper, BlockPos... positions) {
		for (BlockPos p : positions) {
			if (network(helper, p) >= 0) {
				cables(helper).remove(cell(helper, p));
			}
		}
	}

	// ------------------------------------------------------------------ use on blocks

	/** Use on a block lays the cell before the block's own use: a lever is not pulled, a chest not opened. */
	@GameTest(maxTicks = 40)
	public void toolLaysAndRemovesBeforeTheBlocksOwnUse(GameTestHelper helper) {
		BlockPos chest = new BlockPos(4, 1, 2);
		helper.setBlock(STONE, Blocks.STONE);
		helper.setBlock(LEVER, floorLever());
		helper.setBlock(chest, Blocks.CHEST);
		helper.startSequence().thenExecute(() -> {
			Tester p = tester(helper, GameType.SURVIVAL);
			try {
				p.setItemInHand(InteractionHand.MAIN_HAND, tool(null));
				p.getInventory().setItem(5, new ItemStack(NexTechContent.NETWORK_CABLE, 4));
				InteractionResult r = useOn(helper, p, LEVER, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, success(r), "laid: " + r + " " + p.last());
				check(helper, p.last().startsWith("Cable placed"), "feedback: " + p.last());
				check(helper, !helper.getBlockState(LEVER).getValue(LeverBlock.POWERED), "the lever was not pulled");
				check(helper, network(helper, LEVER) >= 0, "the cell is inside the lever block");
				check(helper, cablesHeld(p) == 3, "one cable used: " + cablesHeld(p));
				r = useOn(helper, p, chest, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, success(r) && network(helper, chest) >= 0, "laid inside the chest: " + p.last());
				check(helper, p.containerMenu == p.inventoryMenu, "the chest did not open");
				p.setShiftKeyDown(true);
				r = useOn(helper, p, LEVER, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, success(r) && p.last().equals("Cable removed"), "removed: " + p.last());
				check(helper, network(helper, LEVER) == CableWorld.NO_CELL, "the cell is gone");
				check(helper, !helper.getBlockState(LEVER).getValue(LeverBlock.POWERED), "the lever was not pulled by sneak-use either");
				r = useOn(helper, p, chest, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, success(r) && network(helper, chest) == CableWorld.NO_CELL, "removed from the chest");
				check(helper, cablesHeld(p) == 4, "both cables given back: " + cablesHeld(p));
				r = useOn(helper, p, chest, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, fail(r) && p.last().equals("No network cable here"), "nothing left: a failure, not a pass: " + r + " " + p.last());
				check(helper, p.getMainHandItem().get(NexTechContent.CABLE_LAYER) == null, "a miss on a block never changes the layer");
				p.setShiftKeyDown(false);
				p.getInventory().setItem(5, ItemStack.EMPTY);
				r = useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, fail(r) && p.last().equals("You need a network cable in your inventory"), "no supply in survival: " + p.last());
				check(helper, network(helper, STONE) == CableWorld.NO_CELL, "nothing laid without a cable");
			} finally {
				leave(helper, p);
				clear(helper, LEVER, chest, STONE);
			}
		}).thenSucceed();
	}

	/** Sneak-use on a device removes the cell beside it (the clicked face), like placement puts it there. */
	@GameTest(maxTicks = 40)
	public void toolWorksBesideADevice(GameTestHelper helper) {
		BlockPos device = new BlockPos(2, 1, 2);
		BlockPos beside = new BlockPos(3, 1, 2);
		helper.setBlock(device, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence().thenExecute(() -> {
			Tester p = tester(helper, GameType.SURVIVAL);
			try {
				p.setItemInHand(InteractionHand.MAIN_HAND, tool("network"));
				p.getInventory().setItem(5, new ItemStack(NexTechContent.NETWORK_CABLE, 2));
				check(helper, success(useOn(helper, p, device, Direction.EAST, InteractionHand.MAIN_HAND)), "laid: " + p.last());
				check(helper, network(helper, beside) >= 0 && network(helper, device) == CableWorld.NO_CELL, "beside the device, not in it");
				p.setShiftKeyDown(true);
				check(helper, success(useOn(helper, p, device, Direction.EAST, InteractionHand.MAIN_HAND)), "removed: " + p.last());
				check(helper, network(helper, beside) == CableWorld.NO_CELL && cablesHeld(p) == 2, "removed beside the device, cable back");
			} finally {
				leave(helper, p);
				clear(helper, beside);
			}
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ hands

	/** From the off hand the tool does nothing: the main hand's own use (here an empty hand pulling a lever) is untouched. */
	@GameTest(maxTicks = 40)
	public void toolDoesNothingFromTheOffhand(GameTestHelper helper) {
		helper.setBlock(STONE, Blocks.STONE);
		helper.setBlock(LEVER, floorLever());
		helper.startSequence().thenExecute(() -> {
			Tester p = tester(helper, GameType.SURVIVAL);
			try {
				p.setItemInHand(InteractionHand.OFF_HAND, tool(null));
				p.getInventory().setItem(5, new ItemStack(NexTechContent.NETWORK_CABLE, 2));
				useOn(helper, p, LEVER, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, helper.getBlockState(LEVER).getValue(LeverBlock.POWERED), "the empty main hand pulled the lever as usual");
				InteractionResult r = useOn(helper, p, LEVER, Direction.UP, InteractionHand.OFF_HAND);
				check(helper, !success(r), "the off-hand tool did not act on the lever: " + r);
				r = useOn(helper, p, STONE, Direction.UP, InteractionHand.OFF_HAND);
				check(helper, !success(r), "nor on stone: " + r);
				p.setShiftKeyDown(true);
				r = useAir(helper, p, InteractionHand.OFF_HAND);
				check(helper, r == InteractionResult.PASS, "nor in air: " + r);
				check(helper, network(helper, LEVER) == CableWorld.NO_CELL && network(helper, STONE) == CableWorld.NO_CELL, "no cell");
				check(helper, helper.getBlockState(LEVER).getValue(LeverBlock.POWERED), "the lever stays as the main hand left it");
				check(helper, p.messages.isEmpty() && cablesHeld(p) == 2, "no tool feedback, nothing used: " + p.messages);
				check(helper, p.getOffhandItem().get(NexTechContent.CABLE_LAYER) == null, "no layer change");
			} finally {
				leave(helper, p);
			}
		}).thenSucceed();
	}

	/**
	 * With the tool in the main hand, the off-hand item is never used: an off-hand use (which the
	 * client does not send after the tool's result, but a modified client could) fails outright, and
	 * every main-hand outcome is a success or a failure, never a pass that would let the client try
	 * the off hand or fall through to using in air.
	 */
	@GameTest(maxTicks = 40)
	public void offhandCableIsNeverUsedBehindTheTool(GameTestHelper helper) {
		BlockPos other = new BlockPos(4, 1, 2);
		helper.setBlock(STONE, Blocks.STONE);
		helper.setBlock(other, Blocks.STONE);
		helper.startSequence().thenExecute(() -> {
			Tester p = tester(helper, GameType.SURVIVAL);
			try {
				p.setItemInHand(InteractionHand.MAIN_HAND, tool(null));
				p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(NexTechContent.NETWORK_CABLE, 3));
				InteractionResult r = useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, success(r) && network(helper, STONE) >= 0, "the tool laid one cell: " + p.last());
				check(helper, p.getOffhandItem().getCount() == 2, "using up the off-hand cable as supply");
				r = useOn(helper, p, other, Direction.UP, InteractionHand.OFF_HAND);
				check(helper, fail(r), "an off-hand use on a block fails: " + r);
				r = useAir(helper, p, InteractionHand.OFF_HAND);
				check(helper, fail(r), "an off-hand use in air fails: " + r);
				check(helper, network(helper, other) == CableWorld.NO_CELL && p.getOffhandItem().getCount() == 2, "the off-hand cable placed nothing");
				p.setShiftKeyDown(true);
				check(helper, fail(useOn(helper, p, other, Direction.UP, InteractionHand.MAIN_HAND)), "a miss is a failure");
				p.setShiftKeyDown(false);
				p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(EnergyContent.COPPER_CABLE.asItem(), 4));
				p.getInventory().setItem(5, new ItemStack(NexTechContent.NETWORK_CABLE, 2));
				r = useOn(helper, p, other, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, success(r) && HiddenCables.cell(helper, other) != null, "the off-hand copper cable selects its layer: " + p.last());
				check(helper, network(helper, other) == CableWorld.NO_CELL && p.getOffhandItem().getCount() == 3, "one copper cable used, no network cable");
				HiddenCables.cut(helper, other);
				check(helper, helper.getBlockState(other.above()).isAir(), "no block placed above either");
				r = useAir(helper, p, InteractionHand.MAIN_HAND);
				check(helper, success(r) && p.last().startsWith("Cable tool: energy copper layer (by the off-hand cable)"), "plain use in air reports: " + p.last());
			} finally {
				leave(helper, p);
				clear(helper, STONE);
			}
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ in air

	/**
	 * Sneak-use in air: removes the selected layer's cell the ray meets; reports a cell of another
	 * layer without touching it; stops at a block; selects the next layer when it meets nothing, but
	 * only on a new click (a held button repeating right after an action never changes the layer).
	 */
	@GameTest(maxTicks = 100)
	public void sneakUseInAirRemovesReportsOrCycles(GameTestHelper helper) {
		BlockPos air = new BlockPos(4, 3, 2);
		BlockPos copper = new BlockPos(4, 3, 4);
		BlockPos anchor = new BlockPos(4, 1, 4);
		BlockPos wall = new BlockPos(3, 3, 6);
		BlockPos hidden = new BlockPos(4, 3, 6);
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.setBlock(wall, Blocks.STONE);
		helper.startSequence().thenExecute(() -> {
			check(helper, cables(helper).place(cell(helper, air), null).done(), "a cell in air");
			check(helper, cables(helper).place(cell(helper, anchor), null).done(), "an anchor cell lists the copper cell's chunk");
			check(helper, cables(helper).place(cell(helper, hidden), null).done(), "a cell behind the wall");
			BlockPos abs = helper.absolutePos(copper);
			LevelChunk chunk = helper.getLevel().getChunkAt(abs);
			int key = CableChunkData.localKey(abs.getX() & 15, abs.getZ() & 15, abs.getY() - helper.getLevel().getMinY());
			CableTestAccess.write(chunk, CableTestAccess.read(chunk).withCell(key, CableLayer.ENERGY_COPPER, 0));
			Tester p = tester(helper, GameType.SURVIVAL);
			player.set(p);
			p.setItemInHand(InteractionHand.MAIN_HAND, tool(null));
			p.setShiftKeyDown(true);
			aim(helper, p, new Vec3(1.5, 3.5, 2.5), center(air));
			InteractionResult r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, success(r) && p.last().equals("Cable removed"), "the cell the ray meets is removed: " + p.last());
			check(helper, network(helper, air) == CableWorld.NO_CELL && cablesHeld(p) == 1, "gone, cable given back");
			r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, fail(r) && p.getMainHandItem().get(NexTechContent.CABLE_LAYER) == null,
					"the repeat right after (a held button) meets nothing and does not change the layer: " + p.last());
		}).thenIdle(3).thenExecute(() -> {
			Tester p = player.get();
			aim(helper, p, new Vec3(1.5, 3.5, 4.5), center(copper));
			int before = p.messages.size();
			InteractionResult r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, fail(r) && p.last().equals("That cable is on the energy copper layer; the tool is set to network. Nothing was removed"),
					"another layer is reported: " + p.last());
			check(helper, p.messages.size() == before + 1, "one message");
			check(helper, cables(helper).world().cellAt(cell(helper, copper), CableLayer.ENERGY_COPPER) == 0, "the copper cell is untouched");
			check(helper, p.getMainHandItem().get(NexTechContent.CABLE_LAYER) == null, "and the layer did not change");
			aim(helper, p, new Vec3(1.5, 3.5, 6.5), center(hidden));
			r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, fail(r) && p.last().startsWith("A block is in the way"), "the ray stops at a block: " + p.last());
			check(helper, network(helper, hidden) >= 0, "the cell behind it stays");
		}).thenIdle(6).thenExecute(() -> {
			Tester p = player.get();
			aimAtNothing(helper, p);
			InteractionResult r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, success(r) && "energy_copper".equals(p.getMainHandItem().get(NexTechContent.CABLE_LAYER)),
					"a new click that meets nothing selects the next layer: " + p.last());
			check(helper, p.last().equals("Cable tool: energy copper layer"), "feedback: " + p.last());
			aim(helper, p, new Vec3(1.5, 3.5, 4.5), center(copper));
			r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, success(r) && p.last().equals("Cable removed"), "set to its layer, the tool removes it: " + p.last());
			check(helper, HiddenCables.cell(helper, copper) == null, "the copper cell is gone");
		}).thenExecute(() -> {
			leave(helper, player.get());
			clear(helper, anchor, hidden);
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ layer selection

	/** A cable item in the off hand selects its layer over the tool's setting; it cannot be cycled away. */
	@GameTest(maxTicks = 400)
	public void offhandCableSelectsTheLayerFirst(GameTestHelper helper) {
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.setBlock(STONE, Blocks.STONE);
		AddonCableGameTests.using++; // the test addon's cable stays installed until this is done
		helper.startSequence().thenWaitUntil(() -> check(helper, CableTypes.layer(TestFeatureContent.THIN.id().toString()) != null, "its cable is back"))
				.thenExecute(() -> {
			Tester p = tester(helper, GameType.SURVIVAL);
			player.set(p);
			p.setItemInHand(InteractionHand.MAIN_HAND, tool("energy_reinforced"));
			p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(NexTechContent.NETWORK_CABLE, 2));
			check(helper, success(useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND)), "the network cable in the off hand wins: " + p.last());
			check(helper, network(helper, STONE) >= 0, "a network cell");
			p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(EnergyContent.REINFORCED_CABLE.asItem()));
			p.setShiftKeyDown(true);
			InteractionResult r = useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND);
			check(helper, fail(r) && p.last().contains("on the network layer; the tool is set to energy reinforced (by the off-hand cable)"),
					"the off-hand reinforced cable selects its layer: " + p.last());
			check(helper, network(helper, STONE) >= 0, "the network cell was not removed");
		}).thenIdle(6).thenExecute(() -> {
			Tester p = player.get();
			p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(EnergyContent.COPPER_CABLE.asItem()));
			InteractionResult r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, fail(r) && p.last().startsWith("No cable found. The cable in your off hand selects the layer (energy copper)"),
					"no cycling while the off hand selects: " + p.last());
			check(helper, "energy_reinforced".equals(p.getMainHandItem().get(NexTechContent.CABLE_LAYER)), "the setting is unchanged");
		}).thenIdle(6).thenExecute(() -> {
			Tester p = player.get();
			p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
			InteractionResult r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, success(r) && TestFeatureContent.THIN.id().toString().equals(p.getMainHandItem().get(NexTechContent.CABLE_LAYER)),
					"with the off hand empty the tool's own setting cycles (reinforced to the test addon's cable): " + p.last());
		}).thenIdle(6).thenExecute(() -> {
			Tester p = player.get();
			check(helper, success(useAir(helper, p, InteractionHand.MAIN_HAND)) && "network".equals(p.getMainHandItem().get(NexTechContent.CABLE_LAYER)),
					"and from the last one to network: " + p.last());
			p.setShiftKeyDown(false);
			check(helper, success(useAir(helper, p, InteractionHand.MAIN_HAND)) && p.last().startsWith("Cable tool: network layer. "), "reports: " + p.last());
		}).thenExecute(() -> {
			AddonCableGameTests.using--;
			leave(helper, player.get());
			clear(helper, STONE);
		}).thenSucceed();
	}

	/**
	 * The setting is saved with the item and synchronised, decided on the server only: unknown names
	 * and values that are not text are kept or read safely, work as network with a warning, and are
	 * replaced only when the player changes the layer; a creative client sending a tool with any
	 * value changes nothing more than that.
	 */
	@GameTest(maxTicks = 60)
	public void layerSettingPersistsAndIsValidated(GameTestHelper helper) {
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.setBlock(STONE, Blocks.STONE);
		helper.startSequence().thenExecute(() -> {
			RegistryOps<Tag> ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
			for (String value : new String[] {"energy_copper", "plasma"}) {
				Tag saved = ItemStack.CODEC.encodeStart(ops, tool(value)).getOrThrow();
				check(helper, value.equals(((CompoundTag) saved).getCompoundOrEmpty("components").getStringOr("nextech:cable_layer", "?")),
						"saved as text: " + saved);
				ItemStack loaded = ItemStack.CODEC.parse(ops, saved).getOrThrow();
				check(helper, loaded.is(NexTechContent.CABLE_TOOL) && value.equals(loaded.get(NexTechContent.CABLE_LAYER)), "loaded back: " + value);
				RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
				ItemStack.STREAM_CODEC.encode(buf, tool(value));
				check(helper, value.equals(ItemStack.STREAM_CODEC.decode(buf).get(NexTechContent.CABLE_LAYER)), "synchronised: " + value);
			}
			CompoundTag malformed = new CompoundTag();
			malformed.putString("id", "nextech:cable_tool");
			malformed.putInt("count", 1);
			CompoundTag components = new CompoundTag();
			components.put("nextech:cable_layer", IntTag.valueOf(5));
			malformed.put("components", components);
			ItemStack survived = ItemStack.CODEC.parse(ops, malformed).getOrThrow();
			check(helper, survived.is(NexTechContent.CABLE_TOOL) && CableLayerSetting.INVALID.equals(survived.get(NexTechContent.CABLE_LAYER)),
					"a value that is not text does not lose the item; it reads as invalid");
			check(helper, tool(null).get(NexTechContent.CABLE_LAYER) == null, "a new tool stores nothing (network)");

			Tester p = tester(helper, GameType.CREATIVE);
			player.set(p);
			String forged = "x".repeat(100);
			p.connection.handleSetCreativeModeSlot(new ServerboundSetCreativeModeSlotPacket(36, tool(forged)));
			check(helper, p.getMainHandItem().is(NexTechContent.CABLE_TOOL) && forged.equals(p.getMainHandItem().get(NexTechContent.CABLE_LAYER)),
					"a creative client can hand the server a tool with any value");
			InteractionResult r = useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND);
			check(helper, success(r) && network(helper, STONE) >= 0, "the server still lays only a network cell: " + p.last());
			check(helper, p.last().startsWith("Unknown layer setting \"" + "x".repeat(64) + "...\", using network. Cable placed"), "and says why: " + p.last());
			check(helper, forged.equals(p.getMainHandItem().get(NexTechContent.CABLE_LAYER)), "the value is not rewritten silently");
			check(helper, cables(helper).world().cellAt(cell(helper, STONE), CableLayer.ENERGY_COPPER) == CableWorld.NO_CELL, "no energy cell anywhere");
			p.setShiftKeyDown(true);
			aimAtNothing(helper, p);
			r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, fail(r) && forged.equals(p.getMainHandItem().get(NexTechContent.CABLE_LAYER)),
					"in the same tick as the placement it is a held button: no layer change");
		}).thenIdle(6).thenExecute(() -> {
			Tester p = player.get();
			InteractionResult r = useAir(helper, p, InteractionHand.MAIN_HAND);
			check(helper, success(r) && "network".equals(p.getMainHandItem().get(NexTechContent.CABLE_LAYER)),
					"a new click changes the layer, replacing the unknown value with network: " + p.last());
		}).thenExecute(() -> {
			leave(helper, player.get());
			clear(helper, STONE);
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ the old item

	/**
	 * The network cable item behaves exactly as before H2: it acts after the block's own use, lays
	 * in the clicked block or beside a cell, removes from the clicked block or beside it, and works
	 * from the off hand.
	 */
	@GameTest(maxTicks = 40)
	public void networkCableItemIsUnchanged(GameTestHelper helper) {
		BlockPos above = STONE.above();
		BlockPos lever = new BlockPos(4, 2, 2);
		BlockPos other = new BlockPos(2, 1, 4);
		helper.setBlock(STONE, Blocks.STONE);
		helper.setBlock(lever.below(), Blocks.STONE);
		helper.setBlock(lever, floorLever());
		helper.setBlock(other, Blocks.STONE);
		helper.startSequence().thenExecute(() -> {
			Tester p = tester(helper, GameType.SURVIVAL);
			try {
				p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NexTechContent.NETWORK_CABLE, 4));
				check(helper, success(useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND)) && network(helper, STONE) >= 0,
						"laid in the clicked block");
				check(helper, success(useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND)) && network(helper, above) >= 0,
						"a block holding a cell: laid beside it");
				check(helper, cablesHeld(p) == 2, "two used");
				p.setShiftKeyDown(true);
				check(helper, success(useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND)) && network(helper, STONE) == CableWorld.NO_CELL,
						"removed from the clicked block");
				check(helper, success(useOn(helper, p, STONE, Direction.UP, InteractionHand.MAIN_HAND)) && network(helper, above) == CableWorld.NO_CELL,
						"then beside it");
				check(helper, cablesHeld(p) == 4, "both given back");
				p.setShiftKeyDown(false);
				useOn(helper, p, lever, Direction.UP, InteractionHand.MAIN_HAND);
				check(helper, helper.getBlockState(lever).getValue(LeverBlock.POWERED) && network(helper, lever) == CableWorld.NO_CELL,
						"the lever's own use comes first, as before");
				p.setItemInHand(InteractionHand.OFF_HAND, p.getMainHandItem());
				p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
				check(helper, success(useOn(helper, p, other, Direction.UP, InteractionHand.OFF_HAND)) && network(helper, other) >= 0,
						"from the off hand it still lays a cable");
				check(helper, p.messages.stream().allMatch(m -> m.startsWith("Cable placed") || m.equals("Cable removed")), "its messages: " + p.messages);
			} finally {
				leave(helper, p);
				clear(helper, STONE, above, other);
			}
		}).thenSucceed();
	}
}
