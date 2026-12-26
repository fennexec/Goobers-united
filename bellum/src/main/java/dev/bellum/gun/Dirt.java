package dev.bellum.gun;

import dev.bellum.ballistics.Material;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** What makes a gun dirty, from 0 as after cleaning to MOST, and what comes of it. */
public final class Dirt {
	public static final int MOST = 1000;
	/** Soot and brass from one shot: 250 of them fill a gun. */
	public static final int SHOT = 4;
	/** Up to here nothing is felt of it. */
	private static final float FELT = 250;
	/** Even a clean gun jams once in a few thousand shots. */
	private static final float NEVER_QUITE = 0.0002f;
	/** Of the shots with a filthy gun, about one in fourteen. */
	private static final float WORST = 0.07f;
	private static final int EVERY = 20;

	// What comes in a second
	private static final float RAIN = 0.5f;
	private static final float WATER = 3;
	private static final float GROUND = 1.5f;
	private static final float MUD = 6;

	private Dirt() {
	}

	/** How likely it is that something goes wrong with a shot. */
	public static float jams(int dirt) {
		float felt = Math.max(0, (dirt - FELT) / (MOST - FELT));
		return NEVER_QUITE + WORST * felt * felt;
	}

	/** How it looks and what one says of it: 0 clean, 1 used, 2 dirty, 3 filthy. */
	public static int grade(int dirt) {
		return dirt < 200 ? 0 : dirt < 450 ? 1 : dirt < 750 ? 2 : 3;
	}

	/** For a gun that someone carries; rarely, as nothing of it is urgent. */
	static void tick(ItemStack stack, ServerLevel level, Entity carrier, EquipmentSlot slot) {
		if ((level.getGameTime() + carrier.getId()) % EVERY != 0) {
			return;
		}
		GunState state = GunItem.state(stack);
		if (state.dirt() >= MOST) {
			return;
		}
		int comes = Mth.floor(from(level, carrier, slot != null && slot.getType() == EquipmentSlot.Type.HAND) + level.random.nextFloat());
		if (comes > 0) {
			GunItem.state(stack, state.dirtier(comes));
		}
	}

	private static float from(ServerLevel level, Entity carrier, boolean held) {
		if (carrier.isUnderWater() || held && carrier.isInWater()) {
			return WATER;
		}
		if (!held) {
			return 0;
		}
		float comes = carrier.isInWaterOrRain() ? RAIN : 0;
		if (carrier instanceof Player player && player.isVisuallyCrawling()) {
			BlockState ground = level.getBlockState(carrier.getOnPos());
			comes += ground.is(Blocks.MUD) || ground.is(Blocks.MUDDY_MANGROVE_ROOTS) ? MUD : Material.of(ground) == Material.EARTH ? GROUND : 0;
		}
		return comes;
	}
}
