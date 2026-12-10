package dev.nextech.mod.device;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.device.DeviceId;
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
	/** Current host data version. */
	public static final int HOST_VERSION = 1;

	@Nullable
	private DeviceId deviceId;
	@Nullable
	private UUID pendingOwner;
	private CapabilityContainer capabilities = CapabilityContainer.EMPTY;
	@Nullable
	private HostBinding binding;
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
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
	}

	/**
	 * Called on the server after the host was bound to an identity.
	 *
	 * @param id        the bound id
	 * @param idChanged whether the stored id changed
	 */
	protected void onBound(DeviceId id, boolean idChanged) {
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
	 * Records who placed the block; used if a new device record is created.
	 *
	 * @param owner the placing player
	 */
	public void setPendingOwner(@Nullable UUID owner) {
		this.pendingOwner = owner;
	}

	/** Binds the host to an id. Called by {@link DeviceManager} only. */
	void bind(DeviceId id, boolean idChanged, long serial) {
		this.deviceId = id;
		this.pendingOwner = null;
		SimpleCapabilityContainer.Builder builder = SimpleCapabilityContainer.builder(deviceType());
		buildCapabilities(builder);
		this.capabilities = builder.build();
		this.binding = new HostBinding(this.capabilities, serial);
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
