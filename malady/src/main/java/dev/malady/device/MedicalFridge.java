package dev.malady.device;

import dev.malady.treatment.Kept;
import dev.nextech.api.device.DeviceType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Keeps blood fresh and chills cold packs, as long as it has energy. */
public final class MedicalFridge extends StockedDevice {
	static final long RATE = 12;
	private static final int ROWS = 2;

	private int users;
	private boolean warned;

	public MedicalFridge(BlockPos pos, BlockState state) {
		super(Devices.MEDICAL_FRIDGE_ENTITY, pos, state, 9 * ROWS);
	}

	@Override
	public DeviceType deviceType() {
		return MaladyPlugin.MEDICAL_FRIDGE;
	}

	@Override
	public long maxConsumption() {
		return RATE;
	}

	@Override
	public boolean acceptsPartial() {
		return false;
	}

	/** What is in it spoils first of all. */
	@Override
	public int priority() {
		return 5;
	}

	@Override
	protected long wanted() {
		return RATE;
	}

	@Override
	protected void second(ServerLevel level) {
		boolean cold = allowed() && supplied();
		boolean blood = false;
		boolean any = false;
		for (ItemStack stack : items()) {
			blood |= Kept.fresh(stack, level.getGameTime());
			any |= cold && Kept.chill(stack, level.getGameTime(), 20);
		}
		if (any) {
			setChanged(); // clients see it in the slots; the shelves look the same
		}
		if (cold || !blood) {
			warned = false;
		} else if (!warned) {
			warned = true;
			notifyOwner("Medical fridge is warm", "Blood spoils at " + worldPosition.toShortString(), true);
		}
	}

	@Override
	protected void use(ServerPlayer player) {
		MenuProvider menu = new SimpleMenuProvider((id, inventory, user) -> new ChestMenu(MenuType.GENERIC_9x2, id, inventory, this, ROWS),
				getBlockState().getBlock().getName());
		player.openMenu(menu);
	}

	@Override
	public void startOpen(ContainerUser user) {
		if (!user.getLivingEntity().isSpectator()) {
			open(users + 1);
		}
	}

	@Override
	public void stopOpen(ContainerUser user) {
		if (!user.getLivingEntity().isSpectator()) {
			open(users - 1);
		}
	}

	private void open(int now) {
		boolean before = users > 0;
		users = Math.max(0, now);
		if (level != null && before != users > 0) {
			sound(users > 0 ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE, 0.3f, 1.4f);
			syncToClients();
		}
	}

	@Override
	protected String doing() {
		long full = items().stream().filter(stack -> !stack.isEmpty()).count();
		return "cold, " + full + " of " + getContainerSize() + " places used";
	}

	private boolean open;
	private float door;
	private float doorBefore;

	public float door(float partialTick) {
		return Mth.lerp(partialTick, doorBefore, door);
	}

	@Override
	protected void clientTick(Level level) {
		doorBefore = door;
		door += Mth.clamp((open ? 1 : 0) - door, -0.12f, 0.12f);
		if (getBlockState().getValue(DeviceBlock.LIT)) {
			DeviceSounds.keep(this, Devices.HUM, 0.12f, 0.8f);
		}
	}

	@Override
	public String state(String feature) {
		return feature.equals("inside") ? getBlockState().getValue(DeviceBlock.LIT) ? "cold" : "warm" : "";
	}

	@Override
	public int level(String feature) {
		return feature.equals("stock") ? percent((float) items().stream().filter(stack -> !stack.isEmpty()).count() / getContainerSize()) : -1;
	}

	@Override
	protected void write(ValueOutput output) {
		super.write(output);
		output.putBoolean("open", users > 0);
	}

	@Override
	protected void read(ValueInput input) {
		super.read(input);
		open = input.getBooleanOr("open", false);
	}
}
