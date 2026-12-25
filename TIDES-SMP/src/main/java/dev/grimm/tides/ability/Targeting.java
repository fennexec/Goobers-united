package dev.grimm.tides.ability;

import dev.grimm.tides.ally.AllyService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** The single place where abilities decide who is friend and who may be harmed. */
public final class Targeting {

	private Targeting() {}

	/** The caster and the caster's allies. */
	public static boolean isFriendly(ServerPlayer caster, Entity target) {
		return target == caster || target instanceof Player
				&& AllyService.get(caster.level().getServer()).areAllies(caster.getUUID(), target.getUUID());
	}

	/** For hostile target selection and damage. */
	public static boolean canHarm(ServerPlayer caster, Entity target) {
		return !isFriendly(caster, target) && target.isAlive() && !target.isSpectator();
	}

	public static List<LivingEntity> harmfulTargets(ServerPlayer caster, AABB area) {
		return caster.level().getEntitiesOfClass(LivingEntity.class, area, target -> canHarm(caster, target));
	}

	public static List<LivingEntity> beneficialTargets(ServerPlayer caster, AABB area) {
		return caster.level().getEntitiesOfClass(LivingEntity.class, area,
				target -> isFriendly(caster, target) && target.isAlive() && !target.isSpectator());
	}
}
