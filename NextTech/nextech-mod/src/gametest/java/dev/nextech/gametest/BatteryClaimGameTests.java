package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.BatteryClaim;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.BatteryClaims;
import dev.nextech.mod.energy.EnergyStorageState;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Charged battery items (docs/BATTERY_BANKS.md §3, phase 3; §12 B): breaking a charged or non-normal
 * battery takes its energy and mode into a claim and the drop carries only the claim id; placing the
 * item redeems the claim once. Copies, forged display snapshots, unknown and malformed claims, /clone,
 * rebinds, breaks before binding, drop-less removal and the operator commands.
 */
public final class BatteryClaimGameTests {
	private static DeviceManager manager() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static BatteryClaims claims() {
		return manager().states().claims();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static ServerPlayer player(GameTestHelper helper, String name) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
		ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		player.getInventory().clearContent();
		BlockPos at = helper.absolutePos(new BlockPos(0, 2, 0));
		player.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Direction.EAST.toYRot(), 0);
		return player;
	}

	private static void leave(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	private static boolean placeOnTop(GameTestHelper helper, ServerPlayer player, BlockPos support, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		BlockPos abs = helper.absolutePos(support);
		Vec3 at = Vec3.atCenterOf(abs).add(0, 0.5, 0);
		return player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(at, Direction.UP, abs, false)).consumesAction();
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent() && manager().liveHost(id.get()).isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	/** Like {@link #bound}, but the live host of the id must be this very block entity (a /clone copy first holds the original's id). */
	private static Runnable boundHere(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			DeviceHostBlockEntity host = helper.getBlockEntity(relative, DeviceHostBlockEntity.class);
			Optional<DeviceId> id = host.deviceId();
			check(helper, id.isPresent() && manager().liveHost(id.get()).orElse(null) == host, "host at " + relative + " not bound as itself yet");
			out.set(id.get());
		};
	}

	private static SimpleEnergyStorage storage(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockEntity(relative, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
				.map(SimpleEnergyStorage.class::cast).orElseThrow();
	}

	/** Charges a bound battery to {@code fe} in {@code mode}, persisted as the game does. */
	private static void charge(GameTestHelper helper, BlockPos relative, long fe, StorageMode mode) {
		BatteryBlockEntity battery = helper.getBlockEntity(relative, BatteryBlockEntity.class);
		storage(helper, relative).restore(fe, 0);
		battery.setMode(mode == StorageMode.BOTH ? StorageMode.DISABLED : StorageMode.BOTH);
		battery.setMode(mode); // persists stored energy and mode through the normal path
	}

	/** Breaks a block as a survival player and returns the item stacks it dropped. */
	private static List<ItemStack> breakAndCollect(GameTestHelper helper, ServerPlayer player, BlockPos relative) {
		BlockPos abs = helper.absolutePos(relative);
		check(helper, player.gameMode.destroyBlock(abs), "broken");
		List<ItemStack> drops = new ArrayList<>();
		for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(abs).inflate(1.5))) {
			drops.add(e.getItem().copy());
			e.discard();
		}
		return drops;
	}

	private static ItemStack single(GameTestHelper helper, List<ItemStack> drops) {
		check(helper, drops.size() == 1 && drops.get(0).is(EnergyContent.BATTERY.asItem()), "one battery dropped, got " + drops);
		return drops.get(0);
	}

	private static long stateStored(DeviceId id) {
		return manager().states().get(id, BatteryBlockEntity.STATE).stored();
	}

	private static List<String> run(GameTestHelper helper, String command) {
		List<String> out = new ArrayList<>();
		MinecraftServer server = helper.getLevel().getServer();
		CommandSource sink = new CommandSource() {
			@Override
			public void sendSystemMessage(Component component) {
				out.add(component.getString());
			}

			@Override
			public boolean acceptsSuccess() {
				return true;
			}

			@Override
			public boolean acceptsFailure() {
				return true;
			}

			@Override
			public boolean shouldInformAdmins() {
				return false;
			}
		};
		CommandSourceStack source = server.createCommandSourceStack().withSource(sink);
		server.getCommands().performPrefixedCommand(source, command);
		return out;
	}

	// ------------------------------------------------------------------ B1: pickup and placement

	/** A charged, charge-only battery keeps both through break and placement; the claim becomes a tombstone. */
	@GameTest(maxTicks = 60)
	public void breakAndPlaceKeepsEnergyAndMode(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> source = new AtomicReference<>();
		AtomicReference<DeviceId> dest = new AtomicReference<>();
		AtomicReference<ServerPlayer> p = new AtomicReference<>();
		AtomicReference<ItemStack> item = new AtomicReference<>();
		AtomicReference<UUID> claimId = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, source))
				.thenExecute(() -> {
					charge(helper, cell, 71_000, StorageMode.INPUT_ONLY);
					p.set(player(helper, "carrier"));
					item.set(single(helper, breakAndCollect(helper, p.get(), cell)));
					BatteryClaim claim = item.get().get(EnergyContent.BATTERY_CLAIM);
					check(helper, claim != null, "a charged battery drops with a claim");
					claimId.set(claim.claim());
					check(helper, claim.shownStored() == 71_000 && claim.shownMode() == StorageMode.INPUT_ONLY, "display snapshot");
					check(helper, item.get().getMaxStackSize() == 1 || !ItemStack.isSameItemSameComponents(item.get(), new ItemStack(EnergyContent.BATTERY)),
							"a claimed item does not stack with a plain one");
					BatteryClaims.Claim record = claims().get(claim.claim()).orElseThrow();
					check(helper, record.state() == BatteryClaims.State.ISSUED && record.stored() == 71_000 && record.mode() == StorageMode.INPUT_ONLY
							&& record.source().equals(source.get()), "ISSUED claim holds the energy: " + record);
					check(helper, manager().find(source.get()).isEmpty(), "the source device is gone");
					check(helper, placeOnTop(helper, p.get(), support, item.get()), "placed");
				})
				.thenWaitUntil(bound(helper, support.above(), dest))
				.thenExecute(() -> {
					SimpleEnergyStorage s = storage(helper, support.above());
					check(helper, s.stored() == 71_000 && s.mode() == StorageMode.INPUT_ONLY, "restored: " + s.stored() + " " + s.mode());
					check(helper, stateStored(dest.get()) == 71_000, "persisted in device state");
					BatteryClaims.Claim record = claims().get(claimId.get()).orElseThrow();
					check(helper, record.state() == BatteryClaims.State.REDEEMED && dest.get().equals(record.redeemedBy()), "tombstone names the destination");
					check(helper, helper.getBlockEntity(support.above(), BatteryBlockEntity.class).claimRef().equals(Optional.of(claimId.get())),
							"claimRef retained after redemption");
					leave(helper, p.get());
				})
				.thenSucceed();
	}

	/** Empty normal cells drop the plain item, which stacks; an empty non-normal cell still gets a claim (its mode). */
	@GameTest(maxTicks = 40)
	public void emptyNormalBatteriesDropPlainStackableItems(GameTestHelper helper) {
		BlockPos a = new BlockPos(1, 2, 1);
		BlockPos b = new BlockPos(3, 2, 1);
		BlockPos c = new BlockPos(1, 2, 3);
		helper.setBlock(a, EnergyContent.BATTERY);
		helper.setBlock(b, EnergyContent.BATTERY);
		helper.setBlock(c, EnergyContent.BATTERY);
		AtomicReference<DeviceId> ia = new AtomicReference<>();
		AtomicReference<DeviceId> ib = new AtomicReference<>();
		AtomicReference<DeviceId> ic = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, a, ia))
				.thenWaitUntil(bound(helper, b, ib))
				.thenWaitUntil(bound(helper, c, ic))
				.thenExecute(() -> {
					ServerPlayer p = player(helper, "plain");
					int before = claims().all().size();
					ItemStack x = single(helper, breakAndCollect(helper, p, a));
					ItemStack y = single(helper, breakAndCollect(helper, p, b));
					check(helper, !x.has(EnergyContent.BATTERY_CLAIM) && !y.has(EnergyContent.BATTERY_CLAIM), "no claim for empty normal cells");
					check(helper, ItemStack.isSameItemSameComponents(x, y) && x.getMaxStackSize() > 1, "plain batteries stack");
					check(helper, claims().all().size() == before, "no claim records");
					charge(helper, c, 0, StorageMode.DISABLED);
					ItemStack z = single(helper, breakAndCollect(helper, p, c));
					BatteryClaim claim = z.get(EnergyContent.BATTERY_CLAIM);
					check(helper, claim != null && claim.shownMode() == StorageMode.DISABLED, "an empty 'off' cell keeps its mode in a claim");
					leave(helper, p);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ B2/B3: copies compete

	/** Two copies of one claimed item: one charged cell and one empty cell; the total is the original. */
	@GameTest(maxTicks = 60)
	public void copiedClaimsRedeemOnce(GameTestHelper helper) {
		BlockPos s1 = new BlockPos(1, 1, 3);
		BlockPos s2 = new BlockPos(3, 1, 3);
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(s1, Blocks.STONE);
		helper.setBlock(s2, Blocks.STONE);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> src = new AtomicReference<>();
		AtomicReference<DeviceId> d1 = new AtomicReference<>();
		AtomicReference<DeviceId> d2 = new AtomicReference<>();
		AtomicReference<ServerPlayer> p = new AtomicReference<>();
		AtomicReference<ItemStack> item = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, src))
				.thenExecute(() -> {
					charge(helper, cell, 40_000, StorageMode.BOTH);
					p.set(player(helper, "copier"));
					item.set(single(helper, breakAndCollect(helper, p.get(), cell)));
					ItemStack copy = item.get().copy(); // creative middle-click, /give with the same component…
					check(helper, placeOnTop(helper, p.get(), s1, item.get().copy()), "first placed");
					check(helper, placeOnTop(helper, p.get(), s2, copy), "copy placed");
				})
				.thenWaitUntil(bound(helper, s1.above(), d1))
				.thenWaitUntil(bound(helper, s2.above(), d2))
				.thenExecute(() -> {
					long a = storage(helper, s1.above()).stored();
					long b = storage(helper, s2.above()).stored();
					check(helper, a + b == 40_000 && (a == 0 || b == 0), "one charged, one empty: " + a + " + " + b);
					check(helper, storage(helper, s2.above()).mode() == StorageMode.BOTH, "the loser is a normal cell");
					check(helper, stateStored(d1.get()) + stateStored(d2.get()) == 40_000, "persisted total equals the original");
					leave(helper, p.get());
				})
				.thenSucceed();
	}

	/** The server ignores the display snapshot: a forged one changes nothing; an unknown id places empty. */
	@GameTest(maxTicks = 60)
	public void forgedSnapshotsAndUnknownClaimsGiveNothing(GameTestHelper helper) {
		BlockPos s1 = new BlockPos(1, 1, 3);
		BlockPos s2 = new BlockPos(3, 1, 3);
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(s1, Blocks.STONE);
		helper.setBlock(s2, Blocks.STONE);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> src = new AtomicReference<>();
		AtomicReference<DeviceId> d1 = new AtomicReference<>();
		AtomicReference<DeviceId> d2 = new AtomicReference<>();
		AtomicReference<ServerPlayer> p = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, src))
				.thenExecute(() -> {
					charge(helper, cell, 1_000, StorageMode.BOTH);
					p.set(player(helper, "forger"));
					ItemStack item = single(helper, breakAndCollect(helper, p.get(), cell));
					UUID id = item.get(EnergyContent.BATTERY_CLAIM).claim();
					item.set(EnergyContent.BATTERY_CLAIM, new BatteryClaim(id, 100_000, StorageMode.OUTPUT_ONLY)); // forged display
					check(helper, placeOnTop(helper, p.get(), s1, item), "placed forged");
					ItemStack unknown = new ItemStack(EnergyContent.BATTERY);
					unknown.set(EnergyContent.BATTERY_CLAIM, new BatteryClaim(UUID.randomUUID(), 100_000, StorageMode.DISABLED));
					check(helper, placeOnTop(helper, p.get(), s2, unknown), "placed unknown");
				})
				.thenWaitUntil(bound(helper, s1.above(), d1))
				.thenWaitUntil(bound(helper, s2.above(), d2))
				.thenExecute(() -> {
					SimpleEnergyStorage forged = storage(helper, s1.above());
					check(helper, forged.stored() == 1_000 && forged.mode() == StorageMode.BOTH, "the record's values, not the item's: " + forged.stored());
					SimpleEnergyStorage unknown = storage(helper, s2.above());
					check(helper, unknown.stored() == 0 && unknown.mode() == StorageMode.BOTH, "unknown claim: empty normal cell");
					check(helper, stateStored(d2.get()) == 0, "nothing persisted for the unknown claim");
					leave(helper, p.get());
				})
				.thenSucceed();
	}

	/** A malformed claim reference in copied block-entity data places an empty cell and is kept as evidence. */
	@GameTest(maxTicks = 40)
	public void malformedClaimReferencePlacesEmptyAndIsKept(GameTestHelper helper) {
		BlockPos cell = new BlockPos(1, 2, 1);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.startSequence()
				.thenExecute(() -> {
					helper.setBlock(cell, EnergyContent.BATTERY);
					BlockPos abs = helper.absolutePos(cell);
					run(helper, "data merge block " + abs.getX() + " " + abs.getY() + " " + abs.getZ() + " {nextech_claim_ref:\"not-a-uuid\"}");
				})
				.thenWaitUntil(bound(helper, cell, id))
				.thenExecute(() -> {
					BatteryBlockEntity battery = helper.getBlockEntity(cell, BatteryBlockEntity.class);
					check(helper, storage(helper, cell).stored() == 0, "empty");
					check(helper, battery.claimRef().isEmpty(), "never trusted");
					String saved = battery.saveWithoutMetadata(helper.getLevel().registryAccess()).getStringOr("nextech_claim_ref", "");
					check(helper, saved.equals("not-a-uuid"), "kept as evidence: '" + saved + "'");
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ B4/B5: rebind, break before bind, clone

	/** A rebind (unload and reload) does not redeem again; /clone of a redeemed cell copies no energy. */
	@GameTest(maxTicks = 80)
	public void rebindAndCloneDoNotRedeemAgain(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		BlockPos cell = new BlockPos(1, 2, 1);
		BlockPos copyAt = new BlockPos(3, 2, 3);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> src = new AtomicReference<>();
		AtomicReference<DeviceId> dest = new AtomicReference<>();
		AtomicReference<DeviceId> clone = new AtomicReference<>();
		AtomicReference<ServerPlayer> p = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, src))
				.thenExecute(() -> {
					charge(helper, cell, 5_000, StorageMode.BOTH);
					p.set(player(helper, "rebinder"));
					check(helper, placeOnTop(helper, p.get(), support, single(helper, breakAndCollect(helper, p.get(), cell))), "placed");
				})
				.thenWaitUntil(bound(helper, support.above(), dest))
				.thenExecute(() -> {
					check(helper, storage(helper, support.above()).stored() == 5_000, "redeemed");
					storage(helper, support.above()).restore(1_234, 0); // later use changes the charge
					helper.getBlockEntity(support.above(), BatteryBlockEntity.class).setMode(StorageMode.DISABLED);
					DeviceHostBlockEntity host = helper.getBlockEntity(support.above(), DeviceHostBlockEntity.class);
					manager().hostUnloaded(helper.getLevel(), host);
					NexTechRuntime.queueHost(host);
				})
				.thenWaitUntil(bound(helper, support.above(), dest))
				.thenExecute(() -> {
					check(helper, storage(helper, support.above()).stored() == 1_234, "rebind kept the current charge, no second redemption: "
							+ storage(helper, support.above()).stored());
					BlockPos a = helper.absolutePos(support.above());
					BlockPos b = helper.absolutePos(copyAt);
					run(helper, "clone " + a.getX() + " " + a.getY() + " " + a.getZ() + " " + a.getX() + " " + a.getY() + " " + a.getZ() + " "
							+ b.getX() + " " + b.getY() + " " + b.getZ());
				})
				.thenWaitUntil(boundHere(helper, copyAt, clone))
				.thenExecute(() -> {
					check(helper, !clone.get().equals(dest.get()), "the clone is a new device");
					check(helper, storage(helper, copyAt).stored() == 0, "the clone has no energy");
					check(helper, storage(helper, support.above()).stored() == 1_234, "the original keeps its charge");
					leave(helper, p.get());
				})
				.thenSucceed();
	}

	/** Breaking a claimed cell before it ever bound passes the same claim on, still ISSUED. */
	@GameTest(maxTicks = 40)
	public void breakBeforeBindPassesTheClaimOn(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> src = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, src))
				.thenExecute(() -> {
					charge(helper, cell, 2_500, StorageMode.OUTPUT_ONLY);
					ServerPlayer p = player(helper, "quick");
					ItemStack item = single(helper, breakAndCollect(helper, p, cell));
					UUID id = item.get(EnergyContent.BATTERY_CLAIM).claim();
					check(helper, placeOnTop(helper, p, support, item), "placed");
					ItemStack again = single(helper, breakAndCollect(helper, p, support.above())); // same tick: not bound yet
					BatteryClaim passed = again.get(EnergyContent.BATTERY_CLAIM);
					check(helper, passed != null && passed.claim().equals(id), "the same claim is passed on");
					check(helper, passed.shownStored() == 2_500 && passed.shownMode() == StorageMode.OUTPUT_ONLY, "display from the record");
					check(helper, claims().get(id).orElseThrow().state() == BatteryClaims.State.ISSUED, "still ISSUED");
					leave(helper, p);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ B6: removal without a drop

	/** /setblock air takes nothing into a claim: the charge is lost (logged), never duplicated. */
	@GameTest(maxTicks = 40)
	public void removalWithoutADropIssuesNoClaim(GameTestHelper helper) {
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, id))
				.thenExecute(() -> {
					charge(helper, cell, 3_000, StorageMode.BOTH);
					helper.setBlock(cell, Blocks.AIR);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, claims().all().stream().noneMatch(c -> c.source().equals(id.get())), "no claim issued"); // other tests run in parallel
					check(helper, manager().find(id.get()).isEmpty(), "device removed");
					check(helper, helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(cell)).inflate(1.5)).isEmpty(),
							"no drop");
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ operator commands

	/**
	 * give hands out another copy of an ISSUED claim; purge is a dry run without --confirm and reports the FE destroyed.
	 * Its own batch: a purge is world-wide and would take the ISSUED claims of tests running beside it.
	 */
	@GameTest(maxTicks = 60, environment = "nextech-gametest:isolated_claims")
	public void operatorGiveAndPurge(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> src = new AtomicReference<>();
		AtomicReference<DeviceId> dest = new AtomicReference<>();
		AtomicReference<ServerPlayer> p = new AtomicReference<>();
		AtomicReference<UUID> claim = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, src))
				.thenExecute(() -> {
					charge(helper, cell, 8_765, StorageMode.BOTH);
					p.set(player(helper, "operatee"));
					ItemStack lost = single(helper, breakAndCollect(helper, p.get(), cell)); // the item is "lost"
					claim.set(lost.get(EnergyContent.BATTERY_CLAIM).claim());
					List<String> shown = run(helper, "nextech energy claims show " + claim.get());
					check(helper, shown.size() == 1 && shown.get(0).contains("ISSUED") && shown.get(0).contains("8,765 FE"), "show: " + shown);
					List<String> gave = run(helper, "nextech energy claims give " + claim.get() + " operatee");
					check(helper, gave.size() == 1 && gave.get(0).startsWith("Gave"), "give: " + gave);
					ItemStack given = p.get().getInventory().getItem(p.get().getInventory().findSlotMatchingItem(lost));
					check(helper, given.get(EnergyContent.BATTERY_CLAIM).claim().equals(claim.get()), "given item carries the claim");
					check(helper, placeOnTop(helper, p.get(), support, given.copy()), "placed the given item");
				})
				.thenWaitUntil(bound(helper, support.above(), dest))
				.thenExecute(() -> {
					check(helper, storage(helper, support.above()).stored() == 8_765, "the given item redeemed the claim");
					// a fresh ISSUED claim for purge
					helper.setBlock(cell, EnergyContent.BATTERY);
				})
				.thenWaitUntil(bound(helper, cell, src))
				.thenExecute(() -> {
					charge(helper, cell, 600, StorageMode.BOTH);
					UUID purged = single(helper, breakAndCollect(helper, p.get(), cell)).get(EnergyContent.BATTERY_CLAIM).claim();
					List<String> dry = run(helper, "nextech energy claims purge --state issued");
					check(helper, dry.size() == 1 && dry.get(0).startsWith("Dry run") && dry.get(0).contains("FE destroyed"), "dry run: " + dry);
					check(helper, claims().get(purged).isPresent(), "dry run deletes nothing");
					List<BatteryClaims.Claim> issuedBefore = claims().all().stream().filter(c -> c.state() == BatteryClaims.State.ISSUED).toList();
					List<String> done = run(helper, "nextech energy claims purge --state issued --confirm");
					long destroyed = issuedBefore.stream().filter(c -> claims().get(c.id()).isEmpty()).mapToLong(BatteryClaims.Claim::stored).sum();
					check(helper, destroyed >= 600 && done.size() == 1
							&& done.get(0).contains(String.format(java.util.Locale.ROOT, "%,d FE destroyed", destroyed)),
							"purge reports exactly the FE it destroyed (" + destroyed + "): " + done);
					check(helper, claims().get(purged).isEmpty(), "purged");
					check(helper, claims().get(claim.get()).orElseThrow().state() == BatteryClaims.State.REDEEMED, "tombstones are kept");
					List<String> restore = run(helper, "nextech energy claims restore 999 10 normal --confirm");
					check(helper, restore.size() == 1 && restore.get(0).contains("no quarantined claim"), "restore of a missing entry fails: " + restore);
					leave(helper, p.get());
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ loot evaluation without removal

	/**
	 * A loot preview ({@code /loot spawn … mine}) rolls the battery's drops without removing it: no claim
	 * is issued, the charge, mode and stored state stay, and the preview item's claim is unknown. A
	 * genuine break afterwards still takes the whole charge.
	 */
	@GameTest(maxTicks = 60)
	public void lootPreviewChangesNothing(GameTestHelper helper) {
		BlockPos support = new BlockPos(3, 1, 3);
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<DeviceId> placed = new AtomicReference<>();
		AtomicReference<ItemStack> preview = new AtomicReference<>();
		AtomicReference<ServerPlayer> p = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, id))
				.thenExecute(() -> {
					charge(helper, cell, 5_000, StorageMode.INPUT_ONLY);
					BlockPos abs = helper.absolutePos(cell);
					BlockPos drop = helper.absolutePos(new BlockPos(4, 2, 1));
					List<String> out = run(helper, "loot spawn " + drop.getX() + " " + drop.getY() + " " + drop.getZ() + " mine "
							+ abs.getX() + " " + abs.getY() + " " + abs.getZ());
					check(helper, helper.getBlockState(cell).is(EnergyContent.BATTERY), "the preview removes nothing: " + out);
					List<ItemEntity> items = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(drop).inflate(1.5));
					check(helper, items.size() == 1, "one preview item: " + out);
					preview.set(items.get(0).getItem().copy());
					items.get(0).discard();
				})
				.thenIdle(3) // past the tick of the roll: a pending claim must never be committed
				.thenExecute(() -> {
					SimpleEnergyStorage s = storage(helper, cell);
					check(helper, s.stored() == 5_000 && s.mode() == StorageMode.INPUT_ONLY, "live storage untouched: " + s.stored() + " " + s.mode());
					EnergyStorageState saved = manager().states().get(id.get(), BatteryBlockEntity.STATE);
					check(helper, saved.stored() == 5_000 && saved.mode() == StorageMode.INPUT_ONLY, "stored state untouched: " + saved);
					check(helper, claims().all().stream().noneMatch(c -> c.source().equals(id.get())), "no claim issued");
					check(helper, helper.getBlockEntity(cell, BatteryBlockEntity.class).claimRef().isEmpty(), "no claimRef written");
					BatteryClaim shown = preview.get().get(EnergyContent.BATTERY_CLAIM);
					check(helper, shown == null || claims().get(shown.claim()).isEmpty(), "the preview item's claim is not recorded");
					p.set(player(helper, "previewer"));
					check(helper, placeOnTop(helper, p.get(), support, preview.get()), "preview item placed");
				})
				.thenWaitUntil(bound(helper, support.above(), placed))
				.thenExecute(() -> {
					check(helper, storage(helper, support.above()).stored() == 0, "the preview item places empty");
					check(helper, storage(helper, cell).stored() == 5_000, "the original keeps its charge");
					ItemStack real = single(helper, breakAndCollect(helper, p.get(), cell));
					BatteryClaims.Claim record = claims().get(real.get(EnergyContent.BATTERY_CLAIM).claim()).orElseThrow();
					check(helper, record.state() == BatteryClaims.State.ISSUED && record.stored() == 5_000 && record.mode() == StorageMode.INPUT_ONLY,
							"a genuine break after the preview takes the whole charge: " + record);
					leave(helper, p.get());
				})
				.thenSucceed();
	}

	/**
	 * Drops rolled before the block is removed ({@code Level.destroyBlock}, as explosions do): the claim
	 * is committed at the removal, with the whole charge, and the item redeems it.
	 */
	@GameTest(maxTicks = 60)
	public void dropsRolledBeforeRemovalStillTransferTheCharge(GameTestHelper helper) {
		BlockPos support = new BlockPos(3, 1, 3);
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<DeviceId> dest = new AtomicReference<>();
		AtomicReference<ServerPlayer> p = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, id))
				.thenExecute(() -> {
					charge(helper, cell, 9_999, StorageMode.OUTPUT_ONLY);
					BlockPos abs = helper.absolutePos(cell);
					check(helper, helper.getLevel().destroyBlock(abs, true), "destroyed with drops");
					List<ItemStack> drops = new ArrayList<>();
					for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(abs).inflate(1.5))) {
						drops.add(e.getItem().copy());
						e.discard();
					}
					ItemStack item = single(helper, drops);
					BatteryClaims.Claim record = claims().get(item.get(EnergyContent.BATTERY_CLAIM).claim()).orElseThrow();
					check(helper, record.state() == BatteryClaims.State.ISSUED && record.stored() == 9_999 && record.source().equals(id.get()),
							"committed at the removal: " + record);
					p.set(player(helper, "exploder"));
					check(helper, placeOnTop(helper, p.get(), support, item), "placed");
				})
				.thenWaitUntil(bound(helper, support.above(), dest))
				.thenExecute(() -> {
					SimpleEnergyStorage s = storage(helper, support.above());
					check(helper, s.stored() == 9_999 && s.mode() == StorageMode.OUTPUT_ONLY, "restored: " + s.stored() + " " + s.mode());
					leave(helper, p.get());
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ refused claim-bearing placement (§5.3)

	private static void claimedRefusals(GameTestHelper helper, GameType mode) {
		BlockPos blocked = new BlockPos(5, 1, 3);
		BlockPos crowded = new BlockPos(3, 1, 6);
		BlockPos open = new BlockPos(1, 1, 6);
		helper.setBlock(blocked, Blocks.STONE);
		helper.setBlock(blocked.above(), Blocks.STONE);
		helper.setBlock(crowded, Blocks.STONE);
		helper.setBlock(open, Blocks.STONE);
		helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.PIG, crowded.above());
		BlockPos cell = new BlockPos(1, 2, 1);
		helper.setBlock(cell, EnergyContent.BATTERY);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cell, id))
				.thenExecute(() -> {
					charge(helper, cell, 3_333, StorageMode.INPUT_ONLY);
					ServerPlayer breaker = player(helper, "breaker");
					ItemStack claimed = single(helper, breakAndCollect(helper, breaker, cell));
					leave(helper, breaker);
					UUID claim = claimed.get(EnergyContent.BATTERY_CLAIM).claim();
					ServerPlayer p = player(helper, "refused-" + mode.getName());
					p.setGameMode(mode);
					String m = mode.getName();
					try {
						for (BlockPos target : new BlockPos[] {blocked, crowded, open}) {
							if (target == open && mode != GameType.ADVENTURE) {
								continue; // only adventure mode refuses an open target
							}
							p.setItemInHand(InteractionHand.MAIN_HAND, claimed.copy());
							BlockPos abs = helper.absolutePos(target);
							boolean consumed = p.gameMode.useItemOn(p, helper.getLevel(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
									new BlockHitResult(Vec3.atCenterOf(abs).add(0, 0.5, 0), Direction.UP, abs, false)).consumesAction();
							check(helper, !consumed && !helper.getBlockState(target.above()).is(EnergyContent.BATTERY), m + ": refused at " + target);
							check(helper, ItemStack.matches(claimed, p.getMainHandItem()), m + ": the claimed stack is unchanged at " + target);
							BatteryClaims.Claim record = claims().get(claim).orElseThrow();
							check(helper, record.state() == BatteryClaims.State.ISSUED && record.stored() == 3_333, m + ": the claim is untouched");
						}
					} finally {
						leave(helper, p);
					}
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 40)
	public void refusedClaimedPlacementKeepsTheClaimInSurvival(GameTestHelper helper) {
		claimedRefusals(helper, GameType.SURVIVAL);
	}

	@GameTest(maxTicks = 40)
	public void refusedClaimedPlacementKeepsTheClaimInCreative(GameTestHelper helper) {
		claimedRefusals(helper, GameType.CREATIVE);
	}

	@GameTest(maxTicks = 40)
	public void adventureModeRefusesClaimedPlacement(GameTestHelper helper) {
		claimedRefusals(helper, GameType.ADVENTURE);
	}
}
