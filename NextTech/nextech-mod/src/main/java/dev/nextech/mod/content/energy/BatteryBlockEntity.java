package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.api.device.DeviceId;
import java.util.Optional;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.state.DeviceStateSpec;
import dev.nextech.mod.energy.EnergyMirrorHost;
import dev.nextech.mod.energy.EnergyStorageState;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Host of the battery. Its {@link SimpleEnergyStorage} is owned by the energy world, keyed by the
 * device UUID, and persisted through the device state store under {@link #STATE}. The block entity
 * stores nothing but the id: the charge is never written to block-entity NBT.
 */
public final class BatteryBlockEntity extends EnergyDeviceBlockEntity implements EnergyMirrorHost {
	/** Capacity in FE. */
	public static final long CAPACITY = 100_000;
	/** Charge and discharge rate in FE/t (network side). */
	public static final long RATE = 512;
	/** Persistent state spec (stored energy and charge remainder). */
	public static final DeviceStateSpec<EnergyStorageState> STATE = EnergyStorageState.spec(EnergyDeviceTypes.BATTERY.id());

	/** Block-entity NBT key of the claim reference (docs/BATTERY_BANKS.md §3.3). */
	static final String KEY_CLAIM_REF = "nextech_claim_ref";

	/** The claim this cell was placed from or last issued; kept permanently. */
	private java.util.UUID claimRef;
	/** A claim reference that did not parse: kept as evidence, never redeemed. */
	private String malformedClaimRef;
	/** Whether the malformed reference was reported since it was loaded. */
	private boolean malformedReported;
	/** The claim issued by the current removal, so every drop of one removal carries the same claim. */
	private BatteryClaim issuedNow;
	/** Overworld game time {@link #issuedNow} was issued at: one removal's drops are rolled within one tick. */
	private long issuedTick = Long.MIN_VALUE;
	/** Whether {@link #issuedNow} still waits for this block entity's removal (rolled before removal). */
	private boolean pendingCommit;
	/** Who placed this cell from a claimed item (in memory only), told if the claim fails. */
	private java.util.UUID placer;
	/** The owner captured before removal, for the claim record. */
	private java.util.UUID ownerAtRemoval;

	public BatteryBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.BATTERY_BLOCK_ENTITY, pos, state);
	}

	/** @return the claim reference this cell holds */
	public Optional<java.util.UUID> claimRef() {
		return Optional.ofNullable(claimRef);
	}

	/**
	 * Takes the claim reference from a placed item (§3.3), before the cell first binds. The item's
	 * display snapshot is ignored: only the claim id is kept.
	 *
	 * @param claim  the item's claim component, or null for a plain battery
	 * @param player the placing player, or null
	 */
	public void prepareClaimPlacement(@org.jetbrains.annotations.Nullable BatteryClaim claim, @org.jetbrains.annotations.Nullable java.util.UUID player) {
		if (claim == null) {
			return; // a plain battery: whatever was copied into the block entity stays (nothing, normally)
		}
		this.claimRef = claim.claim();
		this.malformedClaimRef = null;
		this.issuedNow = null;
		this.placer = player;
		setChanged();
	}

	/**
	 * The claim component for a drop of this cell (the {@code nextech:battery_claim} loot function).
	 * The first drop of a removal takes the charge and mode into a new ISSUED claim; later drops of the
	 * same removal get the same claim. A cell broken before it ever bound passes its existing claim on
	 * without issuing. An empty cell in normal mode gives none: it drops the plain item.
	 *
	 * @return the component, or empty for a plain battery
	 */
	public Optional<BatteryClaim> claimForDrop() {
		if (!(level instanceof net.minecraft.server.level.ServerLevel server)) {
			return Optional.empty();
		}
		long tick = server.getServer().overworld().getGameTime();
		if (issuedNow != null && issuedTick == tick) {
			return Optional.of(issuedNow);
		}
		issuedNow = null;
		pendingCommit = false;
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		Optional<DeviceId> id = deviceId();
		if (id.isEmpty() || world.isEmpty()) {
			// never bound since it was placed: hand its unredeemed claim on unchanged
			if (claimRef == null) {
				return Optional.empty();
			}
			Optional<dev.nextech.mod.device.state.BatteryClaims.Claim> known = NexTechRuntime.devices().flatMap(d -> d.states().claims().get(claimRef));
			issuedTick = tick;
			issuedNow = new BatteryClaim(claimRef, known.map(dev.nextech.mod.device.state.BatteryClaims.Claim::stored).orElse(0L),
					known.map(dev.nextech.mod.device.state.BatteryClaims.Claim::mode).orElse(StorageMode.BOTH));
			return Optional.of(issuedNow);
		}
		Optional<EnergyStorageState> seen = world.get().peekForClaim(id.get(), STATE);
		if (seen.isEmpty()) {
			return Optional.empty();
		}
		issuedTick = tick;
		issuedNow = new BatteryClaim(java.util.UUID.randomUUID(), seen.get().stored(), seen.get().mode());
		if (isRemoved()) {
			commitClaim(server); // a player break: the block was removed before its drops were rolled
		} else {
			// an explosion or Level.destroyBlock rolls the drops before removing the block; a loot preview
			// (/loot … mine) removes nothing. Commit only when this block entity is removed in this tick.
			pendingCommit = true;
		}
		return Optional.of(issuedNow);
	}

	/** Takes the charge into the claim {@link #issuedNow} names (§3.3: one step in F). */
	private void commitClaim(net.minecraft.server.level.ServerLevel server) {
		pendingCommit = false;
		Optional<DeviceId> id = deviceId();
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		if (id.isEmpty() || world.isEmpty()) {
			return;
		}
		java.util.UUID owner = ownerAtRemoval != null ? ownerAtRemoval : NexTechRuntime.devices().flatMap(d -> d.find(id.get()))
				.flatMap(dev.nextech.api.device.DeviceInfo::owner).orElse(null);
		Optional<EnergyStorageState> taken = world.get().takeForClaim(id.get(), STATE);
		if (taken.isEmpty()) {
			return; // nothing left to take (emptied since the roll): the item's claim stays unknown and places empty
		}
		EnergyStorageState state = taken.get();
		java.util.UUID claimId = issuedNow.claim();
		dev.nextech.api.device.DeviceLocation location = dev.nextech.mod.platform.Ids.location(server.dimension(), worldPosition);
		NexTechRuntime.devices().orElseThrow().states().claims().issue(new dev.nextech.mod.device.state.BatteryClaims.Claim(claimId,
				dev.nextech.mod.device.state.BatteryClaims.State.ISSUED, state.stored(), state.remainder(), state.mode(),
				EnergyDeviceTypes.BATTERY.id(), id.get(), location, owner, server.getServer().overworld().getGameTime(), null, null, null));
		dev.nextech.mod.NexTechLog.ENERGY.info("Battery {} at {}: {} FE ({}) taken into claim {}", id.get(), location, state.stored(),
				label(state.mode()), claimId);
		claimRef = claimId;
		setChanged();
	}

	@Override
	protected void onBound(DeviceId id, boolean idChanged) {
		super.onBound(id, idChanged);
		if (!(level instanceof net.minecraft.server.level.ServerLevel server)) {
			return;
		}
		if (malformedClaimRef != null) {
			if (malformedReported) {
				return;
			}
			malformedReported = true;
			dev.nextech.mod.NexTechLog.ENERGY.warn("Battery {} at {} has a malformed charge claim '{}'; placed empty", id, worldPosition, malformedClaimRef);
			tell(server, "Malformed battery charge claim; placed empty");
			return; // the raw reference stays in the block-entity data as evidence; it is never redeemed
		}
		if (claimRef == null) {
			return;
		}
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		if (world.isEmpty()) {
			return;
		}
		dev.nextech.api.device.DeviceLocation location = dev.nextech.mod.platform.Ids.location(server.dimension(), worldPosition);
		switch (world.get().redeemClaim(id, claimRef, location, STATE)) {
			case REDEEMED -> {
				dev.nextech.mod.NexTechLog.ENERGY.info("Battery {} at {} redeemed claim {}", id, location, claimRef);
				comparators.update(this, signal());
			}
			case ALREADY_THIS -> {
			}
			case ALREADY_OTHER -> {
				dev.nextech.mod.NexTechLog.ENERGY.info("Battery {} at {}: claim {} was already redeemed; placed empty", id, location, claimRef);
				tell(server, "This battery's charge was already claimed");
			}
			case UNKNOWN -> {
				dev.nextech.mod.NexTechLog.ENERGY.warn("Battery {} at {}: unknown claim {}; placed empty", id, location, claimRef);
				tell(server, "Unknown battery charge claim; placed empty");
			}
		}
		placer = null;
	}

	private void tell(net.minecraft.server.level.ServerLevel server, String message) {
		if (placer != null) {
			net.minecraft.server.level.ServerPlayer player = server.getServer().getPlayerList().getPlayer(placer);
			if (player != null) {
				player.displayClientMessage(net.minecraft.network.chat.Component.literal(message), true);
			}
		}
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		// the record goes with the removal; keep its owner for a claim the drop may issue
		deviceId().ifPresent(id -> ownerAtRemoval = NexTechRuntime.devices().flatMap(d -> d.find(id))
				.flatMap(dev.nextech.api.device.DeviceInfo::owner).orElse(null));
		if (pendingCommit && level instanceof net.minecraft.server.level.ServerLevel server
				&& issuedTick == server.getServer().overworld().getGameTime()) {
			commitClaim(server); // drops rolled earlier in this tick (explosion, destroyBlock): now really removed
		}
		pendingCommit = false;
		super.preRemoveSideEffects(pos, state);
	}

	@Override
	protected void loadAdditional(net.minecraft.world.level.storage.ValueInput input) {
		super.loadAdditional(input);
		this.claimRef = null;
		this.malformedClaimRef = null;
		this.malformedReported = false;
		input.getString(KEY_CLAIM_REF).ifPresent(raw -> {
			try {
				this.claimRef = java.util.UUID.fromString(raw);
			} catch (IllegalArgumentException e) {
				this.malformedClaimRef = raw;
			}
		});
	}

	@Override
	protected void saveAdditional(net.minecraft.world.level.storage.ValueOutput output) {
		super.saveAdditional(output);
		if (claimRef != null) {
			output.putString(KEY_CLAIM_REF, claimRef.toString());
		} else if (malformedClaimRef != null) {
			output.putString(KEY_CLAIM_REF, malformedClaimRef);
		}
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.BATTERY;
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		NexTechRuntime.energy().ifPresent(world -> deviceId().ifPresent(id ->
				builder.add(NexTechCapabilities.ENERGY_STORAGE, world.storage(id, STATE, () -> new SimpleEnergyStorage(CAPACITY, RATE, RATE)))));
	}

	private final ComparatorOutput comparators = new ComparatorOutput();

	/** @return what it may do now (both, charge only, discharge only, neither); BOTH before it is bound */
	public StorageMode mode() {
		return storage().map(SimpleEnergyStorage::mode).orElse(StorageMode.BOTH);
	}

	/**
	 * Sets what it may do, and stores it at once with its charge (device state). The grid sees it in
	 * the next POWER phase: a storage that may not charge takes nothing, one that may not discharge
	 * gives nothing.
	 *
	 * @param mode the mode
	 * @return whether it changed (false: the same, or not bound yet)
	 */
	public boolean setMode(StorageMode mode) {
		Optional<SimpleEnergyStorage> s = storage();
		Optional<DeviceId> id = deviceId();
		if (s.isEmpty() || id.isEmpty() || s.get().mode() == mode) {
			return false;
		}
		s.get().setMode(mode);
		NexTechRuntime.devices().filter(d -> d.find(id.get()).isPresent())
				.ifPresent(d -> d.states().put(id.get(), STATE, EnergyStorageState.of(s.get())));
		return true;
	}

	private Optional<SimpleEnergyStorage> storage() {
		return capabilities().get(NexTechCapabilities.ENERGY_STORAGE).filter(SimpleEnergyStorage.class::isInstance).map(SimpleEnergyStorage.class::cast);
	}

	/**
	 * A player's name for a mode.
	 *
	 * @param mode the mode
	 * @return "normal", "charge only"…
	 */
	public static String label(StorageMode mode) {
		return switch (mode) {
			case BOTH -> "normal";
			case INPUT_ONLY -> "charge only";
			case OUTPUT_ONLY -> "discharge only";
			case DISABLED -> "off";
		};
	}

	/**
	 * @return a comparator's reading, 0 (empty or not bound) to 15 (full): of the whole bank for a bank
	 *         member (the loaded members of a partly loaded bank), else of this cell
	 */
	public int signal() {
		return NexTechRuntime.energy().flatMap(w -> deviceId().flatMap(w::shownCharge)).map(c -> EnergyDeviceBlock.comparatorSignal(c[0], c[1]))
				.or(() -> capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(s -> EnergyDeviceBlock.comparatorSignal(s.stored(), s.capacity())))
				.orElse(0);
	}

	@Override
	public BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world) {
		// battery-threshold automations are observed per bank by EnergyWorld#tickSync (docs/BATTERY_BANKS.md §9)
		Optional<EnergyWorld.BatteryDisplay> shown = deviceId().flatMap(world::batteryDisplay);
		if (shown.isEmpty()) {
			return current;
		}
		EnergyWorld.BatteryDisplay s = shown.get();
		comparators.update(this, EnergyDeviceBlock.comparatorSignal(s.stored(), s.capacity()));
		return BatteryBlock.display(current, BatteryBlock.level(s.stored(), s.capacity(), s.row(), s.height()), s.joined(), s.fault());
	}
}
