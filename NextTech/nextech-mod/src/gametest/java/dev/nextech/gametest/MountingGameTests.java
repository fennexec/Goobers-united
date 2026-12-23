package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.device.DeviceOrientation;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.cable.LevelCableWorld;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.energy.ElectricLampBlock;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceMounting;
import dev.nextech.mod.network.NetworkWorld;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Device mounting (H3, docs/NETWORK_SYSTEM.md §17.14): placement through the server's real item
 * pipeline (the block item, its placement state, the clicked face), support rules, refused
 * placements keeping the item, states that are invalid or saved before H3, ports turning with the
 * mount (functional, and through a real cable trace), structure rotation and mirroring, support
 * removal, shapes, and energy through a mounted device.
 */
public final class MountingGameTests {
	private record Device(Block block, boolean ceiling) {
	}

	private static List<Device> devices() {
		return List.of(new Device(NetworkContent.ROUTER, true), new Device(NetworkContent.SWITCH, true), new Device(NetworkContent.ACCESS_POINT, true),
				new Device(NetworkContent.TERMINAL, false), new Device(EnergyContent.CIRCUIT_BREAKER, false), new Device(EnergyContent.POWER_SWITCH, false),
				new Device(EnergyContent.PRESENCE_SENSOR, true));
	}

	private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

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

