package dev.nextech.mod.content.machine;

import dev.nextech.mod.api.ItemCharger;
import dev.nextech.mod.api.ItemCharging;
import dev.nextech.api.device.DeviceType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Host of the charging pad: holds one item and fills it ({@link Charger}). Energy is gathered and handed to the item
 * once a second, and whenever the item leaves, so a laptop's data is not rewritten every tick.
 */
public final class ChargingPadBlockEntity extends MachineBlockEntity {
	/** Most energy taken, FE/t. */
	public static final long RATE = 256;
	private static final int[] SLOT = {0};
	private static final int HAND_OVER_TICKS = 20;

	/** Energy taken from the grid and not in the item yet. */
	private long pending;
	private int timer;
	private @Nullable UUID owner;

	public ChargingPadBlockEntity(BlockPos pos, BlockState state) {
		super(MachineContent.CHARGING_PAD_BLOCK_ENTITY, pos, state, 1);
	}

	@Override
	public DeviceType deviceType() {
		return MachineContent.CHARGING_PAD_TYPE;
	}

	@Override
	public long rate() {
		return RATE;
	}

	private ItemCharger.@Nullable Charge charge() {
		return level instanceof ServerLevel server ? ItemCharging.read(server, getItem(0)) : null;
	}

	@Override
	protected long wanted() {
		ItemCharger.Charge now = charge();
		return now == null ? 0 : Math.max(0, now.capacity() - now.stored() - pending);
	}

	@Override
	protected void work(long fe) {
		pending += fe;
		ItemCharger.Charge now = charge();
		if (++timer >= HAND_OVER_TICKS || now != null && now.stored() + pending >= now.capacity()) {
			handOver();
		}
		setChanged();
	}

	private void handOver() {
		timer = 0;
		if (pending <= 0 || !(level instanceof ServerLevel server) || charge() == null) {
			return;
		}
		ItemCharging.charge(server, getItem(0), pending, owner);
		pending = 0;
		setChanged();
	}

	/** @return how full the item is, 0 to 100; -1 without one */
	public int percent() {
		ItemCharger.Charge now = charge();
		return now == null ? -1 : (int) Math.min(100, (now.stored() + pending) * 100 / Math.max(1, now.capacity()));
	}

	/** Puts an item on it, for a player. */
	void put(ItemStack stack, Player player) {
		owner = player.getUUID();
		setItem(0, stack);
	}

	/** Takes the item off, charged so far. */
	ItemStack take() {
		return removeItem(0, 1);
	}

	@Override
	public String status() {
		int percent = percent();
		return percent < 0 ? isEnabled() ? "empty" : "off" : getItem(0).getHoverName().getString() + " " + percent + "%"
				+ (percent >= 100 ? ", full" : !isEnabled() ? ", switched off" : working() ? ", charging" : ", NO POWER");
	}

	@Override
	public int signal() {
		int percent = percent();
		return percent < 0 ? 0 : percent >= 100 ? 15 : 1 + percent * 13 / 100;
	}

	// ------------------------------------------------------------------ the item

	@Override
	public ItemStack removeItem(int slot, int count) {
		handOver();
		return super.removeItem(slot, count);
	}

	@Override
	public ItemStack removeItemNoUpdate(int slot) {
		handOver();
		return super.removeItemNoUpdate(slot);
	}

	@Override
	protected void changed(int slot) {
		super.changed(slot);
		pending = 0;
		timer = 0;
		if (isEmpty()) {
			owner = null;
		}
		syncToClients();
	}

	@Override
	public int getMaxStackSize() {
		return 1;
	}

	@Override
	public boolean canPlaceItem(int slot, ItemStack stack) {
		return isEmpty() && level instanceof ServerLevel server && ItemCharging.read(server, stack.copyWithCount(1)) != null;
	}

	@Override
	public int[] getSlotsForFace(Direction side) {
		return SLOT;
	}

	@Override
	public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
		return side != Direction.DOWN && canPlaceItem(slot, stack);
	}

	/** A hopper below takes the item once it is full. */
	@Override
	public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
		return percent() >= 100;
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		handOver();
		super.preRemoveSideEffects(pos, state);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		pending = Math.max(0, input.getLongOr("pending", 0));
		owner = input.read("item_owner", UUIDUtil.CODEC).orElse(null);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putLong("pending", pending);
		output.storeNullable("item_owner", UUIDUtil.CODEC, owner);
	}

	/** The item lies on it for everyone to see. */
	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		CompoundTag tag = super.getUpdateTag(registries);
		net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
		if (!isEmpty()) {
			ItemStack.CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE, registries), getItem(0)).result().ifPresent(t -> {
				CompoundTag entry = (CompoundTag) t;
				entry.putByte("Slot", (byte) 0);
				list.add(entry);
			});
		}
		tag.put("Items", list);
		return tag;
	}
}
