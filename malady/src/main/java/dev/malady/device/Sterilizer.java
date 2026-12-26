package dev.malady.device;

import dev.malady.climate.ClimateEffects;
import dev.malady.food.MaladyItems;
import dev.malady.treatment.Kept;
import dev.nextech.api.device.DeviceType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Steams dirty rags clean, and rags, bandages and tools sterile, all that is in it at once. It starts by itself soon after it was filled. */
public final class Sterilizer extends StockedDevice {
	static final long RATE = 48;
	static final int CYCLE = 400;
	private static final int SLOTS = 4;
	private static final int MOST = 8;
	/** Time to put in more. */
	private static final int WAIT = 40;

	/** The states of the "cycle" feature. */
	public enum Phase {
		EMPTY, WAITING, RUNNING, DONE;

		String id() {
			return name().toLowerCase(java.util.Locale.ROOT);
		}
	}

	private int progress;
	private int wait;
	private boolean done;

	public Sterilizer(BlockPos pos, BlockState state) {
		super(Devices.STERILIZER_ENTITY, pos, state, SLOTS);
	}

	@Override
	public DeviceType deviceType() {
		return MaladyPlugin.STERILIZER;
	}

	public Phase phase() {
		return isEmpty() ? Phase.EMPTY : done ? Phase.DONE : progress > 0 ? Phase.RUNNING : Phase.WAITING;
	}

	/** What comes out, or an empty stack if it does not belong in here. */
	public static ItemStack result(ItemStack stack) {
		if (stack.has(Kept.STERILE)) {
			return ItemStack.EMPTY;
		}
		ItemStack made = stack.is(MaladyItems.DIRTY_RAG) ? new ItemStack(MaladyItems.RAG, stack.getCount())
				: stack.is(MaladyItems.RAG) || stack.is(MaladyItems.BANDAGE) || stack.is(MaladyItems.TWEEZERS) || stack.is(MaladyItems.SUTURE_KIT) || stack.is(MaladyItems.SCALPEL) || stack.is(MaladyItems.CLAMP) ? stack.copy() : ItemStack.EMPTY;
		if (!made.isEmpty()) {
			made.set(Kept.STERILE, Unit.INSTANCE);
		}
		return made;
	}

	@Override
	public long maxConsumption() {
		return RATE;
	}

	@Override
	public boolean acceptsPartial() {
		return false;
	}

	@Override
	protected long wanted() {
		return !isEmpty() && !done && wait <= 0 ? RATE : 0;
	}

	@Override
	protected void work(ServerLevel level, float share) {
		if (progress == 0) {
			sound(SoundEvents.IRON_TRAPDOOR_CLOSE, 0.5f, 1.2f);
			progress = 1;
			changed();
		} else if (++progress >= CYCLE) {
			progress = 0;
			done = true;
			for (int slot = 0; slot < SLOTS; slot++) {
				ItemStack made = result(getItem(slot));
				if (!made.isEmpty()) {
					items().set(slot, made);
				}
			}
			stockChanged();
			sound(Devices.STERILIZER_DONE, 0.7f, 1);
			announce("finished");
		} else if (progress % 20 == 0) {
			setChanged();
		}
	}

	@Override
	protected void second(ServerLevel level) {
		wait = Math.max(0, wait - 20);
	}

	@Override
	public boolean canPlaceItem(int slot, ItemStack stack) {
		return !done && progress == 0 && !result(stack).isEmpty();
	}

	@Override
	public int getMaxStackSize() {
		return MOST;
	}

