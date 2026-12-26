package dev.nextech.mod.content.fluid;

import dev.nextech.api.device.DeviceType;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.EnergyDeviceBlock;
import dev.nextech.mod.content.machine.MachineBlockEntity;
import dev.nextech.mod.fluid.FluidData;
import dev.nextech.mod.fluid.FluidHost;
import dev.nextech.mod.fluid.FluidWorld;
import dev.nextech.mod.fluid.Beside;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.fabricmc.fabric.api.transfer.v1.fluid.base.SingleFluidStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.storage.base.ExtractionOnlyStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Host of a pump. Below it, at its intake, is either something that holds fluid (a tank, a pipe, a machine's output, a cauldron), or
 * fluid in the world, whose source blocks it uses up. With less power it is slower.
 */
public final class PumpBlockEntity extends MachineBlockEntity implements FluidHost {
	/** Most energy taken, FE/t. */
	public static final long RATE = 32;
	/** Moved per tick at full power, droplets: 50 mB, one bucket a second. */
	public static final long SPEED = 50 * FluidData.MB;
	private static final long BUCKET = 1000 * FluidData.MB;
	/** Ticks between two looks when there is nothing to do. */
	private static final int REST = 10;
	private static final int NECK_TICKS = 5;

	/** What it has taken in and not yet pushed out. */
	private final SingleFluidStorage chamber = SingleFluidStorage.withFixedCapacity(2 * BUCKET, this::setChanged);
	private final FluidData.Unknown unknown = new FluidData.Unknown();
	private final Outlet outlet = new Outlet();
	private final SourceFinder sources = new SourceFinder();
	/** How much of the next source block has been sucked in, droplets. */
	private long sucked;
	private @Nullable Beside beside;
	private long restUntil;
	private long movedAt = Long.MIN_VALUE / 2;
	private int firstSide;
	private String idle = "nothing to pump";

	/** What others see at its outlets: they may take, not give. */
	private final class Outlet implements ExtractionOnlyStorage<FluidVariant> {
		@Override
		public long extract(FluidVariant fluid, long max, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext transaction) {
			return chamber.extract(fluid, max, transaction);
		}

		@Override
		public Iterator<StorageView<FluidVariant>> iterator() {
			return chamber.iterator();
		}
	}

	public PumpBlockEntity(BlockPos pos, BlockState state) {
		super(FluidContent.PUMP_BLOCK_ENTITY, pos, state, 0);
	}

	@Override
	public DeviceType deviceType() {
		return FluidContent.PUMP_TYPE;
	}

	@Override
	public long rate() {
		return RATE;
	}

	/**
	 * Its storage at a side.
	 *
	 * @param side the side
	 * @return the outlet; at the intake one that holds nothing, so that pipes show they are joined
	 */
	public Storage<FluidVariant> storage(@Nullable Direction side) {
		return side == Direction.DOWN ? Storage.empty() : outlet;
	}

	@Override
	protected long wanted() {
		return level != null && level.getGameTime() >= restUntil ? RATE : 0;
	}

	@Override
	protected void work(long fe) {
		if (!(level instanceof ServerLevel server)) {
			return;
		}
		Beside around = beside(server);
		if (around == null) {
			return;
		}
		long most = Math.max(1, SPEED * fe / RATE);
		BlockPos before = getBlockPos().below();
		Storage<FluidVariant> from = around.storage(Direction.DOWN);
		boolean out = push(around, from, most);
		boolean in = from != null && from.supportsExtraction() ? draw(from, most) : suck(server, before, most);
		if (in || out) {
			movedAt = level.getGameTime();
		} else {
			restUntil = level.getGameTime() + REST;
		}
	}

	/** What is around it, found when first asked. */
	private @Nullable Beside beside(ServerLevel server) {
		if (beside == null) {
			beside = NexTechRuntime.fluids().map(f -> new Beside(f.of(server), getBlockPos())).orElse(null);
		}
		return beside;
	}

	/** Pushes out to all sides but the intake, evenly; a storage that is also at the intake is left out, or it would go in circles. */
	private boolean push(Beside around, @Nullable Storage<FluidVariant> from, long most) {
		if (chamber.amount == 0) {
			return false;
		}
		Map<Direction, Storage<FluidVariant>> to = new LinkedHashMap<>();
		Direction[] sides = Direction.values();
		firstSide = (firstSide + 1) % sides.length;
		for (int i = 0; i < sides.length; i++) {
			Direction side = sides[(firstSide + i) % sides.length];
			Storage<FluidVariant> storage = side == Direction.DOWN ? null : around.storage(side);
			if (storage != null && storage != from && storage.supportsInsertion()) {
				to.put(side, storage);
			}
		}
		long left = Math.min(most, chamber.amount);
		int count = to.size();
		boolean any = false;
		for (Storage<FluidVariant> storage : to.values()) {
			long moved = FluidWorld.move(chamber, storage, chamber.variant, Math.ceilDiv(left, count--));
			if (moved == 0 && chamber.amount >= BUCKET) {
				moved = FluidWorld.move(chamber, storage, chamber.variant, BUCKET); // a cauldron takes only whole buckets
			}
			left = Math.max(0, left - moved);
			any |= moved > 0;
		}
		return any;
	}

	private boolean draw(Storage<FluidVariant> from, long most) {
		idle = "nothing to pump";
		for (StorageView<FluidVariant> view : from) {
			if (!view.isResourceBlank() && FluidWorld.move(from, chamber, view.getResource(), Math.min(most, BUCKET - chamber.amount)) > 0) {
				return true;
			}
			if (!view.isResourceBlank() && whole(from, view.getResource())) { // a cauldron gives only whole buckets
				sucked = Math.min(BUCKET, sucked + most);
				if (sucked >= BUCKET) {
					sucked = 0;
					FluidWorld.move(from, chamber, view.getResource(), BUCKET);
				}
				return true;
			}
		}
		sucked = 0;
		idle = chamber.amount > 0 ? "nowhere to pump to" : idle;
		return false;
	}

	/** Whether a storage would give a whole bucket for which there is room. */
	private boolean whole(Storage<FluidVariant> from, FluidVariant fluid) {
		try (Transaction test = Transaction.openOuter()) {
			return from.extract(fluid, BUCKET, test) == BUCKET && chamber.insert(fluid, BUCKET, test) == BUCKET;
		}
	}

	/** Works on the next source block, and takes it when it has done enough and there is room for a whole one. */
	private boolean suck(ServerLevel server, BlockPos before, long most) {
		FluidVariant fluid = SourceFinder.fluid(server, before);
		if (fluid.isBlank() || !sources.any(server, before, fluid.getFluid())) {
			sucked = 0;
			idle = fluid.isBlank() ? "nothing to pump" : "no source blocks left";
			return false;
		}
		if (chamber.amount > BUCKET || chamber.amount > 0 && !chamber.variant.equals(fluid)) {
			idle = "nowhere to pump to";
			return false;
		}
		sucked = Math.min(BUCKET, sucked + most);
		if (sucked >= BUCKET && sources.take(server, before, fluid.getFluid())) {
			sucked = 0;
			chamber.variant = fluid;
			chamber.amount += BUCKET;
			setChanged();
		}
		return true;
	}

	/** Shows a neck to every side where something takes or holds fluid. */
	@Override
	public void tickFluid() {
		if (!(level instanceof ServerLevel server) || server.getGameTime() % NECK_TICKS != 0) {
			return;
		}
		Beside around = beside(server);
		BlockState state = getBlockState();
		if (around == null || !(state.getBlock() instanceof PumpBlock)) {
			return;
		}
		BlockState shown = state;
		for (var neck : PumpBlock.NECKS.entrySet()) {
			shown = shown.setValue(neck.getValue(), around.storage(neck.getKey()) != null);
		}
		if (shown != state) {
			server.setBlock(getBlockPos(), shown, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}
	}

	@Override
	public void setLevel(Level level) {
		super.setLevel(level);
		NexTechRuntime.fluids().ifPresent(f -> f.host(this));
	}

	@Override
	public void clearRemoved() {
		super.clearRemoved();
		NexTechRuntime.fluids().ifPresent(f -> f.host(this));
	}

	/** Lit only while fluid moves, not while it looks for some. */
	@Override
	public boolean working() {
		return super.working() && level != null && level.getGameTime() - movedAt <= REST;
	}

	@Override
	public String status() {
		String fluid = chamber.amount > 0 ? FluidVariantAttributes.getName(chamber.variant).getString() : "";
		return !isEnabled() ? "off" : working() ? (fluid.isEmpty() ? "pumping" : "pumping " + fluid) : super.working() ? idle : wanted() > 0 ? "NO POWER" : idle;
	}

	@Override
	public int signal() {
		return EnergyDeviceBlock.comparatorSignal(chamber.amount, chamber.getCapacity());
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		unknown.load(chamber, input);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		unknown.save(chamber, output);
	}

	// ------------------------------------------------------------------ no items

	@Override
	public int[] getSlotsForFace(Direction side) {
		return new int[0];
	}

	@Override
	public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
		return false;
	}

	@Override
	public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
		return false;
	}
}
