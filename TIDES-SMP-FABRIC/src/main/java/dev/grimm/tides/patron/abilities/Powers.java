package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.vfx.Vfx;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** What the patrons' abilities have in common. */
final class Powers {

	private Powers() {}

	static int ticks(int seconds) {
		return seconds * 20;
	}

	/** The middle of a creature's body: what a sphere around it is measured from. */
	static net.minecraft.world.phys.Vec3 centreOf(Entity entity) {
		return entity.position().add(0, entity.getBbHeight() / 2, 0);
	}

	/**
	 * How far a point is from a creature: from its middle, except for the big ones (a Dragon's body is
	 * eight blocks wide), which count from their edge, or from the nearest of their parts.
	 */
	static double reach(Entity entity, net.minecraft.world.phys.Vec3 point) {
		double middle = centreOf(entity).distanceTo(point);
		if (entity instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon) {
			double nearest = middle;
			for (var part : dragon.getSubEntities()) {
				nearest = Math.min(nearest, Math.sqrt(part.getBoundingBox().distanceToSqr(point)));
			}
			return nearest;
		}
		return entity.getBbWidth() > 3 ? Math.min(middle, Math.sqrt(entity.getBoundingBox().distanceToSqr(point))) : middle;
	}

	/** True if this creature is inside the sphere (counted by {@link #reach}). */
	static boolean inSphere(Entity entity, net.minecraft.world.phys.Vec3 centre, double radius) {
		return reach(entity, centre) <= radius;
	}

	// --- The look of the abilities: each patron has one colour, and every particle it makes wears it. ---

	static final int ARBITER = 0xE8C14E;
	static final int BULWARK = 0x8FB4D4;
	static final int DRIFTER = 0x7FD06A;
	static final int MIRAGE = 0xB98CF0;
	static final int MARAUDER = 0xE0583C;
	static final int FARSIGHT = 0x55C9C0;
	static final int HERMIT = 0x7484F0;
	static final int WRAITH = 0x7FE0E8;

	static net.minecraft.core.particles.ColorParticleOption glint(int rgb) {
		return dev.grimm.tides.content.TidesParticles.of(dev.grimm.tides.content.TidesParticles.GLINT, rgb);
	}

	static net.minecraft.core.particles.ColorParticleOption mote(int rgb) {
		return dev.grimm.tides.content.TidesParticles.of(dev.grimm.tides.content.TidesParticles.MOTE, rgb);
	}

	static net.minecraft.core.particles.ColorParticleOption wisp(int rgb) {
		return dev.grimm.tides.content.TidesParticles.of(dev.grimm.tides.content.TidesParticles.WISP, rgb);
	}

	static net.minecraft.core.particles.ColorParticleOption shard(int rgb) {
		return dev.grimm.tides.content.TidesParticles.of(dev.grimm.tides.content.TidesParticles.SHARD, rgb);
	}

	/** Smoke is the patron's colour dulled towards grey, so that it sits in the world and does not glow. */
	static net.minecraft.core.particles.ColorParticleOption veil(int rgb) {
		return dev.grimm.tides.content.TidesParticles.of(dev.grimm.tides.content.TidesParticles.VEIL, dull(rgb, 0x8A8A92, 0.55));
	}

	static int dull(int rgb, int with, double amount) {
		int out = 0;
		for (int shift = 16; shift >= 0; shift -= 8) {
			out |= (int) (((rgb >> shift) & 255) * (1 - amount) + ((with >> shift) & 255) * amount) << shift;
		}
		return out;
	}