	@Override
	public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
		return done;
	}

	@Override
	protected void stockChanged() {
		if (isEmpty()) {
			done = false;
			progress = 0;
		} else if (!done && progress == 0) {
			wait = WAIT;
		}
		super.stockChanged();
	}

	@Override
	protected boolean accepts(ItemStack stack) {
		return !result(stack).isEmpty();
	}

	@Override
	protected void put(ServerPlayer player, InteractionHand hand, ItemStack stack) {
		if (phase() == Phase.DONE || phase() == Phase.RUNNING) {
			use(player);
			return;
		}
		int before = stack.getCount();
		for (int slot = 0; slot < SLOTS && !stack.isEmpty(); slot++) {
			ItemStack there = getItem(slot);
			int most = Math.min(MOST, stack.getMaxStackSize());
			if (there.isEmpty()) {
				setItem(slot, player.hasInfiniteMaterials() ? stack.copyWithCount(Math.min(most, stack.getCount())) : stack.split(most));
				if (player.hasInfiniteMaterials()) {
					break;
				}
			} else if (ItemStack.isSameItemSameComponents(there, stack) && there.getCount() < most) {
				int moved = Math.min(most - there.getCount(), stack.getCount());
				setItem(slot, there.copyWithCount(there.getCount() + moved));
				stack.consume(moved, player);
			}
		}
		if (stack.getCount() < before || player.hasInfiniteMaterials()) {
			sound(SoundEvents.ITEM_FRAME_ADD_ITEM, 0.7f, 1.1f);
		} else {
			tell(player, "malady.sterilizer.full");
		}
	}

	/** Takes out everything. If it was running, it was for nothing. */
	@Override
	protected void use(ServerPlayer player) {
		if (isEmpty()) {
			tell(player, "malady.sterilizer.empty");
			return;
		}
		if (phase() == Phase.RUNNING) {
			tell(player, "malady.sterilizer.stopped");
		}
		for (int slot = 0; slot < SLOTS; slot++) {
			ItemStack stack = removeItemNoUpdate(slot);
			if (!stack.isEmpty() && !player.getInventory().add(stack)) {
				player.drop(stack, false);
			}
		}
		stockChanged();
		sound(SoundEvents.IRON_TRAPDOOR_OPEN, 0.5f, 1.2f);
	}

	@Override
	protected String doing() {
		return switch (phase()) {
			case EMPTY -> "empty";
			case WAITING -> "about to start";
			case RUNNING -> "sterilizing, " + percent((float) progress / CYCLE) + "%";
			case DONE -> "finished, take it out";
		};
	}

	/** How far the door is open, 0 to 1; it moves by itself on clients. */
	private float door = 1;
	private float doorBefore = 1;

	public float door(float partialTick) {
		return Mth.lerp(partialTick, doorBefore, door);
	}

	@Override
	protected void clientTick(Level level) {
		doorBefore = door;
		Phase phase = phase();
		float goal = phase == Phase.EMPTY ? 0.85f : phase == Phase.DONE ? 0.4f : phase == Phase.WAITING && isEnabled() ? 0.25f : 0;
		door += Mth.clamp(goal - door, -0.09f, 0.09f);
		if (getBlockState().getValue(DeviceBlock.LIT) && phase == Phase.RUNNING) {
			DeviceSounds.keep(this, Devices.STEAM, 0.3f, 1);
			if (level.getRandom().nextInt(5) == 0) {
				level.addParticle(ClimateEffects.BREATH, worldPosition.getX() + 0.35 + 0.3 * level.getRandom().nextDouble(), worldPosition.getY() + 1,
						worldPosition.getZ() + 0.35 + 0.3 * level.getRandom().nextDouble(), 0, 0.04, 0);
			}
		}
	}

	@Override
	public String state(String feature) {
		return feature.equals("cycle") ? phase().id() : "";
	}

	@Override
	public int level(String feature) {
		return !feature.equals("progress") ? -1 : done ? 100 : percent((float) progress / CYCLE);
	}

	@Override
	protected void write(ValueOutput output) {
		super.write(output);
		output.putInt("progress", progress);
		output.putBoolean("done", done);
	}

	@Override
	protected void read(ValueInput input) {
		super.read(input);
		progress = input.getIntOr("progress", 0);
		done = input.getBooleanOr("done", false);
	}
}
