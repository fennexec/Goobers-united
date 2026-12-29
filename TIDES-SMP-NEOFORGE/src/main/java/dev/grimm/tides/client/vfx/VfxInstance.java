package dev.grimm.tides.client.vfx;

import dev.grimm.tides.vfx.VfxDefinition;
import dev.grimm.tides.vfx.VfxPayloads;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** One effect being shown. It exists only on this client and only for its duration. */
final class VfxInstance {

	final int id;
	final VfxDefinition definition;
	final List<VfxActor> actors;
	private final int sourceId;
	private final int targetId;
	private Vec3 sourcePos;
	private Vec3 targetPos;
	private double sourceHalfHeight;
	private double targetHalfHeight;
	/** For an effect an entity plays on itself: the way it was facing when it began. */
	private Vec3 heading;
	/** Ambient effects are derived from player state on this client and are not sent by the server. */
	final boolean ambient;
	private final net.minecraft.resources.ResourceLocation effect;
	int age;

	VfxInstance(VfxPayloads.Play payload, VfxDefinition definition, boolean ambient) {
		this.id = payload.instance();
		this.definition = definition;
		this.actors = definition.actors().stream().map(VfxActor::new).toList();
		this.sourceId = payload.sourceId();
		this.targetId = payload.targetId();
		this.sourcePos = payload.sourcePos();
		this.targetPos = payload.targetPos();
		this.ambient = ambient;
		this.effect = payload.effect();
	}

	net.minecraft.resources.ResourceLocation effect() {
		return effect;
	}

	int sourceId() {
		return sourceId;
	}

	/** Follow the two entities; keep the last position of one that has gone. */
	void follow(ClientLevel level, float partialTick) {
		Entity source = level.getEntity(sourceId);
		Entity target = level.getEntity(targetId);
		if (source != null) {
			sourceHalfHeight = source.getBbHeight() / 2;
			sourcePos = source.getPosition(partialTick).add(0, sourceHalfHeight, 0);
			if (heading == null && sourceId == targetId) {
				heading = Vec3.directionFromRotation(0, source.getYRot());
			}
		}
		if (target != null) {
			targetHalfHeight = target.getBbHeight() / 2;
			targetPos = target.getPosition(partialTick).add(0, targetHalfHeight, 0);
		}
	}

	Vec3 position(VfxDefinition.Anchor anchor, Vec3 offset) {
		return VfxDefinition.place(anchor(anchor), heading == null ? sourcePos : targetPos.subtract(heading),
				targetPos, offset);
	}

	Vec3 anchor(VfxDefinition.Anchor anchor) {
		return switch (anchor) {
			case SOURCE -> sourcePos;
			case TARGET -> targetPos;
			case SOURCE_FEET -> sourcePos.add(0, -sourceHalfHeight, 0);
			case TARGET_FEET -> targetPos.add(0, -targetHalfHeight, 0);
		};
	}
}
