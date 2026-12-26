package dev.nextech.mod.device;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.PlacementClaim;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.DeviceType;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Base class for block entities that host a NexTech device.
 *
 * <p>The block entity stores only the device id ({@code nextech:device_id}) and a host schema
 * version. Identity decisions are made by {@link DeviceManager} at the end of the server tick
 * in which the host entered a level or received data (deferred, because commands such as
 * {@code /clone} apply block-entity data after placing the block).
 *
 * <p>Subclasses provide the {@link DeviceType} and their capabilities.
 */
public abstract class DeviceHostBlockEntity extends BlockEntity {
	/** NBT key of the device id. */
	public static final String KEY_DEVICE_ID = "nextech:device_id";
	/** NBT key of the host data version. */
	public static final String KEY_HOST_VERSION = "nextech:host_version";
	/** Update-tag key carrying the registry status to clients. */
	public static final String KEY_CLIENT_STATUS = "nextech:status";
	/** NBT key of the placement claim (docs/BATTERY_BANKS.md §8.3), kept until confirmed on disk. */
	public static final String KEY_PLACEMENT_CLAIM = "nextech:placement_claim";
	/** Current host data version. */
	public static final int HOST_VERSION = 1;

	@Nullable
	private DeviceId deviceId;
	@Nullable
	private UUID pendingOwner;
	@Nullable
	private PlacementClaim placementClaim;
	/** A stored claim that did not decode: kept verbatim as evidence, never trusted. */
	@Nullable
	private CompoundTag malformedClaim;
	private CapabilityContainer capabilities = CapabilityContainer.EMPTY;
	@Nullable
	private HostBinding binding;
	/** The id of the last binding, kept when it ends: under it the power grid knows this host. */
	@Nullable
	private DeviceId boundId;
	@Nullable
	private String clientStatus;

