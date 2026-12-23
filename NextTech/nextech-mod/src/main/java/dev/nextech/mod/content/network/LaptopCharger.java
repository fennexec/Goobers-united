package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.machine.Charger;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.platform.Ids;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Charges a carried laptop ({@link CarriedLaptop}): the charge is in its stored state, the item only shows it. A laptop
 * never used becomes one of its own with the first charge, so it can be opened in the hand without being placed once.
 */
final class LaptopCharger implements Charger {
	@Override
	public @Nullable Level read(ServerLevel level, ItemStack stack) {
		DeviceManager devices = NexTechRuntime.devices().orElse(null);
		if (devices == null || !stack.is(NetworkContent.LAPTOP.asItem())) {
			return null;
		}
		CarriedLaptop item = stack.get(NetworkContent.CARRIED_LAPTOP);
		if (item == null) {
			return new Level(0, LaptopBlockEntity.CAPACITY);
		}
		DeviceId id = new DeviceId(item.device());
		if (devices.isHeld(id) || !devices.registry().redeemable(id, NetworkKind.LAPTOP.type().id(), item.ticket())) {
			return null; // a void copy, or one in use
		}
		return new Level(devices.states().get(id, LaptopState.SPEC).stored(), LaptopBlockEntity.CAPACITY);
	}

	@Override
	public void charge(ServerLevel level, ItemStack stack, long fe, @Nullable UUID owner) {
		DeviceManager devices = NexTechRuntime.devices().orElse(null);
		if (devices == null || read(level, stack) == null) {
			return;
		}
		CarriedLaptop item = stack.get(NetworkContent.CARRIED_LAPTOP);
		DeviceId id;
		UUID ticket;
		if (item == null) {
			ticket = UUID.randomUUID();
			id = devices.createStowed(NetworkKind.LAPTOP.type(), Ids.location(level.dimension(), BlockPos.ZERO), owner, ticket);
		} else {
			id = new DeviceId(item.device());
			ticket = item.ticket();
		}
		LaptopState state = devices.states().get(id, LaptopState.SPEC);
		LaptopState charged = state.withStored(Math.min(LaptopBlockEntity.CAPACITY, state.stored() + fe));
		devices.states().put(id, LaptopState.SPEC, charged);
		stack.set(NetworkContent.CARRIED_LAPTOP, CarriedLaptop.of(id, ticket, charged, item == null ? "" : item.desk()));
	}
}
