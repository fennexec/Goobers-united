package dev.bellum.gun;

import dev.bellum.ballistics.Bullets;
import dev.bellum.net.FireC2S;
import dev.bellum.net.HandlingS2C;
import dev.bellum.net.ShotS2C;
import dev.malady.api.Health;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** What players do with their guns, on the server. */
public final class Guns {
	/** Beyond this nobody hears a shot. */
	private static final double HEARD = 200;
	private static final double WAKES_MONSTERS = 40;

	/** What someone is doing: with which gun, in which slot, since when. */
	private static final class Doing {
		private final Handling handling;
		private final int slot;
		private final float pace;
		/** Of the handling's own time, which is longer for hurt hands. */
		private float ticks;

		private Doing(Handling handling, int slot, float pace) {
			this.handling = handling;
			this.slot = slot;
			this.pace = pace;
		}
	}

	private static final Map<UUID, Doing> DOING = new HashMap<>();
	private static final Map<UUID, Long> FIRED = new HashMap<>();

	private Guns() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (DOING.isEmpty()) {
				return;
			}
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				Doing doing = DOING.get(player.getUUID());
				if (doing != null && !step(player, doing)) {
					DOING.remove(player.getUUID());
				}
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			DOING.remove(handler.player.getUUID());
			FIRED.remove(handler.player.getUUID());
		});
	}

	private static boolean able(ServerPlayer player) {
		return player.isAlive() && !player.isSpectator() && !player.isSleeping() && !Health.collapsed(player);
	}

	// ------------------------------------------------------------------ shooting

	/** @param way where the barrel points, any length */
	public static boolean fire(ServerPlayer player, Vec3 way, List<FireC2S.Seen> seen) {
		ItemStack stack = player.getMainHandItem();
		if (!(stack.getItem() instanceof GunItem) || !able(player) || !(way.lengthSqr() > 1.0E-4) || !Double.isFinite(way.lengthSqr()) || DOING.containsKey(player.getUUID())) {
			return false;
		}
		GunState state = GunItem.state(stack);
		long now = player.level().getGameTime();
		// Two shots may come in one tick when the net stumbles, but not in the long run
		long next = Math.max(FIRED.getOrDefault(player.getUUID(), 0L), now - GunItem.FASTEST);
		if (!state.canFire() || next > now + GunItem.FASTEST) {
			return false;
		}
		FIRED.put(player.getUUID(), next + GunItem.FASTEST);
		if (state.clicks()) {
			GunItem.state(stack, state.clicked());
			player.level().playSound(player, player, BellumSounds.DRY, SoundSource.PLAYERS, 0.5f, 1); // the shooter has heard it already
			return false;
		}
		Cartridge cartridge = state.chamber().orElseThrow();
		GunState after = state.fired();
		GunItem.state(stack, after);
		Vec3 from = player.getEyePosition();
		Vec3 speed = state.strays(way).scale(cartridge.speed());
		Bullets.fire(player, cartridge, from, speed, seen);
		ShotS2C shot = new ShotS2C(player.getId(), cartridge, from, speed, after.jam() == Jam.STUCK);
		for (ServerPlayer other : PlayerLookup.around(player.level(), from, HEARD)) {
			if (other != player) {
				ServerPlayNetworking.send(other, shot);
			}
		}
		if (!player.isCreative()) {
			for (Monster monster : player.level().getEntitiesOfClass(Monster.class, player.getBoundingBox().inflate(WAKES_MONSTERS), monster -> monster.getTarget() == null && !monster.isNoAi())) {
				monster.getNavigation().moveTo(player.getX(), player.getY(), player.getZ(), 1);
			}
		}
		return true;
	}

	// ------------------------------------------------------------------ handling

	/** The slot of the fullest magazine a player has, or -1. */
	private static int fullest(ServerPlayer player) {
		Inventory inventory = player.getInventory();
		int best = -1;
		int most = 0;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (stack.getItem() instanceof MagazineItem item && item.magazine(stack).rounds().size() > most) {
				best = i;
				most = item.magazine(stack).rounds().size();
			}
		}
		return best;
	}

	/** Asked for by a player. RELOAD stands for whatever a reload needs. */
	public static void begin(ServerPlayer player, Handling asked) {
		ItemStack stack = player.getMainHandItem();
		if (!(stack.getItem() instanceof GunItem) || !able(player)) {
			return;
		}
		Doing now = DOING.get(player.getUUID());
		if (now != null && now.handling != Handling.DRAW) {
			return;
		}
		GunState state = GunItem.state(stack);
		Handling handling = state.jam() != Jam.NONE && (asked == Handling.RELOAD || asked == Handling.RACK) ? state.jam().clearing() : switch (asked) {
			case RELOAD, RELOAD_EMPTY, UNLOAD -> {
				boolean spare = fullest(player) >= 0;
				if (!spare || asked == Handling.UNLOAD) {
					if (state.magazine().isEmpty()) {
						player.displayClientMessage(Component.translatable("bellum.no_magazine"), true);
						yield null;
					}
					yield Handling.UNLOAD;
				}
				yield state.open() || state.chamber().isEmpty() ? Handling.RELOAD_EMPTY : Handling.RELOAD;
			}
			case CLEAR_STUCK, CLEAR_FEED -> null; // only as an answer
			default -> asked;
		};
		if (handling == null) {
			return;
		}
		if (handling == Handling.SAFETY) {
			GunItem.state(stack, state.withSafe(!state.safe()));
			sound(player, BellumSounds.SAFETY, 0.4f);
		} else {
			GunItem.state(stack, state.withLuck(player.getRandom().nextInt())); // or all new guns would jam at the same shot
		}
		float pace = Grip.pace(player);
		DOING.put(player.getUUID(), new Doing(handling, player.getInventory().getSelectedSlot(), pace));
		HandlingS2C seen = new HandlingS2C(player.getId(), handling, pace);
		for (ServerPlayer other : PlayerLookup.tracking(player)) {
			ServerPlayNetworking.send(other, seen);
		}
		ServerPlayNetworking.send(player, seen);
	}

	/** Whether someone's hands have something to do with a gun. */
	public static boolean busy(ServerPlayer player) {
		return DOING.containsKey(player.getUUID());
	}

	/** One tick. Whoever takes something else into the hand stops, and what was done until then stays done. */
	private static boolean step(ServerPlayer player, Doing doing) {
		ItemStack stack = player.getMainHandItem();
		if (!able(player) || player.getInventory().getSelectedSlot() != doing.slot || !(stack.getItem() instanceof GunItem)) {
			return false;
		}
		int before = (int) doing.ticks;
		doing.ticks += 1 / doing.pace;
		int tick = (int) doing.ticks;
		if (tick == before) {
			return true;
		}
		Handling handling = doing.handling;
		GunState state = GunItem.state(stack);
		if (tick == handling.magazineOut() && state.magazine().isPresent()) {
			Magazine out = state.magazine().get();
			GunItem.state(stack, state.withMagazine(Optional.empty()));
			player.getInventory().placeItemBackInInventory(BellumItems.magazine(out));
			sound(player, BellumSounds.MAGAZINE_OUT, 0.7f);
		} else if (tick == handling.magazineIn() && state.magazine().isEmpty()) {
			int slot = fullest(player);
			if (slot >= 0) {
				ItemStack magazine = player.getInventory().removeItem(slot, 1);
				GunItem.state(stack, state.withMagazine(Optional.of(((MagazineItem) magazine.getItem()).magazine(magazine))));
				sound(player, BellumSounds.MAGAZINE_IN, 0.8f);
			}
		} else if (tick == handling.slideBack()) {
			state.chamber().ifPresent(round -> player.getInventory().placeItemBackInInventory(new ItemStack(BellumItems.cartridge(round))));
			GunItem.state(stack, state.slideBack());
			sound(player, BellumSounds.SLIDE_BACK, 0.7f);
		} else if (tick == handling.slideForward()) {
			// With the slide closed on an empty chamber the hand pulls it before it lets go
			GunItem.state(stack, (state.chamber().isEmpty() ? state.slideBack() : state).slideForward());
			sound(player, BellumSounds.SLIDE_FORWARD, 0.8f);
		}
		return tick < handling.ticks();
	}

	private static void sound(ServerPlayer player, SoundEvent sound, float volume) {
		player.level().playSound(null, player, sound, SoundSource.PLAYERS, volume, 0.97f + 0.06f * player.getRandom().nextFloat());
	}
}