	protected DeviceHostBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state);
	}

	/**
	 * Returns the device type hosted by this block entity. Must be registered.
	 *
	 * @return the device type
	 */
	public abstract DeviceType deviceType();

	/**
	 * Adds this device's capabilities. Called each time the device becomes active.
	 *
	 * @param builder the builder; only capabilities declared by {@link #deviceType()} are accepted
	 */
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
	}

	/**
	 * Called on the server after the host was bound to an identity.
	 *
	 * @param id        the bound id
	 * @param idChanged whether the stored id changed
	 */
	protected void onBound(DeviceId id, boolean idChanged) {
	}

	/**
	 * Asked when the block is removed: the ticket under which the device is kept, stowed, for the item that
	 * drops from it. By default a removed block's device is deleted.
	 *
	 * @return the ticket, or {@code null}
	 */
	@Nullable
	@ApiStatus.Internal
	protected UUID stowOnRemoval() {
		return null;
	}

	/** @return whether an item with the ticket of {@link #stowOnRemoval} was made in this removal */
	@ApiStatus.Internal
	protected boolean stowItemMade() {
		return false;
	}

	/** @return the stow ticket this host was last placed with, or {@code null} */
	@Nullable
	@ApiStatus.Internal
	protected UUID stowTicket() {
		return null;
	}

	/**
	 * The stowed device a freshly placed host asks for; answered once, before its first binding.
	 *
	 * @return the id, or {@code null} for an ordinary new device
	 */
	@Nullable
	@ApiStatus.Internal
	protected DeviceId requestedDevice() {
		return null;
	}

	/**
	 * Told the answer to {@link #requestedDevice}.
	 *
	 * @param restored whether this host is that device now; otherwise it becomes a new one
	 */
	@ApiStatus.Internal
	protected void requestAnswered(boolean restored) {
	}

	// ------------------------------------------------------------------ identity (server)

	/**
	 * Returns the id this host holds.
	 *
	 * @return the id, or empty before the first binding
	 */
	public Optional<DeviceId> deviceId() {
		return Optional.ofNullable(deviceId);
	}

	/**
	 * Returns the live capabilities. Empty unless the device is active (server only).
	 *
	 * @return the capabilities
	 */
	public CapabilityContainer capabilities() {
		return capabilities;
	}

	/** The current binding (M5.2), null while unbound. Called by {@link DeviceManager} only. */
	@Nullable
	final HostBinding binding() {
		return binding;
	}

	@Nullable
	UUID pendingOwner() {
		return pendingOwner;
	}

	/**
	 * Records who placed the block; used if a new device record is created (in memory only; a
	 * player placement through an item also saves a {@link PlacementClaim}).
	 *
	 * @param owner the placing player
	 */
	public void setPendingOwner(@Nullable UUID owner) {
		this.pendingOwner = owner;
	}

	/**
	 * Prepares an item placement (§8.3 rule 6): drops any device id and placement claim copied into
	 * this block entity from the item, so the host binds as a new device with a fresh id, and
	 * records the placing real player (or nobody) and the new claim.
	 *
	 * @param realPlayer the placing real player, or {@code null} (non-player placer, fake player)
	 * @param claim      the new claim, or {@code null}
	 */
	@ApiStatus.Internal
	public void prepareItemPlacement(@Nullable UUID realPlayer, @Nullable PlacementClaim claim) {
		if (binding != null) {
			return; // already bound: not a fresh placement
		}
		this.deviceId = null;
		this.pendingOwner = realPlayer;
		this.placementClaim = claim;
		this.malformedClaim = null;
		setChanged();
	}

	/** @return the placement claim this host holds */
	@ApiStatus.Internal
	public Optional<PlacementClaim> placementClaim() {
		return Optional.ofNullable(placementClaim);
	}

	/** @return the stored claim that failed to decode (evidence only), if any */
	@ApiStatus.Internal
	public Optional<CompoundTag> malformedPlacementClaim() {
		return Optional.ofNullable(malformedClaim == null ? null : malformedClaim.copy());
	}

	/**
	 * Binds the held claim to the device id it now belongs to.
	 *
	 * @param id the device id
	 */
	void bindPlacementClaim(DeviceId id) {
		if (placementClaim != null && placementClaim.id() == null) {
			placementClaim = placementClaim.boundTo(id);
			setChanged();
		}
	}

	/** Drops the claim (confirmed on disk, superseded by an operator, or copied onto a new identity). */
	void dropPlacementClaim() {
		if (placementClaim != null || malformedClaim != null) {
			placementClaim = null;
			malformedClaim = null;
			setChanged();
		}
	}

	/**
	 * Encodes a claim as stored in block-entity data ({@link PlacementClaimNbt}).
	 *
	 * @param claim the claim
	 * @return the tag
	 */
	@ApiStatus.Internal
	public static CompoundTag encodeClaim(PlacementClaim claim) {
		return PlacementClaimNbt.encode(claim);
	}

	/** Makes a fresh host claim a stowed device. Called by {@link DeviceManager} only. */
	void claimDevice(DeviceId id) {
		this.deviceId = id;
	}

	/** Binds the host to an id. Called by {@link DeviceManager} only. */
	void bind(DeviceId id, boolean idChanged, long serial) {
		this.deviceId = id;
		this.pendingOwner = null;
		SimpleCapabilityContainer.Builder builder = SimpleCapabilityContainer.builder(deviceType());
		buildCapabilities(builder);
		this.capabilities = builder.build();
		this.binding = new HostBinding(this.capabilities, serial);
		this.boundId = id;
		if (idChanged) {
			setChanged();
		}
		syncToClients();
		onBound(id, idChanged);
	}

	/** Drops live capabilities. Called by {@link DeviceManager} only. */
	void unbind() {
		this.capabilities = CapabilityContainer.EMPTY;
		this.binding = null;
	}

	/** Sends the block entity's update tag to tracking clients. */
	protected void syncToClients() {
		if (level != null && !level.isClientSide()) {
			BlockState state = getBlockState();
			level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
		}
	}

	// ------------------------------------------------------------------ vanilla hooks

	@Override
	public void setLevel(Level level) {
		super.setLevel(level);
		if (!level.isClientSide()) {
			NexTechRuntime.queueHost(this);
		}
	}

	/** However it goes, broken, replaced or unloaded: the power grid hears of it, so it need not look at every device every tick. */
	@Override
	public void setRemoved() {
		super.setRemoved();
		if (boundId != null && level != null && !level.isClientSide()) {
			NexTechRuntime.energy().ifPresent(e -> e.markDirty(boundId));
		}
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		Optional<String> stored = input.getString(KEY_DEVICE_ID);
		DeviceId loaded = null;
		if (stored.isPresent()) {
			try {
				loaded = DeviceId.parse(stored.get());
			} catch (IllegalArgumentException e) {
				NexTechLog.DEVICES.warn("Host at {} has an invalid device id '{}'; it will be treated as a new device", worldPosition, stored.get());
			}
		}
		this.deviceId = loaded;
		this.placementClaim = null;
		this.malformedClaim = null;
		input.read(KEY_PLACEMENT_CLAIM, CompoundTag.CODEC).ifPresent(tag -> {
			try {
				this.placementClaim = PlacementClaimNbt.decode(tag);
			} catch (RuntimeException e) {
				this.malformedClaim = tag.copy();
				NexTechLog.DEVICES.warn("Host at {} has a malformed placement claim ({}); kept as evidence, never trusted", worldPosition, e.getMessage());
			}
		});
		this.clientStatus = input.getString(KEY_CLIENT_STATUS).orElse(null);
		if (level != null && !level.isClientSide()) {
			// Data replaced after placement (for example /clone): re-check identity this tick.
			NexTechRuntime.queueHost(this);
		}
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		if (deviceId != null) {
			output.putString(KEY_DEVICE_ID, deviceId.toString());
		}
		if (placementClaim != null) {
			output.store(KEY_PLACEMENT_CLAIM, CompoundTag.CODEC, encodeClaim(placementClaim));
		} else if (malformedClaim != null) {
			output.store(KEY_PLACEMENT_CLAIM, CompoundTag.CODEC, malformedClaim);
		}
		output.putInt(KEY_HOST_VERSION, HOST_VERSION);
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		if (level != null && !level.isClientSide()) {
			NexTechRuntime.hostRemoved(this);
		}
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		CompoundTag tag = new CompoundTag();
		if (deviceId != null) {
			tag.putString(KEY_DEVICE_ID, deviceId.toString());
		}
		NexTechRuntime.status(this).ifPresent(status -> tag.putString(KEY_CLIENT_STATUS, status.name()));
		return tag;
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}

	// ------------------------------------------------------------------ client mirror

	/**
	 * Returns the id last received from the server (client side).
	 *
	 * @return the id
	 */
	public Optional<DeviceId> clientDeviceId() {
		return Optional.ofNullable(deviceId);
	}

	/**
	 * Returns the status last received from the server (client side).
	 *
	 * @return the status
	 */
	public Optional<DeviceStatus> clientStatus() {
		if (clientStatus == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(DeviceStatus.valueOf(clientStatus));
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}
}
