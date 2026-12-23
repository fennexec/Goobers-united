package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.cable.CableTestAccess;
import dev.nextech.mod.cable.CableTypes;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.sync.CableTypesPayload;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Energy cables of another mod (M14): laid by hand and by tool, weak links, a removed mod, the world's table. */
public final class AddonCableGameTests {
	private static final String KIND = TestFeatureContent.THIN.id().toString();

	/** Tests that need the cable installed right now; the one that removes it waits for them. */
	private static int using;

	private static final class Tester extends ServerPlayer {
		private String last = "";

		Tester(GameTestHelper helper, CommonListenerCookie cookie) {
			super(helper.getLevel().getServer(), helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		}

		@Override
		public void displayClientMessage(Component component, boolean actionBar) {
			last = component.getString();
			super.displayClientMessage(component, actionBar);
		}
	}

	private static Tester tester(GameTestHelper helper, Item hand, int thin) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "addon-cable-test"), false);
		Tester player = new Tester(helper, cookie);
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		player.getInventory().clearContent();
		Vec3 at = Vec3.atCenterOf(helper.absolutePos(new BlockPos(4, 6, 6)));
		player.snapTo(at.x, at.y, at.z, 0, -90);
		ItemStack held = new ItemStack(hand);
		if (hand == NexTechContent.CABLE_TOOL) {
			held.set(NexTechContent.CABLE_LAYER, KIND);
		}
		player.setItemInHand(InteractionHand.MAIN_HAND, held);
		if (thin > 0) {
			player.getInventory().setItem(5, new ItemStack(TestFeatureContent.THIN_CABLE, thin));
		}
		return player;
	}

	private static void leave(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	private static Item copper() {
		return EnergyContent.COPPER_CABLE.asItem();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static BlockPos p(int x, int y, int z) {
		return new BlockPos(x, y, z);
	}

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	private static long received(GameTestHelper helper, BlockPos rel) {
		return energy().nodeAt(helper.getLevel(), helper.absolutePos(rel)).map(n -> energy().status(n).received()).orElse(-1L);
	}

	private static void sound(GameTestHelper helper) {
		List<String> problems = energy().verify();
		check(helper, problems.isEmpty(), "energy invariants violated: " + problems);
	}

	private static boolean use(GameTestHelper helper, ServerPlayer player, BlockPos rel, Direction face) {
		BlockPos abs = helper.absolutePos(rel);
		Vec3 at = Vec3.atCenterOf(abs).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
		InteractionResult r = player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(at, face, abs, false));
		return r instanceof InteractionResult.Success;
	}

	/** A stone floor at y 0 (the test's own floor level), so cables have something to hide in. */
	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				helper.setBlock(p(x, 1, z), Blocks.STONE);
			}
		}
	}

	private static void clear(GameTestHelper helper) {
		for (BlockPos rel : BlockPos.betweenClosed(p(0, 0, 0), p(7, 5, 7))) {
			if (HiddenCables.cell(helper, rel) != null) {
				HiddenCables.cut(helper, rel);
			}
		}
	}

	private static Path data(GameTestHelper helper) {
		return helper.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve("data");
	}

	/** Its item lays single cells and its tool setting whole routes; the lamp gets what the thin part carries. */
	@GameTest(maxTicks = 200)
	public void aThinCableLimitsItsLine(GameTestHelper helper) {
		BlockPos gen = p(1, 2, 1);
		BlockPos lamp = p(4, 2, 1);
		BlockPos gen2 = p(1, 2, 6);
		BlockPos lamp2 = p(5, 2, 6);
		using++;
		floor(helper);
		for (BlockPos g : List.of(gen, gen2)) {
			TestPower.generator(helper, g);
		}
		for (BlockPos l : List.of(lamp, lamp2)) {
			helper.setBlock(l, EnergyContent.ELECTRIC_LAMP);
		}
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 0 && received(helper, lamp2) == 0, "dark"))
				.thenExecute(() -> {
					Tester t = tester(helper, copper(), 0);
					t.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(copper(), 9));
					for (int x = 1; x < 4; x++) {
						check(helper, use(helper, t, p(x, 1, 1), Direction.NORTH), "copper at " + x + ": " + t.last);
					}
					t.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TestFeatureContent.THIN_CABLE, 3));
					check(helper, use(helper, t, p(4, 1, 1), Direction.NORTH) && t.getMainHandItem().getCount() == 2, "one thin cable: " + t.last);
					check(helper, HiddenCables.cell(helper, p(4, 1, 1)).layer() == CableTypes.layer(KIND), "its own layer");
					leave(helper, t);
					Tester u = tester(helper, NexTechContent.CABLE_TOOL, 9);
					player.set(u);
					check(helper, u.getMainHandItem().getHoverName().getString().contains("Thin"), "the tool names it: " + u.getMainHandItem().getHoverName().getString());
					check(helper, use(helper, u, gen2, Direction.UP), "start: " + u.last);
				})
				.thenIdle(8)
				.thenExecute(() -> check(helper, use(helper, player.get(), lamp2, Direction.UP) && player.get().last.equals("Laid 5 thin cables, connected")
						&& player.get().getInventory().countItem(TestFeatureContent.THIN_CABLE) == 4, "a route: " + player.get().last))
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 16 && received(helper, lamp2) == 16,
						"16 of 32 FE/t each: " + received(helper, lamp) + ", " + received(helper, lamp2)))
				.thenExecute(() -> {
					sound(helper);
					Tester t = player.get();
					t.setShiftKeyDown(true);
					check(helper, use(helper, t, p(3, 1, 6), Direction.UP) && t.getInventory().countItem(TestFeatureContent.THIN_CABLE) == 5, "cut: " + t.last);
					leave(helper, t);
					clear(helper);
					using--;
				})
				.thenSucceed();
	}

	/** Its mod is removed: the cells stay and carry nothing, others cannot be laid over them, the tool takes them out; it comes back: they carry again. */
	@GameTest(maxTicks = 400)
	public void aRemovedModLeavesItsCables(GameTestHelper helper) {
		BlockPos gen = p(1, 2, 1);
		BlockPos lamp = p(3, 2, 1);
		floor(helper);
		TestPower.generator(helper, gen);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 0, "dark"))
				.thenExecute(() -> {
					Tester t = tester(helper, TestFeatureContent.THIN_CABLE, 0);
					for (int x = 1; x < 4; x++) {
						t.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TestFeatureContent.THIN_CABLE));
						check(helper, use(helper, t, p(x, 1, 1), Direction.NORTH), "laid at " + x + ": " + t.last);
					}
					leave(helper, t);
				})
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 16 && using == 0, "fed, and nobody else needs the cable"))
				.thenExecute(() -> {
					// synchronous where other tests could see it, except for the lamp going dark below
					CableTestAccess.uninstall(TestFeatureContent.THIN);
					CableTestAccess.openTypes(data(helper));
					reload(helper);
				})
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 0, "dark without its mod"))
				.thenExecute(() -> {
					CableService.EnergyCell cell = HiddenCables.cell(helper, p(2, 1, 1));
					check(helper, cell != null && cell.layer().addon() && CableTypes.type(cell.layer()) == null, "the cell is kept: " + cell);
					sound(helper);
					Tester t = tester(helper, copper(), 0);
					t.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(copper(), 9));
					check(helper, !HiddenCables.service(helper).placeEnergy(HiddenCables.pos(helper, p(2, 1, 1)), dev.nextech.core.network.cable.CableLayer.ENERGY_COPPER).done(),
							"no copper over it");
					ItemStack tool = new ItemStack(NexTechContent.CABLE_TOOL);
					tool.set(NexTechContent.CABLE_LAYER, "energy_copper");
					t.setItemInHand(InteractionHand.MAIN_HAND, tool);
					t.setShiftKeyDown(true);
					check(helper, use(helper, t, p(3, 1, 1), Direction.UP) && HiddenCables.cell(helper, p(3, 1, 1)) == null, "the tool takes it out: " + t.last);
					leave(helper, t);
					CableTestAccess.install(TestFeatureContent.THIN, TestFeatureContent.THIN_CABLE);
					CableTestAccess.openTypes(data(helper));
					check(helper, CableTypes.type(cell.layer()) == TestFeatureContent.THIN, "the same layer again");
					check(helper, HiddenCables.service(helper).placeEnergy(HiddenCables.pos(helper, p(3, 1, 1)), cell.layer()).done(), "laid again");
					reload(helper);
				})
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 16, "fed again"))
				.thenExecute(() -> {
					sound(helper);
					clear(helper);
				})
				.thenSucceed();
	}

	/** Tells the grid to read the cables of the test's chunks again, as loading them does. */
	private static void reload(GameTestHelper helper) {
		ChunkPos a = new ChunkPos(helper.absolutePos(p(0, 0, 0)));
		ChunkPos b = new ChunkPos(helper.absolutePos(p(7, 0, 7)));
		ChunkPos.rangeClosed(new ChunkPos(Math.min(a.x, b.x), Math.min(a.z, b.z)), new ChunkPos(Math.max(a.x, b.x), Math.max(a.z, b.z)))
				.forEach(c -> energy().cablesLoaded(helper.getLevel(), c));
	}

	/** The world's table: written before the first cell, read from its copy when damaged, refused when neither is right; five kinds at most. */
	@GameTest
	public void theWorldsTableIsKept(GameTestHelper helper) throws IOException {
		Path dir = Files.createTempDirectory("nextech-cable-types");
		List<EnergyCableType> more = new ArrayList<>();
		try {
			Path file = dir.resolve(CableTypes.FILE);
			Path copy = dir.resolve(CableTypes.BACKUP);
			CableTestAccess.openTypes(dir);
			dev.nextech.core.network.cable.CableLayer thin = CableTypes.layer(KIND);
			check(helper, thin != null && Files.notExists(file), "nothing is written for a kind nobody laid");
			check(helper, CableTestAccess.claim(thin) == null && Files.exists(file) && Files.exists(copy), "stored before its first cell");
			CableTypesPayload sent = new CableTypesPayload(CableTypes.kinds());
			FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
			CableTypesPayload.CODEC.encode(buf, sent);
			check(helper, CableTypesPayload.CODEC.decode(buf).equals(sent) && sent.kinds().get(thin.id()).equals(KIND), "what a client is told: " + sent);

			CableTestAccess.uninstall(TestFeatureContent.THIN);
			for (int i = 0; i < 6; i++) {
				EnergyCableType type = new EnergyCableType(NamespacedId.of("nextech-gametest", "more_" + i), "More " + i, 100, 0);
				more.add(type);
				CableTestAccess.install(type, TestFeatureContent.CELL);
			}
			CableTestAccess.install(TestFeatureContent.THIN, TestFeatureContent.THIN_CABLE);
			Files.writeString(file, "broken");
			CableTestAccess.openTypes(dir);
			check(helper, CableTypes.layer(KIND) == thin, "read from its copy");
			check(helper, more.stream().filter(t -> CableTypes.layer(t.id().toString()) != null).count() == 4, "room for five kinds");

			Files.writeString(copy, "broken");
			CableTestAccess.openTypes(dir);
			check(helper, CableTypes.layer(KIND) == null && CableTestAccess.claim(thin) != null, "both damaged: nothing is guessed");
			check(helper, Files.readString(file).equals("broken"), "nor written over");

			more.forEach(CableTestAccess::uninstall);
			CableTestAccess.openTypes(dir.resolve(CableTypes.FILE)); // a file where the folder should be
			check(helper, CableTypes.layer(KIND) != null && CableTestAccess.claim(CableTypes.layer(KIND)) != null, "not written: not laid");
		} finally {
			more.forEach(CableTestAccess::uninstall);
			CableTestAccess.openTypes(data(helper));
			for (String name : List.of(CableTypes.FILE, CableTypes.BACKUP)) {
				Files.deleteIfExists(dir.resolve(name));
			}
			Files.deleteIfExists(dir);
		}
		helper.succeed();
	}
}
