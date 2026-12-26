package dev.nextech.gametest;

import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.api.plugin.NexTechRegistrar;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.api.machine.MachineTank;
import dev.nextech.mod.content.fluid.FluidContent;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/** A machine as an addon would write it with the public API alone: one block, no build plan, takes power and slime balls, gives liquid slime. */
public final class TestMachineKitContent implements ModInitializer, NexTechPlugin {
	static final DeviceType PRESS_TYPE = DeviceType.builder(NamespacedId.of("nextech-gametest", "press"))
			.capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE).build();
	static MachineKit<Press> press;

	static final DeviceType LOAD_TYPE = DeviceType.builder(NamespacedId.of("nextech-gametest", "load"))
			.capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE).build();
	static MachineKit<Load> load;

	/** Stands for the big machines of later mods: always wants power, and another amount every second. */
	static final class Load extends MachineKitBlockEntity {
		Load(BlockPos pos, BlockState state) {
			super(pos, state);
		}

		@Override
		protected long maxInput() {
			return 600;
		}

		@Override
		protected long input() {
			long second = level == null ? 0 : (level.getGameTime() + (getBlockPos().getX() & 15)) / 20;
			return 400 + Math.floorMod(second * 37 + getBlockPos().getX() * 53L, 200);
		}
	}

	/** The machine. */
	static final class Press extends MachineKitBlockEntity {
		static final int COST = 640;
		private final int in = addSlot(60, 36, s -> s.is(Items.SLIME_BALL), true, false);
		private final MachineTank out = addTank("out", 1000, f -> false, MachineTank.Flow.OUT);
		private int done;

		Press(BlockPos pos, BlockState state) {
			super(pos, state);
		}

		@Override
		protected long maxInput() {
			return 64;
		}

		@Override
		protected long input() {
			return getItem(in).isEmpty() || out.capacity() - out.amount() < 250 * MachineTank.MB ? 0 : COST - done;
		}

		@Override
		protected void powered(long fe) {
			done += (int) fe;
			if (done >= COST) {
				done = 0;
				removeItem(in, 1);
				out.add(FluidVariant.of(FluidContent.LIQUID_SLIME), 250 * MachineTank.MB);
			}
		}

		@Override
		protected float progress() {
			return (float) done / COST;
		}
	}

	static ItemStack ball(int count) {
		return new ItemStack(Items.SLIME_BALL, count);
	}

	@Override
	public void onInitialize() {
		press = MachineKit.register(ResourceLocation.fromNamespaceAndPath("nextech-gametest", "press"), PRESS_TYPE, MachineSize.ONE, Press::new);
		load = MachineKit.register(ResourceLocation.fromNamespaceAndPath("nextech-gametest", "load"), LOAD_TYPE, MachineSize.ONE, Load::new);
	}

	@Override
	public void register(NexTechRegistrar registrar) {
		registrar.deviceType(PRESS_TYPE);
		registrar.deviceType(LOAD_TYPE);
	}
}
