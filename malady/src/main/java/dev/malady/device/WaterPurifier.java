package dev.malady.device;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.food.MaladyItems;
import dev.malady.water.WaterVessel;
import dev.nextech.api.device.DeviceType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Filters water from one tank into the other. It draws from a water source beside or under it, or is filled by hand. The tanks are in the block state. */
public final class WaterPurifier extends DeviceBlockEntity {
	static final long RATE = 32;
	/** Bottles in each tank. */
	static final int TANK = 4;
	private static final int TICKS_PER_BOTTLE = 200;
	private static final int BUCKET = 3;
	private static final float DRINK = 35;

	private int progress;
	private boolean draws;

	public WaterPurifier(BlockPos pos, BlockState state) {
		super(Devices.WATER_PURIFIER_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return MaladyPlugin.WATER_PURIFIER;
	}

	public int raw() {
		return getBlockState().getValue(WaterPurifierBlock.RAW);
	}

	public int clean() {
		return getBlockState().getValue(WaterPurifierBlock.CLEAN);
	}

	private void fill(int raw, int clean) {
		show(getBlockState().setValue(WaterPurifierBlock.RAW, raw).setValue(WaterPurifierBlock.CLEAN, clean));
		setChanged();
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
		return raw() > 0 && clean() < TANK ? RATE : 0;
	}

	@Override
	protected void work(ServerLevel level, float share) {
		if (++progress >= TICKS_PER_BOTTLE) {
			progress = 0;
			fill(raw() - 1, clean() + 1);
		}
	}

	@Override
	protected void second(ServerLevel level) {
		draws = false;
		for (Direction side : Direction.values()) {
			if (side != Direction.UP) {
				var fluid = level.getFluidState(worldPosition.relative(side));
				draws |= fluid.isSource() && fluid.is(FluidTags.WATER);
			}
		}
		if (draws && allowed() && raw() < TANK) {
			fill(raw() + 1, clean());
		}
		if (progress > 0) {
			setChanged();
		}
	}

	private static boolean waterBottle(ItemStack stack) {
		return stack.is(Items.POTION) && stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).is(Potions.WATER);
	}

	@Override
	protected boolean accepts(ItemStack stack) {
		return stack.is(Items.WATER_BUCKET) || waterBottle(stack) || stack.is(Items.GLASS_BOTTLE) || stack.getItem() instanceof WaterVessel;
	}

	@Override
	protected void put(ServerPlayer player, InteractionHand hand, ItemStack stack) {
		if (stack.getItem() instanceof WaterVessel) {
			String wrong = WaterVessel.at(new WaterVessel.Tank() {
				@Override
				public int room() {
					return TANK - raw();
				}

				@Override
				public int clean() {
					return WaterPurifier.this.clean();
				}

				@Override
				public void pour(int drinks) {
					fill(raw() + drinks, clean());
				}

				@Override
				public void take(int drinks) {
					fill(raw(), clean() - drinks);
				}
			}, player, hand);
			if (wrong != null) {
				tell(player, wrong);
			} else {
				sound(SoundEvents.BOTTLE_FILL, 1, 0.8f);
			}
			return;
		}
		if (stack.is(Items.GLASS_BOTTLE)) {
			if (clean() == 0) {
				tell(player, "malady.purifier.empty");
				return;
			}
			fill(raw(), clean() - 1);
			player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(MaladyItems.CLEAN_WATER_BOTTLE)));
			sound(SoundEvents.BOTTLE_FILL, 1, 1);
			return;
		}
		boolean bucket = stack.is(Items.WATER_BUCKET);
		if (raw() + (bucket ? BUCKET : 1) > TANK) {
			tell(player, "malady.purifier.full");
			return;
		}
		fill(raw() + (bucket ? BUCKET : 1), clean());
		Item empty = bucket ? Items.BUCKET : Items.GLASS_BOTTLE;
		player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(empty)));
		sound(bucket ? SoundEvents.BUCKET_EMPTY : SoundEvents.BOTTLE_EMPTY, 1, 1);
	}

	/** Drinks from the tap. */
	@Override
	protected void use(ServerPlayer player) {
		if (clean() == 0) {
			tell(player, "malady.purifier.empty");
		} else if (player.getMainHandItem().isEmpty()) {
			if (Bodies.get(player).get(BodyStat.HYDRATION) > 95) {
				return; // nothing is wasted
			}
			fill(raw(), clean() - 1);
			Bodies.update(player, body -> body.add(BodyStat.HYDRATION, DRINK));
			sound(SoundEvents.GENERIC_DRINK.value(), 0.6f, 1);
		}
	}

	@Override
	protected String doing() {
		return raw() == 0 && clean() < TANK ? "needs water, " + clean() + " bottles clean" : clean() + " of " + TANK + " bottles clean";
	}

	@Override
	protected int signal() {
		return clean() * 15 / TANK;
	}

	@Override
	protected void clientTick(Level level) {
		if (getBlockState().getValue(DeviceBlock.LIT)) {
			DeviceSounds.keep(this, Devices.HUM, 0.2f, 1.2f);
			if (level.getRandom().nextInt(50) == 0) {
				level.playLocalSound(worldPosition, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, net.minecraft.sounds.SoundSource.BLOCKS, 0.15f, 1.2f, false);
			}
		}
	}

	@Override
	public int level(String feature) {
		return switch (feature) {
			case "clean" -> percent((float) clean() / TANK);
			case "raw" -> percent((float) raw() / TANK);
			default -> -1;
		};
	}

	@Override
	protected void write(ValueOutput output) {
		output.putInt("progress", progress);
	}

	@Override
	protected void read(ValueInput input) {
		progress = input.getIntOr("progress", 0);
	}
}
