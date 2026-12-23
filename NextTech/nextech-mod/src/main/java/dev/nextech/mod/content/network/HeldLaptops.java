package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.sync.LaptopActions;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Laptops used in the hand (docs/COMPUTER_SYSTEM.md §2.14). One runs from the use of its item until its screen
 * closes, the item leaves the hands, or its player dies, leaves or changes dimension; then it sleeps, its
 * windows kept in the item. The registry holds it STOWED all the while, so nothing has to be undone after a
 * crash and its item stays good.
 */
public final class HeldLaptops {
	/** A screen that has asked for nothing this long is gone (it refreshes every 15 ticks). */
	static final int SILENCE_TICKS = 100;
	private static final int COVERAGE_TICKS = 10;

	private static final class Use {
		private final HeldLaptop laptop;
		private long heard;
		private BlockPos covered;

		private Use(HeldLaptop laptop, long now) {
			this.laptop = laptop;
			this.heard = now;
			this.covered = laptop.getBlockPos();
		}
	}

	private static final Map<UUID, Use> USES = new HashMap<>();

	private HeldLaptops() {
	}

	/** Ends every use where its player goes; called during mod initialization. */
	static void register() {
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> end(handler.getPlayer()));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> List.copyOf(USES.values()).forEach(u -> end(u.laptop.player())));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> USES.clear());
	}

	/**
	 * A player uses a laptop item in the air: starts it and opens its screen.
	 *
	 * @param player the player
	 * @param stack  the item in their hand
	 */
	static void use(ServerPlayer player, ItemStack stack) {
		DeviceManager devices = NexTechRuntime.devices().orElse(null);
		CarriedLaptop item = stack.get(NetworkContent.CARRIED_LAPTOP);
		if (devices == null) {
			return;
		}
		if (item == null) {
			tell(player, "The battery is empty. Place the laptop and connect it to power to charge it");
			return;
		}
		Use mine = USES.get(player.getUUID());
		DeviceId id = new DeviceId(item.device());
		if (mine != null && mine.laptop.id().equals(id) && valid(mine, devices)) {
			mine.heard = player.level().getGameTime();
			LaptopActions.open(player, mine.laptop); // its screen closed without saying so
			return;
		}
		end(player);
		if (!devices.registry().redeemable(id, NetworkKind.LAPTOP.type().id(), item.ticket())) {
			tell(player, "This is only a copy: the laptop itself is elsewhere");
			return;
		}
		if (USES.values().stream().anyMatch(u -> u.laptop.id().equals(id))) {
			tell(player, "Someone is using this laptop");
			return;
		}
		HeldLaptop laptop = new HeldLaptop(player, id, item.ticket());
		laptop.setLevel(player.level());
		devices.hold(id, laptop);
		laptop.setCarriedDesk(item.desk());
		if (!laptop.switchOn()) {
			devices.release(id, laptop);
			laptop.setRemoved();
			tell(player, "The battery is empty. Place the laptop and connect it to power to charge it");
			return;
		}
		USES.put(player.getUUID(), new Use(laptop, player.level().getGameTime()));
		stack.set(NetworkContent.LAPTOP_OPEN, net.minecraft.util.Unit.INSTANCE);
		lidSound(player, net.minecraft.sounds.SoundEvents.WOODEN_TRAPDOOR_OPEN);
		LaptopActions.open(player, laptop);
	}

	/**
	 * The laptop a player uses in the hand, for a request from its screen.
	 *
	 * @param player the player
	 * @return the laptop, or {@code null}
	 */
	public static @Nullable LaptopBlockEntity heard(ServerPlayer player) {
		Use use = USES.get(player.getUUID());
		DeviceManager devices = NexTechRuntime.devices().orElse(null);
		if (use == null || devices == null || !valid(use, devices)) {
			return null;
		}
		use.heard = player.level().getGameTime();
		return use.laptop;
	}

	/** Every tick, before the device manager's: runs the laptops in use and ends those that are not any more. */
	public static void tick() {
		DeviceManager devices = NexTechRuntime.devices().orElse(null);
		if (USES.isEmpty() || devices == null) {
			return;
		}
		for (Use use : new ArrayList<>(USES.values())) {
			HeldLaptop laptop = use.laptop;
			if (!valid(use, devices) || laptop.getLevel().getGameTime() - use.heard > SILENCE_TICKS) {
				end(laptop.player());
				continue;
			}
			laptop.serverTick((ServerLevel) laptop.getLevel());
			if (!laptop.isOn()) {
				end(laptop.player()); // battery empty or shut down
				continue;
			}
			BlockPos at = laptop.getBlockPos();
			if (laptop.getLevel().getGameTime() % COVERAGE_TICKS == 0 && !at.equals(use.covered)) {
				use.covered = at;
				NexTechRuntime.network().ifPresent(n -> n.engine().coverageChanged(laptop.id()));
			}
		}
	}

	private static boolean valid(Use use, DeviceManager devices) {
		HeldLaptop laptop = use.laptop;
		ServerPlayer player = laptop.player();
		return player.isAlive() && !player.isRemoved() && !player.hasDisconnected() && player.level() == laptop.getLevel()
				&& item(laptop) != null && devices.registry().redeemable(laptop.id(), NetworkKind.LAPTOP.type().id(), laptop.ticket());
	}

	/** Its item in the player's hands. */
	private static @Nullable ItemStack item(HeldLaptop laptop) {
		for (InteractionHand hand : InteractionHand.values()) {
			ItemStack stack = laptop.player().getItemInHand(hand);
			CarriedLaptop c = stack.get(NetworkContent.CARRIED_LAPTOP);
			if (stack.is(NetworkContent.LAPTOP.asItem()) && c != null && c.device().equals(laptop.id().uuid()) && c.ticket().equals(laptop.ticket())) {
				return stack;
			}
		}
		return null;
	}

	/**
	 * Puts the laptop a player uses in the hand to sleep, if there is one.
	 *
	 * @param player the player
	 */
	public static void end(ServerPlayer player) {
		Use use = USES.remove(player.getUUID());
		if (use == null) {
			return;
		}
		HeldLaptop laptop = use.laptop;
		laptop.sleep();
		ItemStack stack = item(laptop);
		if (stack != null) {
			stack.set(NetworkContent.CARRIED_LAPTOP, CarriedLaptop.of(laptop.id(), laptop.ticket(), laptop.state(), laptop.desk()));
			stack.remove(NetworkContent.LAPTOP_OPEN); // elsewhere in the inventory LaptopItem does it
			lidSound(player, net.minecraft.sounds.SoundEvents.WOODEN_TRAPDOOR_CLOSE);
		}
		LaptopActions.ended(player, laptop); // a screen still open shows it off
		NexTechRuntime.devices().ifPresent(d -> d.release(laptop.id(), laptop));
		laptop.setRemoved();
	}

	/**
	 * Ends the use of a laptop, whoever uses it (its item is being placed).
	 *
	 * @param id the laptop
	 */
	public static void end(DeviceId id) {
		List.copyOf(USES.values()).stream().filter(u -> u.laptop.id().equals(id)).forEach(u -> end(u.laptop.player()));
	}

	/**
	 * Whether an item is the laptop its holder uses now.
	 *
	 * @param holder who has it
	 * @param stack  the item
	 * @return whether it is in use
	 */
	static boolean inUse(net.minecraft.world.entity.Entity holder, ItemStack stack) {
		Use use = USES.get(holder.getUUID());
		return use != null && item(use.laptop) == stack;
	}

	private static void lidSound(ServerPlayer player, net.minecraft.sounds.SoundEvent sound) {
		player.level().playSound(null, player.blockPosition(), sound, net.minecraft.sounds.SoundSource.PLAYERS, 0.4f, 1.6f);
	}

	private static void tell(ServerPlayer player, String text) {
		player.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.RED), true);
	}
}
