package dev.malady.injury;

import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Where an injury is. Worlds are saved with the ids: never rename one. */
public enum BodyPart implements StringRepresentable {
	HEAD("head", 8),
	TORSO("torso", 36),
	RIGHT_ARM("right_arm", 15),
	LEFT_ARM("left_arm", 15),
	RIGHT_LEG("right_leg", 13),
	LEFT_LEG("left_leg", 13);

	public static final StringRepresentable.EnumCodec<BodyPart> CODEC = StringRepresentable.fromEnum(BodyPart::values);

	/** From the middle of the body, in blocks. What is hit are boxes, which are narrower than the arms reach. */
	private static final double ARMS_FROM = 0.2;

	private final String id;
	private final int hitChance;

	BodyPart(String id, int hitChance) {
		this.id = id;
		this.hitChance = hitChance;
	}

	@Override
	public String getSerializedName() {
		return id;
	}

	/** The part a blow lands on, by its size. */
	public static BodyPart hit(RandomSource random) {
		int at = random.nextInt(100);
		for (BodyPart part : values()) {
			at -= part.hitChance;
			if (at < 0) {
				return part;
			}
		}
		return TORSO;
	}

	/**
	 * The part that something hits at a place in the world: where a bullet enters a player, say. By chance for whoever swims, crawls or lies.
	 */
	public static BodyPart at(Player player, Vec3 place) {
		if (player.getBbHeight() < 1.2f) {
			return hit(player.getRandom());
		}
		double height = (place.y - player.getY()) / player.getBbHeight();
		double yaw = Math.toRadians(player.yBodyRot);
		double right = (place.x - player.getX()) * -Math.cos(yaw) + (place.z - player.getZ()) * -Math.sin(yaw);
		if (height >= 0.75) {
			return HEAD;
		}
		if (height < 0.375) {
			return right > 0 ? RIGHT_LEG : LEFT_LEG;
		}
		return right > ARMS_FROM ? RIGHT_ARM : right < -ARMS_FROM ? LEFT_ARM : TORSO;
	}

	public static BodyPart arm(RandomSource random) {
		return random.nextBoolean() ? RIGHT_ARM : LEFT_ARM;
	}

	public static BodyPart leg(RandomSource random) {
		return random.nextBoolean() ? RIGHT_LEG : LEFT_LEG;
	}
}
