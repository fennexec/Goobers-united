package dev.malady.device;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceDirectory;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.machine.Machine;
import dev.nextech.api.machine.RedstoneMode;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.Optional;
import java.util.UUID;

/** What Malady's devices have in common: energy, the switch, redstone, saving, and telling clients. */
public abstract class DeviceBlockEntity extends DeviceHostBlockEntity implements EnergyConsumer, Machine, DeviceFeatures {
	private static final NamespacedId LAPTOP = NamespacedId.of("nextech", "laptop");
	/** Short gaps in the supply are not shown. */
	private static final int LASTS = 20;

	private boolean enabled = true;
	private RedstoneMode redstone = RedstoneMode.IGNORE;
	private boolean signalled;
	private boolean allowedBefore = true;
	private float share;
	private long suppliedAt = -LASTS;
	private long receivedAt = -LASTS;

	protected DeviceBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state);
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.ENERGY_CONSUMER, this);
		builder.add(NexTechCapabilities.MACHINE, this);
		builder.add(NexTechCapabilities.FEATURES, this);
	}

	// ------------------------------------------------------------------ what a device does

	/** FE it wants each tick while it may run, up to {@link #maxConsumption()}. */
	protected abstract long wanted();

	/** Called in every tick it has energy for; share is the part it got of what it wanted, 0 to 1. */
	protected void work(ServerLevel level, float share) {
	}

	/** Called once a second, with energy or without. */
	protected void second(ServerLevel level) {
	}

	/** Switch or redstone now let it run, or do not any more. */
	protected void switched(ServerLevel level) {
	}

	/** A player uses it with an empty hand, or with something it does not take. */
	protected abstract void use(ServerPlayer player);

	/** Whether it takes an item from a hand; on both sides. */
	protected boolean accepts(ItemStack stack) {
		return false;
	}

	protected void put(ServerPlayer player, InteractionHand hand, ItemStack stack) {
	}

	/** Whether it looks busy, when it has energy. */
	protected boolean busy() {
		return wanted() > 0;
	}

	/** What it is doing, when it may run and has what it needs. */
	protected abstract String doing();

	/** For a comparator. */
	protected int signal() {
		return getBlockState().getValue(DeviceBlock.LIT) ? 15 : 0;
	}

	/** Sounds and particles. */
	protected void clientTick(Level level) {
	}

	/** Saved, and known to clients. */
	protected void write(ValueOutput output) {
	}

	protected void read(ValueInput input) {
	}

	// ------------------------------------------------------------------ energy

	@Override
	public final long request() {
		return allowed() ? Math.min(wanted(), maxConsumption()) : 0;
	}

	@Override
	public final void onReceived(long received, long requested) {
		share = requested > 0 ? (float) received / requested : 0;
		if (level != null) {
			receivedAt = level.getGameTime();
		}
	}

	/** Whether switch and redstone let it run. */
	protected final boolean allowed() {
		return enabled && switch (redstone) {
			case IGNORE -> true;
			case ON_WHEN_POWERED -> signalled;
			case OFF_WHEN_POWERED -> !signalled;
		};
	}

	/** Whether it had energy just now. */
	protected final boolean supplied() {
		return level != null && level.getGameTime() - suppliedAt < LASTS;
	}

	final void tick(ServerLevel level) {
		long now = level.getGameTime();
		if ((now + worldPosition.hashCode()) % 4 == 0) {
			signalled = level.hasNeighborSignal(worldPosition);
		}
		if (allowed() != allowedBefore) {
			allowedBefore = allowed();
			switched(level);
		}
		if (share > 0 && now - receivedAt <= 1 && allowed()) {
			suppliedAt = now;
			work(level, share);
		}
		if ((now + worldPosition.hashCode()) % 20 == 0) {
			second(level);
		}
		boolean lit = allowed() && supplied() && busy();
		if (lit != getBlockState().getValue(DeviceBlock.LIT)) {
			show(getBlockState().setValue(DeviceBlock.LIT, lit));
		}
	}

	/** Shows a state to everyone, without waking the blocks around it. */
	protected final void show(BlockState state) {
		if (level != null && state != getBlockState()) {
			level.setBlock(worldPosition, state, Block.UPDATE_CLIENTS);
			level.updateNeighbourForOutputSignal(worldPosition, state.getBlock());
		}
	}

	/** Something that is saved and shown has changed. */
	protected final void changed() {
		setChanged();
		syncToClients();
	}

	// ------------------------------------------------------------------ switch and redstone

	@Override
	public final boolean isEnabled() {
		return enabled;
	}

	@Override
	public final boolean setEnabled(boolean enabled) {
		if (this.enabled == enabled) {
			return false;
		}
		this.enabled = enabled;
		changed();
		return true;
	}

	@Override
	public final RedstoneMode redstone() {
		return redstone;
	}

	@Override
	public final boolean setRedstone(RedstoneMode mode) {
		if (redstone == mode) {
			return false;
		}
		redstone = mode;
		changed();
		return true;
	}

	@Override
	public final String status() {
		return !enabled ? "off" : !allowed() ? "off by redstone" : wanted() > 0 && !supplied() ? "NO POWER" : doing();
	}

	/** Sneaking and using it: the switch. */
	final void press(ServerPlayer player) {
		setEnabled(!enabled);
		sound(SoundEvents.LEVER_CLICK, 0.4f, enabled ? 1.3f : 1.1f);
		tell(player, "malady.device." + (enabled ? "on" : "off"), getBlockState().getBlock().getName());
	}

	// ------------------------------------------------------------------ helpers

	protected final void tell(ServerPlayer player, String key, Object... values) {
		player.displayClientMessage(Component.translatable(key, values), true);
	}

	protected final void sound(SoundEvent sound, float volume, float pitch) {
		if (level != null) {
			level.playSound(null, worldPosition, sound, SoundSource.BLOCKS, volume, pitch);
		}
	}

	/** Tells the owner's laptops in the Health app's name. It looks through all devices: only for rare things. */
	protected final void notifyOwner(String title, String text, boolean important) {
		DeviceDirectory devices = NexTechApi.get().devices().orElse(null);
		Optional<UUID> owner = devices == null ? Optional.empty() : deviceId().flatMap(devices::find).flatMap(DeviceInfo::owner);
		if (owner.isPresent()) {
			devices.all().stream().filter(device -> device.typeId().equals(LAPTOP) && device.owner().equals(owner)).toList()
					.forEach(laptop -> NexTechApi.get().notifyLaptop(laptop.id(), HealthApp.ID, title, text, important));
		}
	}

	/** Tells automations that an event of its type happened. */
	protected final void announce(String event) {
		deviceId().ifPresent(id -> NexTechApi.get().announce(id, event));
	}

	// ------------------------------------------------------------------ saving

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putString("redstone", redstone.name());
		common(output);
	}

	private void common(ValueOutput output) {
		output.putBoolean("enabled", enabled);
		write(output);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		enabled = input.getBooleanOr("enabled", true);
		String mode = input.getStringOr("redstone", "");
		redstone = RedstoneMode.IGNORE;
		for (RedstoneMode each : RedstoneMode.values()) {
			if (each.name().equals(mode)) {
				redstone = each;
			}
		}
		read(input);
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
		common(output);
		CompoundTag tag = super.getUpdateTag(registries);
		tag.merge(output.buildResult());
		return tag;
	}

	protected static int percent(float part) {
		return Mth.clamp(Math.round(part * 100), 0, 100);
	}
}
