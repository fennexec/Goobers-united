package dev.nextech.mod.content.fluid;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.ComparatorOutput;
import dev.nextech.mod.content.energy.EnergyDeviceBlock;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.fluid.FluidData;
import dev.nextech.mod.fluid.TankBanks;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.base.SingleFluidStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

/** Host of a tank. It holds its own part of the bank's fluid; everyone else uses {@link #storage()}. */
public final class TankBlockEntity extends DeviceHostBlockEntity {
	private static final int LEVELS = 128;

	/** Its part; never handed out. */
	private final SingleFluidStorage part = SingleFluidStorage.withFixedCapacity(TankBanks.CAPACITY, () -> {
	});
	private final FluidData.Unknown unknown = new FluidData.Unknown();
	private final ComparatorOutput comparators = new ComparatorOutput();
	private TankBanks.@Nullable Bank bank;
	private FluidVariant toldFluid = FluidVariant.blank();
	private int toldLevel = -1;
	/** Client only: the level drawn, 0 to 1. */
	private float shown = -1;

	public TankBlockEntity(BlockPos pos, BlockState state) {
		super(FluidContent.TANK_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return FluidContent.TANK_TYPE;
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.FEATURES, new DeviceFeatures() {
			@Override
			public int level(String feature) {
				SingleFluidStorage all = storage();
				return all == null ? -1 : (int) (all.amount * 100 / all.getCapacity());
			}
		});
	}

	/** @return the fluid of its part, blank while empty */
	public FluidVariant fluid() {
		return part.variant;
	}

	/** @return droplets in its part */
	public long amount() {
		return part.amount;
	}

	/** @return the tank it is part of, with all its fluid; {@code null} on a client or while it is in no level */
	public @Nullable SingleFluidStorage storage() {
		return isRemoved() || !(level instanceof ServerLevel server) ? null : NexTechRuntime.fluids().map(f -> f.of(server).tanks().of(this)).orElse(null);
	}

	/** Called by {@link TankBanks} only. */
	public TankBanks.@Nullable Bank bank() {
		return bank;
	}

	/** Called by {@link TankBanks} only. */
	public void bank(TankBanks.@Nullable Bank value) {
		bank = value;
	}

	/** Sets its part. Called by {@link TankBanks} only. */
	public void hold(FluidVariant fluid, long amount) {
		if (part.amount != amount || !part.variant.equals(fluid)) {
			part.variant = fluid;
			part.amount = amount;
			setChanged();
		}
		// a comparator reads the whole bank, which can change while this part does not
		banks(TankBanks::changed);
	}

	private void banks(java.util.function.BiConsumer<TankBanks, TankBlockEntity> what) {
		if (level instanceof ServerLevel server) {
			NexTechRuntime.fluids().ifPresent(f -> what.accept(f.of(server).tanks(), this));
		}
	}

	/** Tells clients and comparators if something they see changed. Called by {@link TankBanks} only. */
	public void tell() {
		comparators.update(this, signal());
		int now = part.amount == 0 ? 0 : Math.max(1, (int) (part.amount * LEVELS / TankBanks.CAPACITY));
		if (now != toldLevel || !toldFluid.equals(part.variant)) {
			toldLevel = now;
			toldFluid = part.variant;
			syncToClients();
		}
	}

	int signal() {
		SingleFluidStorage all = storage();
		return all == null ? 0 : EnergyDeviceBlock.comparatorSignal(all.amount, all.getCapacity());
	}

	/**
	 * The level to draw, following the real one (client).
	 *
	 * @param step how far it may move
	 * @return 0 to 1
	 */
	public float shown(float step) {
		float real = (float) part.amount / TankBanks.CAPACITY;
		shown = shown < 0 ? real : shown + Math.clamp(real - shown, -step, step);
		return shown;
	}

	/** Marks the chunk for saving, without vanilla's comparator update, which can load the chunk next door. */
	@Override
	public void setChanged() {
		if (level != null) {
			level.blockEntityChanged(worldPosition);
		}
	}

	@Override
	public void setLevel(Level level) {
		super.setLevel(level);
		banks(TankBanks::add);
	}

	@Override
	public void setRemoved() {
		banks(TankBanks::remove);
		super.setRemoved();
	}

	@Override
	public void clearRemoved() {
		super.clearRemoved();
		banks(TankBanks::add);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		unknown.load(part, input);
		banks(TankBanks::add); // data given to a tank that is in the world already
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		unknown.save(part, output);
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
		unknown.save(part, output);
		return super.getUpdateTag(registries).merge(output.buildResult());
	}

	@Override
	protected void collectImplicitComponents(DataComponentMap.Builder builder) {
		super.collectImplicitComponents(builder);
		if (part.amount > 0) {
			builder.set(FluidContent.CONTENTS, new FluidContents(part.variant, part.amount));
		}
	}

	@Override
	protected void applyImplicitComponents(DataComponentGetter components) {
		super.applyImplicitComponents(components);
		FluidContents contents = components.get(FluidContent.CONTENTS);
		if (contents != null && !contents.fluid().isBlank() && contents.amount() > 0) {
			part.variant = contents.fluid();
			part.amount = Math.min(contents.amount(), TankBanks.CAPACITY);
			banks(TankBanks::add);
		}
	}

	@Override
	@Deprecated // vanilla's way to keep data out of an item twice
	public void removeComponentsFromTag(ValueOutput output) {
		super.removeComponentsFromTag(output);
		output.discard("fluid");
		output.discard("amount");
	}
}
