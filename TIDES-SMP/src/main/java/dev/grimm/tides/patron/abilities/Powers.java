package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.Patron;
import dev.grimm.tides.patron.SoulTimers;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.content.TidesComponents;
import dev.grimm.tides.vfx.Vfx;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** What the four patrons' abilities have in common. */
final class Powers {

	private Powers() {}

	static int ticks(int seconds) {
		return seconds * 20;
	}

	/** The middle of a creature's body: what a sphere around it is measured from. */
	static net.minecraft.world.phys.Vec3 centreOf(Entity entity) {
		return entity.position().add(0, entity.getBbHeight() / 2, 0);
	}

	/** True if the middle of this creature is inside the sphere. */
	static boolean inSphere(Entity entity, net.minecraft.world.phys.Vec3 centre, double radius) {
		return centreOf(entity).distanceTo(centre) <= radius;
	}

	/** A sphere of particles of this radius, slowly turning, so that a zone can be seen from every side. */
	static void sphere(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 centre, double radius,
			net.minecraft.core.particles.ParticleOptions particle, long time, int points) {
		double golden = Math.PI * (3 - Math.sqrt(5));
		for (int i = 0; i < points; i++) {
			double y = 1 - 2 * (i + 0.5) / points;
			double ring = Math.sqrt(1 - y * y);
			double angle = i * golden + time * 0.08;
			level.sendParticles(particle, centre.x + Math.cos(angle) * ring * radius, centre.y + y * radius,
					centre.z + Math.sin(angle) * ring * radius, 1, 0, 0, 0, 0);
		}
	}

	/** Seconds, possibly fractional, as ticks (at least 1). */
	static int ticks(double seconds) {
		return Math.max(1, (int) Math.round(seconds * 20));
	}

	/** A length in seconds as ticks, longer in the Awakened form by the configured percent. */
	static int lengthTicks(double seconds, boolean awakened) {
		double scale = awakened ? TidesConfig.get().classes.awakenedDurationPercent / 100.0 : 1;
		return ticks(seconds * scale);
	}

	static long now(ServerPlayer player) {
		return player.level().getGameTime();
	}

	/** An ability that only changes attributes. */
	static Ability passive(String name, Function<AbilityContext, List<Ability.Bonus>> bonuses) {
		return new Ability() {
			private final Identifier id = TidesSMP.id(name);

			@Override
			public Identifier id() {
				return id;
			}

			@Override
			public List<Ability.Bonus> bonuses(AbilityContext context) {
				return bonuses.apply(context);
			}
		};
	}

	/** A utility or active ability. It starts its own cooldown with {@link #cooldown}. */
	static Ability used(String name, Predicate<AbilityContext> activate) {
		return new Ability() {
			private final Identifier id = TidesSMP.id(name);

			@Override
			public Identifier id() {
				return id;
			}

			@Override
			public boolean activate(AbilityContext context) {
				return activate.test(context);
			}
		};
	}

	/** A new-style skill: unlocked from the first stage, never charged by the gauge. */
	static Ability skill(String name, Predicate<AbilityContext> activate) {
		return skill(name, activate, player -> false);
	}

	/** A skill that can also be used during its cooldown when {@code bypass} says so. */
	static Ability skill(String name, Predicate<AbilityContext> activate, Predicate<ServerPlayer> bypass) {
		return new Ability() {
			@Override
			public boolean bypassesCooldown(ServerPlayer player) {
				return bypass.test(player);
			}

			private final Identifier id = TidesSMP.id(name);

			@Override
			public Identifier id() {
				return id;
			}

			@Override
			public dev.grimm.tides.patron.TotemStage unlocksAt() {
				return dev.grimm.tides.patron.TotemStage.PASSIVE;
			}

			@Override
			public boolean chargeable() {
				return false;
			}

			@Override
			public boolean activate(AbilityContext context) {
				return activate.test(context);
			}
		};
	}

	/** An Ultimate: stage II, needs and empties a full Art gauge, and has no cooldown. */
	static Ability ultimate(String name, Predicate<AbilityContext> activate) {
		return ultimate(name, activate, player -> {});
	}

	/** An Ultimate that also reacts when its key is let go. */
	static Ability ultimate(String name, Predicate<AbilityContext> activate, Consumer<ServerPlayer> released) {
		return new Ability() {
			@Override
			public void released(ServerPlayer player) {
				released.accept(player);
			}

			private final Identifier id = TidesSMP.id(name);

			@Override
			public Identifier id() {
				return id;
			}

			@Override
			public dev.grimm.tides.patron.TotemStage unlocksAt() {
				return dev.grimm.tides.patron.TotemStage.UTILITY;
			}

			@Override
			public boolean usesGauge() {
				return true;
			}

			@Override
			public boolean activate(AbilityContext context) {
				return activate.test(context);
			}
		};
	}

	/** A damage source of one of this mod's types, dealt by a player. */
	static net.minecraft.world.damagesource.DamageSource source(ServerPlayer by,
			net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> type) {
		return new net.minecraft.world.damagesource.DamageSource(by.level().registryAccess()
				.lookupOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getOrThrow(type), by, by);
	}

	static net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> damage(String name) {
		return net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DAMAGE_TYPE,
				TidesSMP.id(name));
	}

	/** Push an entity, and tell its client. */
	static void launch(Entity entity, net.minecraft.world.phys.Vec3 velocity) {
		entity.setDeltaMovement(velocity);
		if (entity instanceof ServerPlayer player && player.connection != null) {
			player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
		}
	}

	/**
	 * Start the cooldown of an ability that stays in use for {@code busy} ticks first: the cooldown
	 * begins when the ability ends. A Domain shortens the cooldown, not the ability.
	 */
	static void cooldown(ServerPlayer player, String ability, int busy, double seconds) {
		Identifier id = TidesSMP.id(ability);
		int cooldown = AbilityService.COOLDOWN_MODIFIER.invoker().modify(player, null, ticks(seconds));
		AbilityService.startCooldown(player, id, busy + cooldown);
	}

	/** True if the equipped Totem is of this patron. */
	static boolean follows(ServerPlayer player, Patron patron) {
		return EquipmentService.equipment(player).totem().getItem() instanceof TotemItem totem
				&& totem.patron().equals(patron);
	}

	/** Stage IV of this patron: the Soul applied to an Active Totem. */
	static boolean ascended(ServerPlayer player, Patron patron) {
		return follows(player, patron) && EquipmentService.equipment(player).avatar();
	}

	/** Change the timers kept on the equipped Soul. */
	static void soul(ServerPlayer player, Function<SoulTimers, SoulTimers> change) {
		TidesEquipment equipment = EquipmentService.equipment(player);
		if (equipment.soul().isEmpty() || AbilityService.unlimited(player)) {
			return;
		}
		ItemStack soul = equipment.soul().copy();
		soul.set(TidesComponents.SOUL_TIMERS, change.apply(SoulTimers.of(soul)));
		EquipmentService.set(player, equipment.withSoul(soul));
	}

	static void show(String effect, Entity source, Entity target) {
		Vfx.play(TidesSMP.id(effect), source, target);
	}

	static void sound(Entity at, SoundEvent sound, float volume, float pitch) {
		at.level().playSound(null, at.getX(), at.getY(), at.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
	}

	static void forEachPlayer(net.minecraft.server.MinecraftServer server, Consumer<ServerPlayer> action) {
		List.copyOf(server.getPlayerList().getPlayers()).forEach(action);
	}
}
