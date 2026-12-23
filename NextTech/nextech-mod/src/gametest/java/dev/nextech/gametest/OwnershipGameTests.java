package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.device.PlacementClaim;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.OwnershipStore;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Ownership provenance in the world (docs/BATTERY_BANKS.md §8, phase 2): real-player, fake-player
 * and non-player placement; fresh identity on item placement (pick-block data); /clone copies;
 * orphan reclaim at the same and another position; read-back confirmation and mismatch;
 * inspection before resolution; owner checks of unknown devices of several types.
 */
public final class OwnershipGameTests {
	private static DeviceManager manager() {
		return NexTechRuntime.devices().orElseThrow();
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

	/** Places the main-hand item on top of a support block, as the server does for a click. */
	private static boolean placeOnTop(GameTestHelper helper, ServerPlayer player, BlockPos support) {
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

	private static DeviceRecord record(DeviceId id) {
		return manager().registry().get(id).orElseThrow();
	}

	private static void command(GameTestHelper helper, String command) {
		MinecraftServer server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
	}

	private static String clone(GameTestHelper helper, BlockPos from, BlockPos to) {
		BlockPos a = helper.absolutePos(from);
		BlockPos b = helper.absolutePos(to);
		return "clone " + a.getX() + " " + a.getY() + " " + a.getZ() + " " + a.getX() + " " + a.getY() + " " + a.getZ() + " "
				+ b.getX() + " " + b.getY() + " " + b.getZ();
	}

	// ------------------------------------------------------------------ placement attribution

	/** A real player's placement: KNOWN_OWNER, a fresh claim bound to the new id, the snapshot carries the claim time. */
	@GameTest(maxTicks = 40)
	public void realPlayerPlacementIsKnownOwnerWithAFreshClaim(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		helper.setBlock(support, Blocks.STONE);
		AtomicReference<ServerPlayer> p = new AtomicReference<>();
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.startSequence()
				.thenExecute(() -> {
					p.set(player(helper, "alice"));
					p.get().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.BATTERY.asItem()));
					check(helper, placeOnTop(helper, p.get(), support), "placed");
				})
				.thenWaitUntil(bound(helper, support.above(), id))
				.thenExecute(() -> {
					try {
						DeviceRecord rec = record(id.get());
						check(helper, rec.ownership() == OwnershipState.KNOWN_OWNER && rec.owner().equals(Optional.of(p.get().getUUID())),
								"owned by the placing player: " + rec);
						PlacementClaim claim = helper.getBlockEntity(support.above(), DeviceHostBlockEntity.class).placementClaim().orElseThrow();
						check(helper, id.get().equals(claim.id()) && claim.owner().equals(p.get().getUUID()), "claim bound to the new id: " + claim);
						OwnershipStore.Snapshot s = manager().states().ownership().snapshot(id.get()).orElseThrow();
						check(helper, s.matchesClaim(claim), "the snapshot carries the claim exactly: " + s);
					} finally {
						leave(helper, p.get());
					}
				})
				.thenSucceed();
	}

