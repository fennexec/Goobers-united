package dev.malady.anatomy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.Malady;
import dev.malady.hunting.Hunting;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where the parts of a body and its organs are. From {@code data/<namespace>/malady/anatomy/*.json}, so data packs and other mods can add theirs; {@code tools/anatomy.py} makes Malady's.
 * Measured in pixels, 16 to a block, on a body that stands: x to its own left, y up from the ground, z to where it looks.
 *
 * @param scale by how much its renderer changes the size of the model
 */
public record Anatomy(HolderSet<EntityType<?>> entities, float scale, List<Part> parts) {
	public static final ResourceKey<Registry<Anatomy>> REGISTRY = ResourceKey.createRegistryKey(Malady.id("anatomy"));
	/** What passes a part this closely, in pixels, still grazes it: the server does not know how far a leg is swung just now. */
	private static final double GRAZE = 2.5;
	private static final double GRAZED_DEPTH = 0.04;

	/** @param from the corner with the lowest values */
	public record Box(Vector3f from, Vector3f to) {
		static final Codec<Box> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				ExtraCodecs.VECTOR3F.fieldOf("from").forGetter(Box::from),
				ExtraCodecs.VECTOR3F.fieldOf("to").forGetter(Box::to)
		).apply(instance, Box::new));
	}

	public record Inside(Organ organ, Box box) {
		static final Codec<Inside> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Organ.CODEC.fieldOf("organ").forGetter(Inside::organ),
				Box.CODEC.fieldOf("box").forGetter(Inside::box)
		).apply(instance, Inside::new));
	}

	/**
	 * @param part  what it counts as: the front legs of animals are arms
	 * @param pivot around which it is tilted and turns
	 * @param pitch how far it is always tilted, in degrees, as the neck of a horse
	 * @param looks whether it turns with the eyes
	 */
	public record Part(BodyPart part, Box box, Vector3f pivot, float pitch, boolean looks, List<Inside> inside) {
		static final Codec<Part> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				BodyPart.CODEC.fieldOf("part").forGetter(Part::part),
				Box.CODEC.fieldOf("box").forGetter(Part::box),
				ExtraCodecs.VECTOR3F.optionalFieldOf("pivot", new Vector3f()).forGetter(Part::pivot),
				Codec.FLOAT.optionalFieldOf("pitch", 0f).forGetter(Part::pitch),
				Codec.BOOL.optionalFieldOf("looks", false).forGetter(Part::looks),
				Inside.CODEC.listOf().optionalFieldOf("inside", List.of()).forGetter(Part::inside)
		).apply(instance, Part::new));
	}

	public static final Codec<Anatomy> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			RegistryCodecs.homogeneousList(Registries.ENTITY_TYPE).fieldOf("entities").forGetter(Anatomy::entities),
			Codec.floatRange(0.01f, 100).optionalFieldOf("scale", 1f).forGetter(Anatomy::scale),
			Part.CODEC.listOf().fieldOf("parts").forGetter(Anatomy::parts)
	).apply(instance, Anatomy::new));

	public static void register() {
		DynamicRegistries.registerSynced(REGISTRY, CODEC);
	}

	/** That of an entity as it is now, or null if none is known. Nobody knows how someone lies in a bed either. */
	@Nullable
	public static Anatomy of(LivingEntity entity) {
		if (entity.getPose() == Pose.SLEEPING) {
			return null;
		}
		var all = entity.registryAccess().lookup(REGISTRY);
		if (all.isPresent()) {
			for (Anatomy anatomy : all.get()) {
				if (entity.getType().is(anatomy.entities)) {
					return anatomy;
				}
			}
		}
		return null;
	}

	/**
	 * What lies on a way through someone. Works on both sides. To ask for where they were before, move the start of the way instead.
	 *
	 * @param way its direction; the length does not matter
	 * @return null if nothing is known about such a body
	 */
	@Nullable
	public static Passage passage(LivingEntity entity, Vec3 from, Vec3 way) {
		Anatomy anatomy = of(entity);
		return anatomy == null ? null : anatomy.through(entity, from, way.normalize());
	}

	private Passage through(LivingEntity entity, Vec3 from, Vec3 way) {
		List<Passage.Stretch> met = new ArrayList<>();
		Passage.Stretch grazed = null;
		for (Part part : parts) {
			// Scaled evenly, so distances along the way stay the same number
			Matrix4d back = place(entity, part, entity.position()).invert();
			Vector3d start = back.transformPosition(new Vector3d(from.x, from.y, from.z));
			Vector3d along = back.transformDirection(new Vector3d(way.x, way.y, way.z));
			double[] near = clip(part.box, GRAZE, start, along);
			if (near == null) {
				continue;
			}
			double[] flesh = clip(part.box, 0, start, along);
			if (flesh == null) {
				if (grazed == null || near[0] < grazed.in()) {
					double middle = (near[0] + near[1]) / 2;
					grazed = new Passage.Stretch(part.part, null, Math.max(0, middle - GRAZED_DEPTH / 2), middle + GRAZED_DEPTH / 2);
				}
				continue;
			}
			met.add(new Passage.Stretch(part.part, null, flesh[0], flesh[1]));
			for (Inside inside : part.inside) {
				double[] organ = clip(inside.box, 0, start, along);
				if (organ != null) {
					met.add(new Passage.Stretch(part.part, inside.organ, organ[0], organ[1]));
				}
			}
		}
		if (met.isEmpty()) {
			return grazed == null ? Passage.MISS : new Passage(List.of(grazed));
		}
		met.sort(Comparator.comparingDouble(Passage.Stretch::in)); // keeps a part before what lies in it
		return new Passage(List.copyOf(met));
	}

	/** Where a line is in a box, or null. */
	@Nullable
	private static double[] clip(Box box, double more, Vector3d start, Vector3d along) {
		double in = 0;
		double out = Double.MAX_VALUE;
		for (int axis = 0; axis < 3; axis++) {
			double low = box.from.get(axis) - more - start.get(axis);
			double high = box.to.get(axis) + more - start.get(axis);
			double speed = along.get(axis);
			if (Math.abs(speed) < 1.0E-9) {
				if (low > 0 || high < 0) {
					return null;
				}
				continue;
			}
			in = Math.max(in, Math.min(low / speed, high / speed));
			out = Math.min(out, Math.max(low / speed, high / speed));
		}
		return in < out ? new double[] {in, out} : null;
	}

	private enum Stance {
		UPRIGHT, CROUCHING,
		/** Flat on the belly, as in water. */
		SWIMMING,
		/** On the belly, with the head up and the arms ahead. */
		CRAWLING,
		/** Unconscious on the back, the feet where the body looks. */
		LYING;

		static Stance of(LivingEntity entity) {
			if (entity instanceof Player player && Trauma.collapsed(player)) {
				return LYING;
			}
			return switch (entity.getPose()) {
				case SWIMMING -> entity.isInWater() ? SWIMMING : CRAWLING;
				case FALL_FLYING, SPIN_ATTACK -> SWIMMING;
				default -> entity instanceof Player && entity.isCrouching() ? CROUCHING : UPRIGHT;
			};
		}
	}

	/** From the pixels of the whole body into the world: what {@link #place} does before the parts move against each other. */
	public Matrix4d body(LivingEntity entity, Vec3 feet) {
		double grown = entity.getScale() * entity.getAgeScale();
		Matrix4d place = new Matrix4d().translation(feet.x, feet.y, feet.z).rotateY(Math.toRadians(-entity.yBodyRot));
		switch (Stance.of(entity)) {
			case SWIMMING -> place.translate(0, 0.3 * grown, -grown).rotateX(Math.PI / 2);
			case CRAWLING -> place.translate(0, 0.13 * grown, -grown).rotateX(Math.PI / 2);
			case LYING -> place.translate(0, 0.13 * grown, 0.7 * grown).rotateX(-Math.PI / 2);
			default -> {
				if (Hunting.carcass(entity) != null) { // on its side, as LivingEntityRenderer turns the dead
					double fallen = Math.min(1, Math.sqrt(Math.max(0, entity.deathTime - 1) / 20.0 * 1.6));
					place.translate(-tall() / 2 * grown * fallen, thick() / 2 * grown * fallen, 0).rotateZ(-Math.PI / 2 * fallen);
				} else if (Hunting.down(entity)) {
					place.translate(0, -sinks() * grown, 0);
				}
			}
		}
		return place.scale(scale * grown / 16);
	}

	/** How high it stands, in blocks. */
	public double tall() {
		return parts.stream().mapToDouble(part -> part.box.to.y).max().orElse(0) * scale / 16;
	}

	/** From side to side, in blocks. */
	public double thick() {
		return parts.stream().mapToDouble(part -> Math.max(part.box.to.x, -part.box.from.x)).max().orElse(0) * 2 * scale / 16;
	}

	/** How far an animal goes down when it lies on its folded legs, in blocks. */
	public double sinks() {
		return parts.stream().filter(part -> part.part == BodyPart.TORSO).mapToDouble(part -> part.box.from.y).min().orElse(0) * 0.85 * scale / 16;
	}

	/**
	 * From the pixels of a part into the world, in the stance the entity has.
	 *
	 * @param feet where the entity is, which on the client lies between two ticks
	 */
	public Matrix4d place(LivingEntity entity, Part part, Vec3 feet) {
		Stance stance = Stance.of(entity);
		Matrix4d place = body(entity, feet);
		boolean arm = part.part == BodyPart.RIGHT_ARM || part.part == BodyPart.LEFT_ARM;
		double tilt = part.pitch;
		if (stance == Stance.CROUCHING) {
			tilt += crouch(place, part);
		} else if (stance == Stance.CRAWLING) {
			if (arm) { // from raised shoulders down to the ground
				place.translate(0, 1.5, -3);
				tilt += 200;
			} else if (part.part == BodyPart.HEAD) {
				place.translate(0, -1.7, -2.7);
				tilt -= 90;
			}
		}
		place.translate(part.pivot.x, part.pivot.y, part.pivot.z);
		boolean up = stance == Stance.UPRIGHT || stance == Stance.CROUCHING;
		if (part.looks && up) {
			place.rotateY(Math.toRadians(entity.yBodyRot - entity.yHeadRot));
			tilt += entity.getXRot();
		}
		place.rotateX(Math.toRadians(tilt));
		if (arm && stance == Stance.LYING) { // spread
			place.rotateZ(Math.toRadians(part.part == BodyPart.LEFT_ARM ? 45 : -45));
		}
		if (part.looks && stance == Stance.CRAWLING) {
			place.rotateY(Math.toRadians(entity.yBodyRot - entity.yHeadRot)).rotateX(Math.toRadians(entity.getXRot()));
		}
		return place.translate(-part.pivot.x, -part.pivot.y, -part.pivot.z);
	}

	/** Moves a part as HumanoidModel does. @return how far it is tilted besides */
	private static double crouch(Matrix4d place, Part part) {
		switch (part.part) {
			case HEAD -> place.translate(0, -6.2, 0);
			case TORSO -> {
				place.translate(0, -5.2, 0);
				return 28.6;
			}
			case RIGHT_ARM, LEFT_ARM -> {
				place.translate(0, -5.2, 0);
				return 23;
			}
			default -> place.translate(0, 0, -4);
		}
		return 0;
	}
}