	/**
	 * The ground answers a heavy blow: pieces of the very blocks under it fly up and out, and dust in
	 * the colour of that ground rolls away in a ring. {@code force} is 1 for a heavy blow.
	 */
	static void impact(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 at, double radius, float force) {
		net.minecraft.core.BlockPos ground = net.minecraft.core.BlockPos.containing(at).below();
		net.minecraft.world.level.block.state.BlockState state = level.getBlockState(ground);
		for (int i = 0; i < 3 && state.isAir(); i++) {
			ground = ground.below();
			state = level.getBlockState(ground);
		}
		if (state.isAir() || state.getRenderShape() == net.minecraft.world.level.block.RenderShape.INVISIBLE) {
			return;
		}
		var chips = new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, state);
		var random = level.getRandom();
		double y = ground.getY() + 1.05;
		int pieces = Math.min(36, (int) (8 * force + radius * 3));
		for (int i = 0; i < pieces; i++) {
			double angle = random.nextDouble() * Math.PI * 2;
			double distance = radius * (0.2 + random.nextDouble() * 0.8);
			double out = 0.07 + random.nextDouble() * 0.1 * force;
			level.sendParticles(chips, at.x + Math.cos(angle) * distance, y, at.z + Math.sin(angle) * distance, 0,
					Math.cos(angle) * out, 0.18 + random.nextDouble() * 0.22 * force, Math.sin(angle) * out, 1);
		}
		int colour = state.getMapColor(level, ground).col;
		var dust = veil(dull(colour, 0xB0A898, 0.25));
		int puffs = 6 + (int) (radius * 2);
		for (int i = 0; i < puffs; i++) {
			double angle = Math.PI * 2 * i / puffs + random.nextDouble() * 0.3;
			level.sendParticles(dust, at.x + Math.cos(angle) * radius * 0.35, y + 0.1, at.z + Math.sin(angle) * radius * 0.35, 0,
					Math.cos(angle) * 0.16 * force, 0.02, Math.sin(angle) * 0.16 * force, 1);
		}
	}

	/** The ground lifted by a held gale: bits of the blocks rise in a spiral at the sphere's edge. */
	static void lift(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 centre, double radius, long time) {
		net.minecraft.core.BlockPos ground = net.minecraft.core.BlockPos.containing(centre).below();
		for (int i = 0; i < 3 && level.getBlockState(ground).isAir(); i++) {
			ground = ground.below();
		}
		var state = level.getBlockState(ground);
		if (state.isAir()) {
			return;
		}
		var chips = new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, state);
		for (int i = 0; i < 3; i++) {
			double angle = time * 0.45 + i * Math.PI * 2 / 3;
			double r = radius * (0.35 + 0.5 * ((time + i * 5) % 14) / 14.0);
			level.sendParticles(chips, centre.x + Math.cos(angle) * r, ground.getY() + 1.05, centre.z + Math.sin(angle) * r, 0,
					-Math.sin(angle) * 0.12, 0.12, Math.cos(angle) * 0.12, 1);
		}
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

	static long now(ServerPlayer player) {
		return player.level().getGameTime();
	}

	/** An ability that only changes attributes. */
	static Ability passive(String name, Function<AbilityContext, List<Ability.Bonus>> bonuses) {
		return new Ability() {
			private final ResourceLocation id = TidesSMP.id(name);

			@Override
			public ResourceLocation id() {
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
			private final ResourceLocation id = TidesSMP.id(name);

			@Override
			public ResourceLocation id() {
				return id;
			}

			@Override
			public boolean activate(AbilityContext context) {
				return activate.test(context);
			}
		};
	}

	/** A skill (R): never charged by the gauge. */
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

			private final ResourceLocation id = TidesSMP.id(name);

			@Override
			public ResourceLocation id() {
				return id;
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

	/** An Ultimate (V): needs and empties a full Art gauge, and has no cooldown. */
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

			private final ResourceLocation id = TidesSMP.id(name);

			@Override
			public ResourceLocation id() {
				return id;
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
	 * begins when the ability ends. Frames and wounds change the cooldown, not the ability.
	 */
	static void cooldown(ServerPlayer player, String ability, int busy, double seconds) {
		ResourceLocation id = TidesSMP.id(ability);
		int cooldown = AbilityService.COOLDOWN_MODIFIER.invoker().modify(player, null, ticks(seconds));
		AbilityService.startCooldown(player, id, busy + cooldown);
	}

	/** True if this ability is in its slot: whatever an ability does outside its own key depends on it. */
	static boolean has(net.minecraft.world.entity.player.Player player, Ability ability) {
		return dev.grimm.tides.ability.LoadoutService.has(player, ability);
	}

	static void show(String effect, Entity source, Entity target) {
		Vfx.play(TidesSMP.id(effect), source, target);
	}

	static void sound(Entity at, SoundEvent sound, float volume, float pitch) {
		at.level().playSound(null, at.getX(), at.getY(), at.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
	}
}
