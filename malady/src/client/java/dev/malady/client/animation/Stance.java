package dev.malady.client.animation;

import dev.malady.injury.BodyPart;
import net.minecraft.client.animation.AnimationDefinition;

/** How someone stands or kneels to treat a wound. */
public enum Stance {
	HEAD(PlayerAnimations.TEND_HEAD, 0),
	TORSO(PlayerAnimations.TEND_TORSO, 0),
	RIGHT_ARM(PlayerAnimations.TEND_RIGHT_ARM, 0),
	LEFT_ARM(PlayerAnimations.TEND_LEFT_ARM, 0),
	RIGHT_LEG(PlayerAnimations.TEND_RIGHT_LEG, 0.4f),
	LEFT_LEG(PlayerAnimations.TEND_LEFT_LEG, 0.4f),
	/** Another player who lies on the ground, or whose leg it is. */
	LYING(PlayerAnimations.TEND_LYING, 0.5f),
	/** Another player who stands. */
	FRONT(PlayerAnimations.TEND_FRONT, 0);

	private final AnimationDefinition animation;
	private final float kneels;

	Stance(AnimationDefinition animation, float kneels) {
		this.animation = animation;
		this.kneels = kneels;
	}

	public AnimationDefinition animation() {
		return animation;
	}

	/** How far the eyes go down, in blocks. */
	public float kneels() {
		return kneels;
	}

	/** How far from a wound of another player one stands, in blocks, so that the hands are at it. */
	public double distance(BodyPart part) {
		if (this == LYING) {
			return part == BodyPart.LEFT_LEG || part == BodyPart.RIGHT_LEG ? 0.95 : 0.65;
		}
		return part == BodyPart.HEAD ? 0.7 : part == BodyPart.TORSO ? 0.9 : 0.7;
	}

	public static Stance of(BodyPart part, boolean self, boolean lies) {
		if (!self) {
			return lies || part == BodyPart.LEFT_LEG || part == BodyPart.RIGHT_LEG ? LYING : FRONT;
		}
		return switch (part) {
			case HEAD -> HEAD;
			case TORSO -> TORSO;
			case RIGHT_ARM -> RIGHT_ARM;
			case LEFT_ARM -> LEFT_ARM;
			case RIGHT_LEG -> RIGHT_LEG;
			case LEFT_LEG -> LEFT_LEG;
		};
	}
}
