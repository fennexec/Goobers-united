package dev.grimm.tides.client.vfx;

import dev.grimm.tides.TidesSMP;
import net.minecraft.world.entity.Entity;
import dev.grimm.tides.vfx.VfxDefinition;
import dev.grimm.tides.vfx.VfxPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The effects alive on this client: ages them, plays their cues and removes them. */
public final class VfxManager {

	/** More than this and the oldest is dropped. */
	private static final int MAX_INSTANCES = 32;
	private static final double MAX_DISTANCE = 96;

	private static final List<VfxInstance> INSTANCES = new ArrayList<>();
	private static final Set<ResourceLocation> REPORTED = new HashSet<>();
	private static final RandomSource RANDOM = RandomSource.create();
	private static ClientLevel level;

	private VfxManager() {}

	static void play(Minecraft client, VfxPayloads.Play payload) {
		VfxDefinition definition = VfxLibrary.find(payload.effect());
		if (definition == null) {
			if (REPORTED.add(payload.effect())) {
				TidesSMP.LOGGER.warn("No visual effect named {} in any resource pack", payload.effect());
			}
			return;
		}
		if (level != client.level) {
			INSTANCES.clear();
			level = client.level;
		}
		if (level != null && client.player != null
				&& client.player.position().distanceToSqr(payload.sourcePos()) < MAX_DISTANCE * MAX_DISTANCE) {
			start(new VfxInstance(payload, definition, false));
		}
	}

	private static void start(VfxInstance instance) {
		if (INSTANCES.size() >= MAX_INSTANCES) {
			INSTANCES.removeFirst();
		}
		instance.follow(level, 1);
		INSTANCES.add(instance);
		runCues(instance);
	}

	/** An effect that should be running on an entity for as long as some state lasts. */
	private record Ambient(int entity, ResourceLocation effect) {}

	/**
	 * The only lasting visual would be what an ability has done to someone. Having abilities chosen puts nothing around a player.
	 */
	private static void ambient(Minecraft client) {
		Set<Ambient> wanted = new HashSet<>();
		// No class leaves a lasting visual on others yet; the hook stays for ones that will.
		INSTANCES.removeIf(i -> i.ambient && !wanted.contains(new Ambient(i.sourceId(), i.effect())));
		for (Ambient ambient : wanted) {
			if (INSTANCES.stream().anyMatch(i -> i.ambient && i.sourceId() == ambient.entity()
					&& i.effect().equals(ambient.effect()))) {
				continue;
			}
			VfxDefinition definition = VfxLibrary.find(ambient.effect());
			Entity entity = level.getEntity(ambient.entity());
			if (definition != null && entity != null) {
				start(new VfxInstance(new VfxPayloads.Play(0, ambient.effect(), entity.getId(), entity.position(),
						entity.getId(), entity.position()), definition, true));
			}
		}
	}

	static void stop(int id) {
		INSTANCES.removeIf(instance -> instance.id == id);
	}

	static void clear() {
		INSTANCES.clear();
		REPORTED.clear();
	}

	static List<VfxInstance> instances() {
		return INSTANCES;
	}

	/** How many effects are alive. */
	public static int active() {
		return INSTANCES.size();
	}

	static void tick(Minecraft client) {
		// Leaving a world or changing dimension ends everything.
		if (client.level != level) {
			INSTANCES.clear();
			level = client.level;
		}
		if (level == null || client.isPaused()) {
			return;
		}
		INSTANCES.removeIf(instance -> ++instance.age >= instance.definition.duration());
		for (VfxInstance instance : INSTANCES) {
			instance.follow(level, 1);
			runCues(instance);
			spawnTrails(instance);
		}
		if (client.player != null) {
			ambient(client);
		}
	}

	private static void runCues(VfxInstance instance) {
		for (VfxDefinition.Cue cue : instance.definition.cues()) {
			if (!cue.firesAt(instance.age)) {
				continue;
			}
			Vec3 at = instance.position(cue.anchor(), cue.offset());
			cue.sound().ifPresent(sound -> playSound(sound.id(), at, sound.volume(), sound.pitch()));
			if (cue.shake() > 0) {
				CameraShake.kick(cue.shake(), at);
			}
			cue.particles().ifPresent(burst -> {
				ParticleOptions particle = particle(burst.particle(), burst.color().orElse(0xFFFFFF));
				for (int i = 0; particle != null && i < burst.count(); i++) {
					emit(particle, at, burst, i);
				}
			});
		}
	}

	private static void emit(ParticleOptions particle, Vec3 at, VfxDefinition.Burst burst, int index) {
		double angle = Math.PI * 2 * index / burst.count();
		double size = burst.spread();
		double speed = burst.speed();
		Vec3 from = at;
		Vec3 velocity = Vec3.ZERO;
		switch (burst.shape()) {
			case SCATTER -> {
				from = at.add(spread(size), spread(size), spread(size));
				velocity = new Vec3(spread(speed), spread(speed), spread(speed));
			}
			case RING -> {
				Vec3 out = new Vec3(Math.cos(angle), 0, Math.sin(angle));
				from = at.add(out.scale(size));
				velocity = out.scale(speed);
			}
			case INWARD -> {
				Vec3 out = new Vec3(spread(1), spread(1), spread(1)).normalize();
				from = at.add(out.scale(size));
				velocity = out.scale(-speed);
			}
			case RISE -> {
				double radius = size * Math.sqrt(RANDOM.nextDouble());
				from = at.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
				velocity = new Vec3(0, speed * (0.5 + RANDOM.nextDouble()), 0);
			}
		}
		level.addParticle(particle, from.x, from.y, from.z, velocity.x, velocity.y, velocity.z);
	}

	private static void spawnTrails(VfxInstance instance) {
		for (VfxActor actor : instance.actors) {
			int time = instance.age - actor.definition.start();
			if (time < 0 || time >= actor.definition.duration()) {
				continue;
			}
			actor.definition.trail().ifPresent(trail -> {
				ParticleOptions particle = particle(trail.particle(), trail.color().orElse(0xFFFFFF));
				if (particle != null && time % trail.interval() == 0) {
					Vec3 at = actor.definition.positionAt(time, instance::position);
					level.addParticle(particle, at.x, at.y, at.z, 0, 0, 0);
				}
			});
		}
	}

	private static double spread(double amount) {
		return (RANDOM.nextDouble() * 2 - 1) * amount;
	}

	/** Any sound in any {@code sounds.json}; it does not have to be registered in code. */
	static void playSound(ResourceLocation id, Vec3 at, float volume, float pitch) {
		if (level != null) {
			level.playLocalSound(at.x, at.y, at.z, SoundEvent.createVariableRangeEvent(id), SoundSource.PLAYERS,
					volume, pitch, false);
		}
	}

	static ParticleOptions particle(ResourceLocation id) {
		return particle(id, 0xFFFFFF);
	}

	/** Plain particles, and the mod's tinted ones in this colour. Particles that need other settings are not supported. */
	static ParticleOptions particle(ResourceLocation id, int rgb) {
		var type = BuiltInRegistries.PARTICLE_TYPE.getValue(id);
		if (type instanceof ParticleOptions options) {
			return options;
		}
		if (type != null && TidesParticleColours.tinted(type)) {
			@SuppressWarnings("unchecked")
			var tinted = (net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.ColorParticleOption>) type;
			return dev.grimm.tides.content.TidesParticles.of(tinted, rgb);
		}
		if (REPORTED.add(id)) {
			TidesSMP.LOGGER.warn("{} is not a simple particle", id);
		}
		return null;
	}
}