	/** A Fabric FakePlayer placing through the item is a non-player placer: KNOWN_UNOWNED, no claim. */
	@GameTest(maxTicks = 40)
	public void fakePlayerPlacementIsUnowned(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		helper.setBlock(support, Blocks.STONE);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.startSequence()
				.thenExecute(() -> {
					FakePlayer fake = FakePlayer.get(helper.getLevel());
					BlockPos at = helper.absolutePos(new BlockPos(0, 2, 0));
					fake.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
					fake.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.BATTERY.asItem(), 2));
					check(helper, placeOnTop(helper, fake, support), "the fake player placed it");
				})
				.thenWaitUntil(bound(helper, support.above(), id))
				.thenExecute(() -> {
					DeviceRecord rec = record(id.get());
					check(helper, rec.ownership() == OwnershipState.KNOWN_UNOWNED && rec.owner().isEmpty(), "not the fake player's: " + rec);
					check(helper, helper.getBlockEntity(support.above(), DeviceHostBlockEntity.class).placementClaim().isEmpty(), "no claim");
				})
				.thenSucceed();
	}

	/** A block set without any placer (commands, structures without an id): KNOWN_UNOWNED. */
	@GameTest(maxTicks = 40)
	public void nonPlayerCreationIsUnowned(GameTestHelper helper) {
		BlockPos pos = new BlockPos(2, 2, 2);
		helper.setBlock(pos, EnergyContent.BATTERY);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, pos, id))
				.thenExecute(() -> check(helper, record(id.get()).ownership() == OwnershipState.KNOWN_UNOWNED, "unowned: " + record(id.get())))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ fresh identity on item placement

	/**
	 * Pick-block data (the item carries the original host's device id and claim): the placement gets a
	 * fresh id and a fresh claim for the placer; the original's registry-backed state (here a battery's
	 * charge) does not reach the copy; the original is unchanged.
	 */
	@GameTest(maxTicks = 60)
	public void pickBlockCopyGetsAFreshIdentityAndNoState(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		BlockPos support2 = new BlockPos(5, 1, 2);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(support2, Blocks.STONE);
		AtomicReference<ServerPlayer> alice = new AtomicReference<>();
		AtomicReference<ServerPlayer> bob = new AtomicReference<>();
		AtomicReference<DeviceId> original = new AtomicReference<>();
		AtomicReference<DeviceId> copy = new AtomicReference<>();
		helper.startSequence()
				.thenExecute(() -> {
					alice.set(player(helper, "alice"));
					alice.get().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.BATTERY.asItem()));
					check(helper, placeOnTop(helper, alice.get(), support), "original placed");
				})
				.thenWaitUntil(bound(helper, support.above(), original))
				.thenExecute(() -> {
					DeviceHostBlockEntity host = helper.getBlockEntity(support.above(), DeviceHostBlockEntity.class);
					((SimpleEnergyStorage) host.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow()).restore(5_000, 0);
					ItemStack stack = new ItemStack(EnergyContent.BATTERY.asItem());
					stack.set(DataComponents.BLOCK_ENTITY_DATA, TypedEntityData.of(host.getType(), host.saveCustomOnly(helper.getLevel().registryAccess())));
					bob.set(player(helper, "bob"));
					bob.get().setItemInHand(InteractionHand.MAIN_HAND, stack);
					check(helper, placeOnTop(helper, bob.get(), support2), "copy placed");
				})
				.thenWaitUntil(bound(helper, support2.above(), copy))
				.thenExecute(() -> {
					try {
						check(helper, !copy.get().equals(original.get()), "fresh id");
						DeviceRecord rec = record(copy.get());
						check(helper, rec.ownership() == OwnershipState.KNOWN_OWNER && rec.owner().equals(Optional.of(bob.get().getUUID())),
								"owned by the placer: " + rec);
						PlacementClaim claim = helper.getBlockEntity(support2.above(), DeviceHostBlockEntity.class).placementClaim().orElseThrow();
						check(helper, copy.get().equals(claim.id()) && claim.owner().equals(bob.get().getUUID()), "a fresh claim for the placer: " + claim);
						long copyCharge = helper.getBlockEntity(support2.above(), DeviceHostBlockEntity.class).capabilities()
								.get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow().stored();
						long originalCharge = helper.getBlockEntity(support.above(), DeviceHostBlockEntity.class).capabilities()
								.get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow().stored();
						check(helper, copyCharge == 0 && originalCharge == 5_000, "no registry-backed state copied: copy " + copyCharge + ", original " + originalCharge);
						check(helper, record(original.get()).owner().equals(Optional.of(alice.get().getUUID())), "original unchanged");
					} finally {
						leave(helper, alice.get());
						leave(helper, bob.get());
					}
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ copies and orphans

	/** /clone of a player-placed device: the copy gets a new id and OWNERSHIP_UNKNOWN; its copied claim is kept as evidence. */
	@GameTest(maxTicks = 60)
	public void cloneCopyIsUnknownAndItsClaimIsEvidence(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		helper.setBlock(support, Blocks.STONE);
		BlockPos copyAt = new BlockPos(5, 2, 5);
		AtomicReference<ServerPlayer> alice = new AtomicReference<>();
		AtomicReference<DeviceId> original = new AtomicReference<>();
		AtomicReference<DeviceId> copy = new AtomicReference<>();
		helper.startSequence()
				.thenExecute(() -> {
					alice.set(player(helper, "alice"));
					alice.get().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.BATTERY.asItem()));
					check(helper, placeOnTop(helper, alice.get(), support), "placed");
				})
				.thenWaitUntil(bound(helper, support.above(), original))
				.thenExecute(() -> command(helper, clone(helper, support.above(), copyAt)))
				.thenWaitUntil(() -> {
					bound(helper, copyAt, copy).run();
					check(helper, !copy.get().equals(original.get()), "copy not reconciled yet (still holds the copied id)");
				})
				.thenExecute(() -> {
					try {
						check(helper, !copy.get().equals(original.get()), "new id");
						check(helper, record(copy.get()).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "unknown, never unowned: " + record(copy.get()));
						OwnershipStore store = manager().states().ownership();
						check(helper, store.openConflicts(copy.get()).size() == 1
										&& store.openConflicts(copy.get()).get(0).reason() == OwnershipStore.Reason.COPY_REASSIGNED
										&& store.openConflicts(copy.get()).get(0).claim() != null,
								"copied claim recorded as evidence: " + store.conflicts(copy.get()));
						check(helper, helper.getBlockEntity(copyAt, DeviceHostBlockEntity.class).placementClaim().isEmpty(), "copied claim dropped from the copy");
						check(helper, record(original.get()).ownership() == OwnershipState.KNOWN_OWNER, "original unchanged");
					} finally {
						leave(helper, alice.get());
					}
				})
				.thenSucceed();
	}

	/**
	 * An orphan reclaimed at its own position keeps its owner; at another position its identity moves
	 * but ownership becomes unknown (evidence recorded, snapshot moved), and the original host
	 * reappearing is a copy with a new id.
	 */
	@GameTest(maxTicks = 80)
	public void orphanReclaimKeepsOwnershipOnlyInPlace(GameTestHelper helper) {
		BlockPos first = new BlockPos(1, 2, 1);
		BlockPos second = new BlockPos(5, 2, 1);
		BlockPos elsewhere = new BlockPos(5, 2, 5);
		UUID alice = UUID.randomUUID();
		helper.setBlock(first, EnergyContent.BATTERY);
		helper.getBlockEntity(first, DeviceHostBlockEntity.class).setPendingOwner(alice);
		helper.setBlock(second, EnergyContent.BATTERY);
		helper.getBlockEntity(second, DeviceHostBlockEntity.class).setPendingOwner(alice);
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> reclaimed = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, first, a))
				.thenWaitUntil(bound(helper, second, b))
				.thenExecute(() -> {
					manager().registry().markOrphaned(a.get(), OrphanReason.HOST_MISSING);
					NexTechRuntime.queueHost(helper.getBlockEntity(first, DeviceHostBlockEntity.class)); // same position
					manager().registry().markOrphaned(b.get(), OrphanReason.HOST_MISSING);
					command(helper, clone(helper, second, elsewhere)); // another position
				})
				.thenWaitUntil(bound(helper, first, a))
				.thenWaitUntil(bound(helper, elsewhere, reclaimed))
				.thenExecute(() -> {
					check(helper, record(a.get()).ownership() == OwnershipState.KNOWN_OWNER, "reclaimed in place: owner kept");
					check(helper, reclaimed.get().equals(b.get()), "identity followed to the other position");
					DeviceRecord moved = record(b.get());
					check(helper, moved.ownership() == OwnershipState.OWNERSHIP_UNKNOWN && moved.owner().isEmpty(), "ownership did not follow: " + moved);
					OwnershipStore store = manager().states().ownership();
					check(helper, store.openConflicts(b.get()).stream().anyMatch(e -> e.reason() == OwnershipStore.Reason.RECLAIMED_ELSEWHERE),
							"evidence recorded: " + store.conflicts(b.get()));
					check(helper, store.snapshot(b.get()).orElseThrow().location().equals(moved.location()), "snapshot moved to the new position");
					NexTechRuntime.queueHost(helper.getBlockEntity(second, DeviceHostBlockEntity.class)); // the original reappears
				})
				.thenWaitUntil(() -> {
					Optional<DeviceId> id = helper.getBlockEntity(second, DeviceHostBlockEntity.class).deviceId();
					check(helper, id.isPresent() && !id.get().equals(b.get()), "original host reassigned");
				})
				.thenExecute(() -> {
					DeviceId fresh = helper.getBlockEntity(second, DeviceHostBlockEntity.class).deviceId().orElseThrow();
					check(helper, record(fresh).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "the reappearing original is a copy: unknown");
					check(helper, record(b.get()).location().equals(moved(helper, elsewhere)), "one live record per id");
				})
				.thenSucceed();
	}

	private static dev.nextech.api.device.DeviceLocation moved(GameTestHelper helper, BlockPos relative) {
		return dev.nextech.mod.platform.Ids.location(helper.getLevel().dimension(), helper.absolutePos(relative));
	}

	// ------------------------------------------------------------------ read-back confirmation

	/**
	 * After a flushed save, the read-back finds the snapshot on disk and the claim is dropped. A claim
	 * whose on-disk snapshot does not match stays, and the device becomes unknown with evidence.
	 */
	@GameTest(maxTicks = 80)
	public void readBackConfirmsAMatchingClaimAndFailsClosedOnAMismatch(GameTestHelper helper) {
		BlockPos s1 = new BlockPos(2, 1, 2);
		BlockPos s2 = new BlockPos(5, 1, 2);
		helper.setBlock(s1, Blocks.STONE);
		helper.setBlock(s2, Blocks.STONE);
		AtomicReference<ServerPlayer> alice = new AtomicReference<>();
		AtomicReference<DeviceId> good = new AtomicReference<>();
		AtomicReference<DeviceId> bad = new AtomicReference<>();
		helper.startSequence()
				.thenExecute(() -> {
					alice.set(player(helper, "alice"));
					alice.get().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.BATTERY.asItem(), 2));
					check(helper, placeOnTop(helper, alice.get(), s1), "placed 1");
					check(helper, placeOnTop(helper, alice.get(), s2), "placed 2");
				})
				.thenWaitUntil(bound(helper, s1.above(), good))
				.thenWaitUntil(bound(helper, s2.above(), bad))
				.thenExecute(() -> {
					try {
						OwnershipStore store = manager().states().ownership();
						OwnershipStore.Snapshot real = store.snapshot(bad.get()).orElseThrow();
						// make the snapshot of the second device disagree with its claim (as a corrupted file would)
						store.putSnapshot(OwnershipStore.Snapshot.of(bad.get(), OwnershipState.KNOWN_OWNER, UUID.randomUUID(), real.location(),
								real.placedAt(), OwnershipStore.Origin.CREATED, real.at()));
						MinecraftServer server = helper.getLevel().getServer();
						server.saveEverything(true, true, true); // flushed: the files are on disk now
						manager().readBackNow(); // the read-back of that save (synchronous variant)
						check(helper, helper.getBlockEntity(s1.above(), DeviceHostBlockEntity.class).placementClaim().isEmpty(),
								"matching snapshot on disk: claim dropped");
						check(helper, record(good.get()).ownership() == OwnershipState.KNOWN_OWNER, "still owned");
						check(helper, helper.getBlockEntity(s2.above(), DeviceHostBlockEntity.class).placementClaim().isPresent(),
								"mismatch: claim kept as evidence");
						check(helper, record(bad.get()).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "mismatch: unknown");
						check(helper, store.openConflicts(bad.get()).stream().anyMatch(e -> e.reason() == OwnershipStore.Reason.CONFIRMATION_MISMATCH),
								"mismatch recorded: " + store.conflicts(bad.get()));
					} finally {
						leave(helper, alice.get());
					}
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ operator resolution

	/** resolve is refused until the operator has run show; then the device becomes the named player's. */
	@GameTest(maxTicks = 60)
	public void resolutionNeedsInspectionFirst(GameTestHelper helper) {
		BlockPos original = new BlockPos(1, 2, 1);
		BlockPos copyAt = new BlockPos(5, 2, 5);
		UUID alice = UUID.randomUUID();
		helper.setBlock(original, EnergyContent.BATTERY);
		helper.getBlockEntity(original, DeviceHostBlockEntity.class).setPendingOwner(alice);
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> c = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, original, a))
				.thenExecute(() -> {
					// an orphan reclaimed elsewhere: unknown with an open conflict to inspect
					manager().registry().markOrphaned(a.get(), OrphanReason.HOST_MISSING);
					command(helper, clone(helper, original, copyAt));
				})
				.thenWaitUntil(bound(helper, copyAt, c))
				.thenExecute(() -> {
					check(helper, record(c.get()).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "unknown");
					command(helper, "nextech device ownership resolve " + c.get() + " owner " + alice + " confirm");
					check(helper, record(c.get()).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "refused before show");
					command(helper, "nextech device ownership show " + c.get());
					command(helper, "nextech device ownership resolve " + c.get() + " owner " + alice);
					check(helper, record(c.get()).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "a dry run without confirm changes nothing");
					command(helper, "nextech device ownership resolve " + c.get() + " owner " + alice + " confirm");
					DeviceRecord rec = record(c.get());
					check(helper, rec.ownership() == OwnershipState.KNOWN_OWNER && rec.owner().equals(Optional.of(alice)), "resolved: " + rec);
					check(helper, manager().states().ownership().openConflicts(c.get()).isEmpty(), "conflict closed");
					command(helper, "nextech device ownership resolve " + c.get() + " unowned confirm");
					check(helper, record(c.get()).ownership() == OwnershipState.KNOWN_OWNER, "a known state is never re-resolved");
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ owner checks, all device types (§8.8)

	/**
	 * For a laptop, a server, a router and a battery: the owner may configure while ownership is known;
	 * once unknown, existing owner checks see no owner (as for an ownerless device today).
	 */
	@GameTest(maxTicks = 60)
	public void unknownOwnershipLooksOwnerlessToExistingOwnerChecks(GameTestHelper helper) {
		Block[] blocks = {NetworkContent.LAPTOP, NetworkContent.SERVER, NetworkContent.ROUTER, EnergyContent.BATTERY};
		BlockPos[] at = {new BlockPos(1, 2, 1), new BlockPos(3, 2, 1), new BlockPos(5, 2, 1), new BlockPos(1, 2, 4)};
		UUID alice = UUID.randomUUID();
		helper.setBlock(new BlockPos(5, 1, 1), Blocks.STONE);
		for (int i = 0; i < blocks.length; i++) {
			helper.setBlock(at[i], blocks[i]);
			helper.getBlockEntity(at[i], DeviceHostBlockEntity.class).setPendingOwner(alice);
		}
		java.util.List<AtomicReference<DeviceId>> ids = new java.util.ArrayList<>();
		var seq = helper.startSequence();
		for (int i = 0; i < blocks.length; i++) {
			AtomicReference<DeviceId> ref = new AtomicReference<>();
			ids.add(ref);
			seq = seq.thenWaitUntil(bound(helper, at[i], ref));
		}
		seq.thenExecute(() -> {
			Automations automations = Automations.get().orElseThrow();
			for (AtomicReference<DeviceId> id : ids) {
				DeviceInfo info = manager().find(id.get()).orElseThrow();
				check(helper, automations.mayConfigure(alice, "alice", info), "owner may configure " + info.typeId());
				manager().registry().setOwnership(id.get(), OwnershipState.OWNERSHIP_UNKNOWN, null);
				DeviceInfo unknown = manager().find(id.get()).orElseThrow();
				check(helper, unknown.owner().isEmpty(), "unknown has no owner for existing code: " + unknown.typeId());
				check(helper, !automations.mayConfigure(alice, "alice", unknown), "former owner may no longer configure " + unknown.typeId());
			}
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ hardening (phase 2)

	/** Collects what a command source is told. */
	private static net.minecraft.commands.CommandSourceStack capturing(MinecraftServer server, java.util.List<String> out) {
		net.minecraft.commands.CommandSource sink = new net.minecraft.commands.CommandSource() {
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
		return server.createCommandSourceStack().withSource(sink);
	}

	private static java.util.List<String> run(GameTestHelper helper, String command) {
		java.util.List<String> out = new java.util.ArrayList<>();
		MinecraftServer server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(capturing(server, out), command);
		return out;
	}

	/** A structure template copy of a player-placed device: a copied identity loaded from block data, so OWNERSHIP_UNKNOWN. */
	@GameTest(maxTicks = 60)
	public void structureTemplateCopyIsUnknown(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		helper.setBlock(support, Blocks.STONE);
		BlockPos copyAt = new BlockPos(5, 2, 5);
		AtomicReference<ServerPlayer> alice = new AtomicReference<>();
		AtomicReference<DeviceId> original = new AtomicReference<>();
		AtomicReference<DeviceId> copy = new AtomicReference<>();
		java.util.concurrent.atomic.AtomicBoolean hadClaim = new java.util.concurrent.atomic.AtomicBoolean();
		helper.startSequence()
				.thenExecute(() -> {
					alice.set(player(helper, "alice"));
					alice.get().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.BATTERY.asItem()));
					check(helper, placeOnTop(helper, alice.get(), support), "placed");
				})
				.thenWaitUntil(bound(helper, support.above(), original))
				.thenExecute(() -> {
					// another test's flushed save may already have confirmed (and dropped) the original's claim
					hadClaim.set(helper.getBlockEntity(support.above(), DeviceHostBlockEntity.class).placementClaim().isPresent());
					net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template =
							new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate();
					template.fillFromWorld(helper.getLevel(), helper.absolutePos(support.above()), new net.minecraft.core.Vec3i(1, 1, 1), false, java.util.List.of());
					BlockPos dest = helper.absolutePos(copyAt);
					template.placeInWorld(helper.getLevel(), dest, dest,
							new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings(), helper.getLevel().getRandom(), Block.UPDATE_ALL);
				})
				.thenWaitUntil(() -> {
					bound(helper, copyAt, copy).run();
					check(helper, !copy.get().equals(original.get()), "copy not reconciled yet");
				})
				.thenExecute(() -> {
					try {
						check(helper, record(copy.get()).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "structure copy unknown: " + record(copy.get()));
						boolean evidence = manager().states().ownership().openConflicts(copy.get()).stream()
								.anyMatch(e -> e.reason() == OwnershipStore.Reason.COPY_REASSIGNED && e.claim() != null);
						check(helper, evidence == hadClaim.get(), "copied claim kept as evidence exactly when the copy carried one ("
								+ hadClaim.get() + "): " + manager().states().ownership().conflicts(copy.get()));
						check(helper, helper.getBlockEntity(copyAt, DeviceHostBlockEntity.class).placementClaim().isEmpty(), "no claim on the copy");
						check(helper, record(original.get()).ownership() == OwnershipState.KNOWN_OWNER, "original unchanged");
					} finally {
						leave(helper, alice.get());
					}
				})
				.thenSucceed();
	}

	/**
	 * /nextech device ownership list (unknown, conflicts, quarantined) and resolve-area: dry run changes
	 * nothing, confirm resolves at most 256 records, devices with open conflicts are skipped. Uses
	 * synthetic registry records far away (records only, no blocks) and removes them afterwards.
	 */
	@GameTest(maxTicks = 40)
	public void listAndResolveAreaAreBoundedAndSkipConflicts(GameTestHelper helper) {
		helper.startSequence().thenExecute(() -> {
			DeviceManager m = manager();
			dev.nextech.api.id.NamespacedId type = dev.nextech.mod.content.energy.EnergyDeviceTypes.BATTERY.id();
			dev.nextech.api.id.NamespacedId dim = dev.nextech.mod.platform.Ids.fromMc(helper.getLevel().dimension().location());
			java.util.List<dev.nextech.api.device.DeviceLocation> where = new java.util.ArrayList<>();
			java.util.List<DeviceId> ids = new java.util.ArrayList<>();
			int baseX = 2_000_000 + helper.getLevel().getRandom().nextInt(100_000);
			for (int i = 0; i < 300; i++) {
				dev.nextech.api.device.DeviceLocation l = new dev.nextech.api.device.DeviceLocation(dim, baseX + i, 70, 0);
				DeviceId id = m.registry().reconcileHost(new dev.nextech.core.device.HostReport(new DeviceId(UUID.randomUUID()), type, l, null)).record().id();
				where.add(l);
				ids.add(id);
			}
			try {
				for (DeviceId id : ids) {
					check(helper, record(id).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "synthetic record unknown");
				}
				OwnershipStore store = m.states().ownership();
				for (int i = 0; i < 3; i++) {
					store.addConflict(ids.get(i * 100), where.get(i * 100), OwnershipStore.Reason.EVIDENCE_DISAGREES, "test", null, null, null, 1);
				}
				java.util.List<String> unknown = run(helper, "nextech device ownership list unknown");
				check(helper, unknown.get(0).startsWith("Ownership unknown: ") && unknown.size() <= 1 + OwnershipCommandsPage.PAGE, "paged list: " + unknown.get(0));
				int total = Integer.parseInt(unknown.get(0).replaceAll("Ownership unknown: (\\d+).*", "$1"));
				check(helper, total >= 300, "lists every unknown record: " + total);
				java.util.List<String> conflicts = run(helper, "nextech device ownership list conflicts");
				String all = String.join("\n", conflicts);
				int pages = Integer.parseInt(conflicts.get(0).replaceAll(".*/(\\d+)\\)$", "$1"));
				for (int p = 2; p <= pages; p++) {
					all += "\n" + String.join("\n", run(helper, "nextech device ownership list conflicts " + p));
				}
				for (int i = 0; i < 3; i++) {
					check(helper, all.contains(ids.get(i * 100).toString()), "conflict listed: " + ids.get(i * 100));
				}
				check(helper, run(helper, "nextech device ownership list quarantined").get(0).startsWith("Ownership quarantined: "), "quarantined list");
				String box = baseX + " 0 0 " + (baseX + 299) + " 200 0";
				java.util.List<String> dry = run(helper, "nextech device ownership resolve-area " + box + " unowned");
				check(helper, dry.get(0).startsWith("Would resolve 256 device(s)") && dry.get(0).contains("3 with conflicts skipped"), "dry run: " + dry.get(0));
				check(helper, ids.stream().allMatch(id -> record(id).ownership() == OwnershipState.OWNERSHIP_UNKNOWN), "a dry run changes nothing");
				run(helper, "nextech device ownership resolve-area " + box + " unowned confirm");
				long resolved = ids.stream().filter(id -> record(id).ownership() == OwnershipState.KNOWN_UNOWNED).count();
				check(helper, resolved == 256, "exactly 256 resolved, got " + resolved);
				for (int i = 0; i < 3; i++) {
					check(helper, record(ids.get(i * 100)).ownership() == OwnershipState.OWNERSHIP_UNKNOWN, "conflicted device skipped");
				}
			} finally {
				for (int i = 0; i < ids.size(); i++) {
					m.registry().remove(ids.get(i), where.get(i));
				}
			}
		}).thenSucceed();
	}

	/** The page size of the ownership list command (mirrors OwnershipCommands.PAGE, package-private there). */
	private static final class OwnershipCommandsPage {
		static final int PAGE = 20;
	}

	/**
	 * Owner-based matching (Site, which the laptop apps and EnergySurvey use): an unknown device never
	 * matches, an unknown laptop matches nothing but itself, absent owners never prove shared
	 * ownership; known-owner and known-unowned matching are kept.
	 */
	@GameTest(maxTicks = 60)
	public void unknownOwnershipNeverMatchesInTheSite(GameTestHelper helper) {
		BlockPos laptopAt = new BlockPos(1, 2, 1);
		BlockPos routerAt = new BlockPos(4, 2, 1);
		BlockPos batteryAt = new BlockPos(1, 2, 4);
		UUID alice = UUID.randomUUID();
		helper.setBlock(new BlockPos(4, 1, 1), Blocks.STONE);
		helper.setBlock(laptopAt, NetworkContent.LAPTOP);
		helper.setBlock(routerAt, NetworkContent.ROUTER);
		helper.setBlock(batteryAt, EnergyContent.BATTERY);
		for (BlockPos p : new BlockPos[] {laptopAt, routerAt, batteryAt}) {
			helper.getBlockEntity(p, DeviceHostBlockEntity.class).setPendingOwner(alice);
		}
		AtomicReference<DeviceId> laptop = new AtomicReference<>();
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<DeviceId> battery = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, laptopAt, laptop))
				.thenWaitUntil(bound(helper, routerAt, router))
				.thenWaitUntil(bound(helper, batteryAt, battery))
				.thenExecute(() -> {
					DeviceHostBlockEntity host = helper.getBlockEntity(laptopAt, DeviceHostBlockEntity.class);
					var reg = manager().registry();
					java.util.function.Supplier<java.util.Set<DeviceId>> site = () -> dev.nextech.mod.laptop.Site.devices(host).stream()
							.map(DeviceInfo::id).collect(java.util.stream.Collectors.toSet());
					check(helper, site.get().containsAll(java.util.List.of(laptop.get(), router.get(), battery.get())), "same known owner matches");
					reg.setOwnership(router.get(), OwnershipState.OWNERSHIP_UNKNOWN, null);
					check(helper, !site.get().contains(router.get()), "an unknown device never matches a known owner");
					check(helper, !dev.nextech.mod.laptop.EnergySurvey.of(host).visible(router.get()), "EnergySurvey: unknown router not visible");
					check(helper, dev.nextech.mod.laptop.EnergySurvey.of(host).visible(battery.get()), "EnergySurvey: own battery visible");
					reg.setOwnership(laptop.get(), OwnershipState.OWNERSHIP_UNKNOWN, null);
					reg.setOwnership(battery.get(), OwnershipState.OWNERSHIP_UNKNOWN, null);
					check(helper, site.get().equals(java.util.Set.of(laptop.get())), "an unknown laptop matches nothing but itself: " + site.get());
					check(helper, !dev.nextech.mod.laptop.EnergySurvey.of(host).visible(battery.get()), "absent owners are not shared ownership");
					reg.setOwnership(laptop.get(), OwnershipState.KNOWN_UNOWNED, null);
					reg.setOwnership(router.get(), OwnershipState.KNOWN_UNOWNED, null);
					java.util.Set<DeviceId> unowned = site.get();
					check(helper, unowned.contains(router.get()) && !unowned.contains(battery.get()),
							"known-unowned matches known-unowned only, never unknown: " + unowned);
				})
				.thenSucceed();
	}

	/**
	 * The real asynchronous read-back (BEFORE_SAVE → IO pool → server thread): after two flushed saves
	 * (the second one's read-back sees the first one's file) the claim is dropped without any
	 * synchronous call; the server thread never waits.
	 */
	@GameTest(maxTicks = 200)
	public void asynchronousReadBackConfirmsAClaim(GameTestHelper helper) {
		BlockPos support = new BlockPos(2, 1, 2);
		helper.setBlock(support, Blocks.STONE);
		AtomicReference<ServerPlayer> alice = new AtomicReference<>();
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.startSequence()
				.thenExecute(() -> {
					alice.set(player(helper, "alice"));
					alice.get().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.BATTERY.asItem()));
					check(helper, placeOnTop(helper, alice.get(), support), "placed");
				})
				.thenWaitUntil(bound(helper, support.above(), id))
				.thenExecute(() -> {
					leave(helper, alice.get());
					// no "claim still present" check here: GameTests run in parallel, and another test's saves or
					// synchronous read-back may already have confirmed this claim (the same production logic)
					MinecraftServer server = helper.getLevel().getServer();
					server.saveEverything(true, true, true); // writes the snapshot; its read-back saw the older file
					server.saveEverything(true, true, true); // this read-back sees the file just written
				})
				.thenWaitUntil(() -> check(helper,
						helper.getBlockEntity(support.above(), DeviceHostBlockEntity.class).placementClaim().isEmpty(),
						"waiting for the asynchronous read-back"))
				.thenExecute(() -> check(helper, record(id.get()).ownership() == OwnershipState.KNOWN_OWNER, "still owned"))
				.thenSucceed();
	}
}
