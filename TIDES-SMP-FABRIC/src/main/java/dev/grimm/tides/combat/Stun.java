package dev.grimm.tides.combat;

import dev.grimm.tides.TidesSMP;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Holds a creature completely still for a while: no walking, jumping or flying. Not saved. */
public final class Stun {

	private static final ResourceLocation ID = TidesSMP.id("stun");
	private static final List<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>> HELD =
			List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH, Attributes.FLYING_SPEED);
	private static final Map<LivingEntity, Long> STUNS = new HashMap<>();

	private Stun() {}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(Stun::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> STUNS.clear());
	}

	public static void apply(LivingEntity target, int ticks) {
		if (ticks <= 0) {
			return;
		}
		for (var attribute : HELD) {
			var instance = target.getAttribute(attribute);
			if (instance != null) {
				instance.addOrUpdateTransientModifier(new AttributeModifier(ID, -1,
						AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
			}
		}
		STUNS.put(target, target.level().getGameTime() + ticks);
	}

	public static boolean stunned(LivingEntity entity) {
		return STUNS.containsKey(entity);
	}

	private static void release(LivingEntity target) {
		for (var attribute : HELD) {
			var instance = target.getAttribute(attribute);
			if (instance != null) {
				instance.removeModifier(ID);
			}
		}
		STUNS.remove(target);
	}

	private static void tick(MinecraftServer server) {
		for (LivingEntity target : List.copyOf(STUNS.keySet())) {
			if (target.isRemoved() || !target.isAlive() || target.level().getGameTime() >= STUNS.get(target)) {
				release(target);
			} else {
				var motion = target.getDeltaMovement();
				target.setDeltaMovement(0, Math.min(motion.y, 0), 0);
			}
		}
	}
}