	private static Tester tester(GameTestHelper helper) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "mount-test"), false);
		Tester player = new Tester(helper, cookie);
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		player.getInventory().clearContent();
		look(helper, player, Direction.SOUTH);
		return player;
	}

	/** Stands the player in the test area looking horizontally in a direction. */
	private static void look(GameTestHelper helper, ServerPlayer player, Direction direction) {
		BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
		player.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, direction.toYRot(), 0);
		player.setYHeadRot(direction.toYRot());
	}

	private static void leave(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	/** Uses the main-hand item on a face of a block, as the server does for a player's click. */
	private static InteractionResult click(GameTestHelper helper, ServerPlayer player, BlockPos relative, Direction face) {
		BlockPos abs = helper.absolutePos(relative);
		Vec3 at = Vec3.atCenterOf(abs).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
		return player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(at, face, abs, false));
	}

	private static String name(Block block) {
		return BuiltInRegistries.BLOCK.getKey(block).getPath();
	}

	private static AttachFace mount(BlockState state) {
		return state.getValue(((DeviceMounting.MountedDevice) state.getBlock()).mounting().property());
	}

	private static CableService cables(GameTestHelper helper) {
		return NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
	}

	private static CablePos cell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		return new CablePos(p.getX(), p.getY(), p.getZ());
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	// ------------------------------------------------------------------ placement

	/**
	 * Every device, every mount it supports, through a player's click: top face = floor (front toward
	 * the player), bottom face = ceiling, side face = wall (front away from the wall, whatever way the
	 * player looks). An unsupported mount is refused and the item kept.
	 */
	@GameTest(maxTicks = 40)
	public void everyDeviceMountsByTheClickedFace(GameTestHelper helper) {
		BlockPos support = new BlockPos(3, 1, 3);
		BlockPos ceiling = new BlockPos(3, 4, 3);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(ceiling, Blocks.STONE);
		helper.startSequence().thenExecute(() -> {
			Tester p = tester(helper);
			try {
				for (Device d : devices()) {
					String n = name(d.block());
					p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(d.block().asItem(), 3));
					look(helper, p, Direction.EAST); // the floor unit then faces west (toward the player)
					InteractionResult r = click(helper, p, support, Direction.UP);
					BlockState floor = helper.getBlockState(support.above());
					check(helper, r.consumesAction() && floor.is(d.block()) && mount(floor) == AttachFace.FLOOR
							&& floor.getValue(DeviceMounting.FACING) == Direction.WEST, n + " on the top face: floor, facing the player: " + floor);
					look(helper, p, Direction.WEST); // the player's look does not change a wall mount
					r = click(helper, p, support, Direction.NORTH);
					BlockState wall = helper.getBlockState(support.north());
					check(helper, r.consumesAction() && wall.is(d.block()) && mount(wall) == AttachFace.WALL
							&& wall.getValue(DeviceMounting.FACING) == Direction.NORTH, n + " on a side face: wall, facing away from it: " + wall);
					r = click(helper, p, ceiling, Direction.DOWN);
					BlockState hanging = helper.getBlockState(ceiling.below());
					if (d.ceiling()) {
						check(helper, r.consumesAction() && hanging.is(d.block()) && mount(hanging) == AttachFace.CEILING, n + " under a block: ceiling: " + hanging);
						check(helper, p.getMainHandItem().isEmpty(), n + ": three placed, three used");
					} else {
						check(helper, !r.consumesAction() && hanging.isAir(), n + " has no ceiling mount: refused: " + hanging);
						check(helper, p.last().equals("This device cannot be mounted on a ceiling"), n + ": told why: " + p.last());
						check(helper, p.getMainHandItem().getCount() == 1, n + ": the refused one is kept");
					}
					helper.setBlock(support.above(), Blocks.AIR);
					helper.setBlock(support.north(), Blocks.AIR);
					helper.setBlock(ceiling.below(), Blocks.AIR);
				}
			} finally {
				leave(helper, p);
			}
		}).thenSucceed();
	}

	/**
	 * Support: floor and ceiling need centre support, wall a full sturdy face. A failed support is
	 * refused, never placed with another mount (here: a solid floor right below the wall spot).
	 */
	@GameTest(maxTicks = 40)
	public void unsupportedPlacementIsRefusedWithoutFallback(GameTestHelper helper) {
		BlockPos lowSlab = new BlockPos(2, 1, 2);
		BlockPos highSlab = new BlockPos(5, 4, 2);
		BlockPos fence = new BlockPos(3, 2, 5);
		helper.setBlock(lowSlab, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
		helper.setBlock(highSlab, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
		helper.setBlock(fence, Blocks.OAK_FENCE);
		helper.setBlock(new BlockPos(3, 1, 4), Blocks.STONE); // solid floor under the wall spot beside the fence
		helper.startSequence().thenExecute(() -> {
			Tester p = tester(helper);
			try {
				p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NetworkContent.ROUTER.asItem(), 2));
				InteractionResult r = click(helper, p, lowSlab, Direction.UP);
				check(helper, !r.consumesAction() && helper.getBlockState(lowSlab.above()).isAir(), "a bottom slab gives no floor support");
				check(helper, p.last().equals("This device needs a solid surface below it"), p.last());
				r = click(helper, p, highSlab, Direction.DOWN);
				check(helper, !r.consumesAction() && helper.getBlockState(highSlab.below()).isAir(), "a top slab gives no ceiling support");
				check(helper, p.last().equals("This device needs a solid surface above it"), p.last());
				r = click(helper, p, fence, Direction.NORTH);
				check(helper, !r.consumesAction() && helper.getBlockState(fence.north()).isAir(),
						"a fence side is not a full face: refused, and not put on the floor below instead");
				check(helper, p.last().equals("This device needs a full solid wall face"), p.last());
				check(helper, p.getMainHandItem().getCount() == 2, "every refused one is kept");
				// the same clicks with good support always give the same mount
				helper.setBlock(fence, Blocks.STONE);
				r = click(helper, p, fence, Direction.NORTH);
				check(helper, r.consumesAction() && mount(helper.getBlockState(fence.north())) == AttachFace.WALL, "now a wall mount");
				// the fence's own top centre supports a floor unit, as it holds a lantern
				helper.setBlock(new BlockPos(5, 1, 5), Blocks.OAK_FENCE);
				r = click(helper, p, new BlockPos(5, 1, 5), Direction.UP);
				check(helper, r.consumesAction() && mount(helper.getBlockState(new BlockPos(5, 2, 5))) == AttachFace.FLOOR, "a fence post holds a floor unit");
			} finally {
				leave(helper, p);
			}
		}).thenSucceed();
	}

	/** Once placed, a device never checks its support again: removing it leaves the device. */
	@GameTest(maxTicks = 60)
	public void removingTheSupportLeavesTheDevice(GameTestHelper helper) {
		BlockPos floorSupport = new BlockPos(2, 1, 5); // not under the test player at (1, 2, 1)
		BlockPos wallSupport = new BlockPos(4, 2, 4);
		BlockPos ceilingSupport = new BlockPos(6, 4, 1);
		helper.setBlock(floorSupport, Blocks.STONE);
		helper.setBlock(wallSupport, Blocks.STONE);
		helper.setBlock(ceilingSupport, Blocks.STONE);
		AtomicReference<List<BlockState>> placed = new AtomicReference<>();
		helper.startSequence().thenExecute(() -> {
			Tester p = tester(helper);
			try {
				p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.PRESENCE_SENSOR.asItem(), 3));
				click(helper, p, floorSupport, Direction.UP);
				click(helper, p, wallSupport, Direction.WEST);
				click(helper, p, ceilingSupport, Direction.DOWN);
			} finally {
				leave(helper, p);
			}
			placed.set(List.of(helper.getBlockState(floorSupport.above()), helper.getBlockState(wallSupport.west()), helper.getBlockState(ceilingSupport.below())));
			for (BlockState s : placed.get()) {
				check(helper, s.is(EnergyContent.PRESENCE_SENSOR), "placed: " + s);
			}
			helper.setBlock(floorSupport, Blocks.AIR); // with neighbour updates
			helper.setBlock(wallSupport, Blocks.AIR);
			helper.setBlock(ceilingSupport, Blocks.AIR);
		}).thenIdle(20).thenExecute(() -> {
			check(helper, helper.getBlockState(floorSupport.above()).equals(placed.get().get(0)), "the floor unit stays");
			check(helper, helper.getBlockState(wallSupport.west()).equals(placed.get().get(1)), "the wall unit stays");
			check(helper, helper.getBlockState(ceilingSupport.below()).equals(placed.get().get(2)), "the ceiling unit stays");
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ states

	/**
	 * Explicit states: any mount a device supports; an unsupported one is not a valid state.
	 * Saved states: a block saved before H3 (no mount, no facing) loads floor and north, the identity;
	 * an invalid saved value loads the default instead of losing the block.
	 */
	@GameTest(maxTicks = 20)
	public void explicitSavedAndLegacyStates(GameTestHelper helper) {
		helper.startSequence().thenExecute(() -> {
			var blocks = helper.getLevel().holderLookup(Registries.BLOCK);
			for (Device d : devices()) {
				String n = "nextech:" + name(d.block());
				for (String face : new String[] {"floor", "wall", "ceiling"}) {
					boolean valid = !face.equals("ceiling") || d.ceiling();
					boolean parsed;
					try {
						BlockState s = BlockStateParser.parseForBlock(blocks, n + "[face=" + face + ",facing=east]", false).blockState();
						parsed = s.is(d.block()) && mount(s).getSerializedName().equals(face);
					} catch (CommandSyntaxException e) {
						parsed = false;
					}
					check(helper, parsed == valid, n + " " + face + ": a valid state only where supported");
				}
				// legacy: saved before H3, no face or facing
				CompoundTag legacy = new CompoundTag();
				legacy.putString("Name", n);
				BlockState chunkRead = BlockState.CODEC.parse(NbtOps.INSTANCE, legacy).getOrThrow();
				BlockState structureRead = NbtUtils.readBlockState(blocks, legacy);
				for (BlockState s : List.of(chunkRead, structureRead)) {
					check(helper, s.is(d.block()) && mount(s) == AttachFace.FLOOR && s.getValue(DeviceMounting.FACING) == Direction.NORTH,
							n + " saved before H3 loads floor / north: " + s);
					check(helper, DeviceMounting.orientation(s).equals(DeviceOrientation.DEFAULT), "the identity orientation");
				}
				// invalid saved values: an unsupported mount, a vertical facing
				CompoundTag bad = legacy.copy();
				CompoundTag props = new CompoundTag();
				props.putString("face", d.ceiling() ? "sideways" : "ceiling");
				props.putString("facing", "up");
				bad.put("Properties", props);
				BlockState badChunk = BlockState.CODEC.parse(NbtOps.INSTANCE, bad).resultOrPartial().orElseThrow();
				BlockState badStructure = NbtUtils.readBlockState(blocks, bad);
				for (BlockState s : List.of(badChunk, badStructure)) {
					check(helper, s.is(d.block()) && mount(s) == AttachFace.FLOOR && s.getValue(DeviceMounting.FACING) == Direction.NORTH,
							n + " with invalid saved values loads the default, the block kept: " + s);
				}
			}
			// devices that are not mounted keep their own orientation rule
			check(helper, DeviceMounting.orientation(NetworkContent.SERVER.defaultBlockState()).equals(DeviceOrientation.DEFAULT), "server");
			check(helper, DeviceMounting.orientation(NetworkContent.LAPTOP.defaultBlockState()).equals(DeviceOrientation.DEFAULT), "laptop");
		}).thenSucceed();
	}

	/** Shapes follow the mount: a wall unit sits against the wall, a ceiling unit hangs from the top. */
	@GameTest(maxTicks = 20)
	public void shapesFollowTheMount(GameTestHelper helper) {
		helper.startSequence().thenExecute(() -> {
			BlockState router = NetworkContent.ROUTER.defaultBlockState();
			AABB floor = router.getShape(helper.getLevel(), BlockPos.ZERO).bounds();
			check(helper, floor.equals(new AABB(2 / 16.0, 0, 4 / 16.0, 14 / 16.0, 12 / 16.0, 12 / 16.0)), "floor north: " + floor);
			AABB east = router.setValue(DeviceMounting.FACING, Direction.EAST).getShape(helper.getLevel(), BlockPos.ZERO).bounds();
			check(helper, east.equals(new AABB(4 / 16.0, 0, 2 / 16.0, 12 / 16.0, 12 / 16.0, 14 / 16.0)), "floor east: " + east);
			AABB wall = router.setValue(DeviceMounting.ALL_MOUNTS, AttachFace.WALL).getShape(helper.getLevel(), BlockPos.ZERO).bounds();
			check(helper, wall.maxZ == 1.0 && wall.minZ == 0.5 && wall.minY == 2 / 16.0, "wall north: against the block to the south: " + wall);
			AABB wallWest = router.setValue(DeviceMounting.ALL_MOUNTS, AttachFace.WALL).setValue(DeviceMounting.FACING, Direction.WEST)
					.getShape(helper.getLevel(), BlockPos.ZERO).bounds();
			check(helper, wallWest.maxX == 1.0 && wallWest.minX == 0.5, "wall west: against the block to the east: " + wallWest);
			AABB ceiling = router.setValue(DeviceMounting.ALL_MOUNTS, AttachFace.CEILING).getShape(helper.getLevel(), BlockPos.ZERO).bounds();
			check(helper, ceiling.maxY == 1.0 && ceiling.minY == 4 / 16.0, "ceiling: hanging from the top: " + ceiling);
			AABB sensorWall = EnergyContent.PRESENCE_SENSOR.defaultBlockState().setValue(DeviceMounting.ALL_MOUNTS, AttachFace.WALL)
					.getShape(helper.getLevel(), BlockPos.ZERO).bounds();
			check(helper, sensorWall.maxZ == 1.0 && sensorWall.minZ == 9 / 16.0, "the sensor's base plate against the wall: " + sensorWall);
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ ports

	/**
	 * Ports are defined in the device's frame: the face-to-interface rule of each orientation is the
	 * device-frame rule applied to the world face turned back by the orientation; floor / north (and
	 * so every device saved before H3) is the old world rule. The same router is turned in place
	 * (its block entity and identity stay).
	 */
	@GameTest(maxTicks = 100)
	public void portsTurnWithTheOrientation(GameTestHelper helper) {
		BlockPos at = new BlockPos(3, 1, 3);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(at, NetworkContent.ROUTER);
		helper.setBlock(new BlockPos(6, 1, 3), NetworkContent.TERMINAL);
		AtomicReference<DeviceId> terminal = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, at, id))
				.thenWaitUntil(bound(helper, new BlockPos(6, 1, 3), terminal))
				.thenExecute(() -> {
					LevelCableWorld world = cables(helper).world();
					var specs = NetworkKind.ROUTER.device().interfaces();
					for (CableFace f : CableFace.values()) {
						check(helper, world.wiredInterfaceAt(id.get(), f) == f.ordinal(), "floor north: the old world rule, face " + f);
					}
					BlockPos abs = helper.absolutePos(at);
					for (AttachFace face : AttachFace.values()) {
						for (Direction facing : HORIZONTAL) {
							BlockState state = NetworkContent.ROUTER.defaultBlockState().setValue(DeviceMounting.ALL_MOUNTS, face)
									.setValue(DeviceMounting.FACING, facing);
							helper.getLevel().setBlock(abs, state, Block.UPDATE_ALL);
							check(helper, helper.getBlockEntity(at, DeviceHostBlockEntity.class).deviceId().equals(Optional.of(id.get())),
									"turned in place: same device");
							DeviceOrientation o = DeviceMounting.orientation(state);
							for (CableFace f : CableFace.values()) {
								int expected = LevelCableWorld.wiredIndex(specs, o.toLocal(f));
								check(helper, world.wiredInterfaceAt(id.get(), f) == expected, face + "/" + facing + " world face " + f);
								check(helper, world.wiredInterfaceAt(id.get(), o.toWorld(f)) == f.ordinal(),
										face + "/" + facing + ": device face " + f + " is always port " + f.ordinal());
							}
						}
					}
					// concrete: hanging from the ceiling facing west, the world east face is the device's south: port 3
					helper.getLevel().setBlock(abs, NetworkContent.ROUTER.defaultBlockState().setValue(DeviceMounting.ALL_MOUNTS, AttachFace.CEILING)
							.setValue(DeviceMounting.FACING, Direction.WEST), Block.UPDATE_ALL);
					check(helper, world.wiredInterfaceAt(id.get(), CableFace.EAST) == 3, "ceiling west: east is port 3");
					// a terminal's one wired port is on every face, whatever its mount
					helper.getLevel().setBlock(helper.absolutePos(new BlockPos(6, 1, 3)), NetworkContent.TERMINAL.defaultBlockState()
							.setValue(DeviceMounting.FLOOR_OR_WALL, AttachFace.WALL).setValue(DeviceMounting.FACING, Direction.SOUTH), Block.UPDATE_ALL);
					for (CableFace f : CableFace.values()) {
						check(helper, world.wiredInterfaceAt(terminal.get(), f) == 0, "terminal face " + f);
					}
				})
				.thenSucceed();
	}

	/**
	 * A real cable to a mounted router attaches to the port its orientation puts on that face (traced
	 * by the cable system, as the analyzer shows it); a default router keeps the old port.
	 */
	@GameTest(maxTicks = 200)
	public void aCableReachesThePortTheMountPutsThere(GameTestHelper helper) {
		BlockPos router = new BlockPos(1, 1, 1);
		BlockPos device = new BlockPos(5, 1, 1);
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<DeviceId> d = new AtomicReference<>();
		helper.setBlock(router, NetworkContent.ROUTER.defaultBlockState().setValue(DeviceMounting.ALL_MOUNTS, AttachFace.CEILING)
				.setValue(DeviceMounting.FACING, Direction.WEST));
		helper.setBlock(device, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, router, r))
				.thenWaitUntil(bound(helper, device, d))
				.thenExecute(() -> {
					CablePos last = null;
					for (int x = 2; x < 5; x++) {
						CablePos c = cell(helper, new BlockPos(x, 1, 1));
						CableService.Result result = cables(helper).place(c, last);
						check(helper, result.done(), "cable at " + x + ": " + result.message());
						last = c;
					}
				})
				.thenWaitUntil(() -> {
					List<String> lines = describe(helper, router);
					check(helper, lines.stream().anyMatch(l -> l.startsWith("port 3: connected to")), "the east cable is on port 3: " + lines);
					check(helper, lines.stream().filter(l -> l.contains("connected to")).count() == 1, "and only there: " + lines);
				})
				.thenExecute(() -> helper.getLevel().setBlock(helper.absolutePos(router), NetworkContent.ROUTER.defaultBlockState(), Block.UPDATE_ALL))
				.thenWaitUntil(() -> {
					List<String> lines = describe(helper, router);
					check(helper, lines.stream().anyMatch(l -> l.startsWith("port 5: connected to")), "floor north: east is port 5, as before H3: " + lines);
				})
				.thenExecute(() -> {
					for (int x = 2; x < 5; x++) {
						cables(helper).remove(cell(helper, new BlockPos(x, 1, 1)));
					}
				})
				.thenSucceed();
	}

	private static List<String> describe(GameTestHelper helper, BlockPos relative) {
		List<String> lines = new ArrayList<>();
		cables(helper).describe(cell(helper, relative), (label, value) -> lines.add(label + ": " + value));
		return lines;
	}

	// ------------------------------------------------------------------ structures

	/**
	 * Structure rotation turns the front and the ports together (every port's world face turns with
	 * the structure); a mirror becomes the rotation that puts the front where the mirror puts it, and
	 * the ports follow that orientation. A real structure template placed turned agrees.
	 */
	@GameTest(maxTicks = 60)
	public void structureRotationAndMirrorTurnPortsWithTheFront(GameTestHelper helper) {
		BlockPos source = new BlockPos(1, 1, 1);
		BlockPos target = new BlockPos(5, 1, 5);
		helper.setBlock(new BlockPos(1, 1, 2), Blocks.STONE);
		helper.setBlock(source, NetworkContent.ROUTER.defaultBlockState().setValue(DeviceMounting.ALL_MOUNTS, AttachFace.WALL)
				.setValue(DeviceMounting.FACING, Direction.NORTH));
		helper.startSequence().thenExecute(() -> {
			for (Device d : devices()) {
				DeviceMounting m = ((DeviceMounting.MountedDevice) d.block()).mounting();
				for (AttachFace face : m.property().getPossibleValues()) {
					for (Direction facing : HORIZONTAL) {
						BlockState s = d.block().defaultBlockState().setValue(m.property(), face).setValue(DeviceMounting.FACING, facing);
						DeviceOrientation o = DeviceMounting.orientation(s);
						for (Rotation rot : Rotation.values()) {
							BlockState turned = s.rotate(rot);
							DeviceOrientation t = DeviceMounting.orientation(turned);
							check(helper, mount(turned) == face, "the mount stays");
							for (CableFace f : CableFace.values()) {
								CableFace expected = DeviceMounting.toFace(rot.rotate(DeviceMounting.toDirection(o.toWorld(f))));
								check(helper, t.toWorld(f) == expected, name(d.block()) + " " + face + "/" + facing + " " + rot + " port face " + f);
							}
						}
						for (Mirror mirror : Mirror.values()) {
							BlockState mirrored = s.mirror(mirror);
							DeviceOrientation t = DeviceMounting.orientation(mirrored);
							check(helper, mount(mirrored) == face, "the mount stays");
							check(helper, t.toWorld(CableFace.NORTH) == DeviceMounting.toFace(mirror.mirror(facing)),
									name(d.block()) + " " + mirror + ": the front goes where the mirror puts it");
						}
					}
				}
			}
			// a real template: the wall router with its wall, placed turned a quarter clockwise
			StructureTemplate template = new StructureTemplate();
			template.fillFromWorld(helper.getLevel(), helper.absolutePos(source), new net.minecraft.core.Vec3i(1, 1, 2), false, List.of());
			StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(Rotation.CLOCKWISE_90);
			BlockPos abs = helper.absolutePos(target);
			template.placeInWorld(helper.getLevel(), abs, abs, settings, RandomSource.create(1), Block.UPDATE_ALL);
			BlockState placed = helper.getLevel().getBlockState(abs);
			check(helper, placed.is(NetworkContent.ROUTER) && mount(placed) == AttachFace.WALL && placed.getValue(DeviceMounting.FACING) == Direction.EAST,
					"the template's router turned with it: " + placed);
			check(helper, helper.getLevel().getBlockState(abs.west()).is(Blocks.STONE), "still against its wall (now to the west)");
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ energy

	/** Energy faces are all open on every device, so a wall-mounted circuit breaker still joins the grid. */
	@GameTest(maxTicks = 120)
	public void energyFlowsThroughAMountedDevice(GameTestHelper helper) {
		BlockPos gen = new BlockPos(1, 1, 1);
		BlockPos sw = new BlockPos(3, 1, 1);
		BlockPos lamp = new BlockPos(5, 1, 1);
		TestPower.generator(helper, gen);
		helper.setBlock(new BlockPos(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(sw, EnergyContent.CIRCUIT_BREAKER.defaultBlockState().setValue(DeviceMounting.FLOOR_OR_WALL, AttachFace.WALL)
				.setValue(DeviceMounting.FACING, Direction.SOUTH));
		helper.setBlock(new BlockPos(4, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, helper.getBlockState(lamp).getValue(ElectricLampBlock.LIT), "the lamp lights through the wall-mounted breaker"))
				.thenSucceed();
	}
}
