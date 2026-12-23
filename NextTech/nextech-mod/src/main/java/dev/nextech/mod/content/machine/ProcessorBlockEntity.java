package dev.nextech.mod.content.machine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

/**
 * A machine that turns one item into others: electric furnace and crusher. A recipe costs energy, not time: with less
 * power it takes longer, without power it waits where it is. Hoppers fill it from the top and sides and empty it below.
 */
public abstract class ProcessorBlockEntity extends MachineBlockEntity {
	/** The slot worked on. */
	public static final int INPUT = 0;
	/** The slot results go to. */
	public static final int OUTPUT = 1;
	private static final int[] BELOW = {OUTPUT};
	private static final int[] ELSEWHERE = {INPUT};

	/**
	 * What an input becomes.
	 *
	 * @param result the result, with its count
	 * @param energy its cost, FE
	 * @param xp     experience for the player who takes the result
	 */
	protected record Job(ItemStack result, long energy, float xp) {
	}

	private long progress;
	private float xp;
	/** The job of this tick's {@link #wanted}, for its {@link #work}. */
	private @Nullable Job job;

	protected ProcessorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state, 2);
	}

	/** The recipe for an input, or {@code null}. */
	protected abstract @Nullable Job recipe(ServerLevel level, ItemStack input);

	/** What it does, for {@link #status}: "smelting". */
	protected abstract String verb();

	private @Nullable Job find() {
		ItemStack input = getItem(INPUT);
		return input.isEmpty() || !(level instanceof ServerLevel server) ? null : recipe(server, input);
	}

	private boolean fits(ItemStack result) {
		ItemStack out = getItem(OUTPUT);
		return out.isEmpty() || ItemStack.isSameItemSameComponents(out, result) && out.getCount() + result.getCount() <= getMaxStackSize(out);
	}

	@Override
	protected long wanted() {
		Job found = find();
		job = found != null && fits(found.result()) ? found : null;
		return job == null ? 0 : Math.max(0, job.energy() - progress);
	}

	@Override
	protected void work(long fe) {
		if (job == null) {
			return;
		}
		progress += fe;
		if (progress >= job.energy()) {
			progress = 0;
			xp += job.xp();
			ItemStack out = getItem(OUTPUT);
			if (out.isEmpty()) {
				setItem(OUTPUT, job.result().copy());
			} else {
				out.grow(job.result().getCount());
			}
			getItem(INPUT).shrink(1);
		}
		setChanged();
	}

	/** @return how far the current item is, 0 to 1000 */
	public int permille() {
		Job now = progress <= 0 ? null : find();
		return now == null ? 0 : (int) Math.min(1000, progress * 1000 / Math.max(1, now.energy()));
	}

	/** Why it stands still, or that it does not. */
	public enum State {
		/** Switched off. */
		OFF,
		/** Nothing to do. */
		IDLE,
		/** The result does not fit. */
		FULL,
		/** Work, but no energy. */
		NO_POWER,
		/** At work. */
		WORKING
	}

	/** @return what it is up to */
	public State state() {
		Job now = find();
		return !isEnabled() ? State.OFF : now == null ? State.IDLE : !fits(now.result()) ? State.FULL : working() ? State.WORKING : State.NO_POWER;
	}

	@Override
	public String status() {
		return switch (state()) {
			case OFF -> "off";
			case IDLE -> getItem(INPUT).isEmpty() ? "idle" : "cannot use " + getItem(INPUT).getHoverName().getString();
			case FULL -> "output full";
			case NO_POWER -> "NO POWER";
			case WORKING -> verb() + " " + getItem(INPUT).getHoverName().getString() + ", " + permille() / 10 + "%";
		};
	}

	/** @return the experience its results are worth, and forgets it */
	float takeXp() {
		float all = xp;
		xp = 0;
		if (all > 0) {
			setChanged();
		}
		return all;
	}

	/** Whether it can do something with an item. */
	public boolean accepts(ItemStack stack) {
		return !(level instanceof ServerLevel server) || recipe(server, stack) != null;
	}

	@Override
	public int signal() {
		return AbstractContainerMenu.getRedstoneSignalFromContainer(this);
	}

	@Override
	public void setItem(int slot, ItemStack stack) {
		if (slot == INPUT && !ItemStack.isSameItemSameComponents(getItem(INPUT), stack)) {
			progress = 0; // another item starts from the beginning
		}
		super.setItem(slot, stack);
	}

	@Override
	protected void changed(int slot) {
		if (slot == INPUT && getItem(INPUT).isEmpty()) {
			progress = 0;
		}
		super.changed(slot);
	}

	@Override
	public boolean canPlaceItem(int slot, ItemStack stack) {
		return slot == INPUT && accepts(stack);
	}

	@Override
	public int[] getSlotsForFace(Direction side) {
		return side == Direction.DOWN ? BELOW : ELSEWHERE;
	}

	@Override
	public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
		return canPlaceItem(slot, stack);
	}

	@Override
	public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
		return slot == OUTPUT;
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		progress = Math.max(0, input.getLongOr("progress", 0));
		xp = Math.max(0, input.getFloatOr("xp", 0));
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putLong("progress", progress);
		output.putFloat("xp", xp);
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		if (level instanceof ServerLevel server) {
			ProcessorMenu.award(server, pos.getCenter(), takeXp());
		}
	}
}
