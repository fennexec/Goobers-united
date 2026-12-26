package dev.malady.injury;

import dev.malady.Malady;
import dev.malady.anatomy.Anatomy;
import dev.malady.anatomy.Organ;
import dev.malady.anatomy.Passage;
import dev.malady.api.Health;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Which wounds some damage leaves. */
final class Wounds {
	private static final TagKey<EntityType<?>> BITES = TagKey.create(Registries.ENTITY_TYPE, Malady.id("bites"));
	private static final TagKey<EntityType<?>> BLUNT = TagKey.create(Registries.ENTITY_TYPE, Malady.id("blunt"));

	/** How deep an arrow goes, in blocks. */
	private static final double ARROW_DEPTH = 0.22;
	private static final float RIBS_HOLD = 0.45f;

	private Wounds() {
	}

	/** The wounds, or none if the damage hurts the body as a whole: drowning, poison, hunger. */
	static List<Injury> of(Player player, DamageSource source, float damage) {
		RandomSource random = player.getRandom();
		if (source.is(DamageTypes.HOT_FLOOR)) {
			return List.of(Injury.fresh(InjuryType.BURN, BodyPart.leg(random), damage * 6));
		}
		if (source.is(DamageTypes.FREEZE)) { // powder snow
			return List.of(Injury.fresh(InjuryType.FROSTBITE, random.nextInt(3) == 0 ? BodyPart.arm(random) : BodyPart.leg(random), damage * 10));
		}
		if (source.is(DamageTypes.LIGHTNING_BOLT)) {
			return List.of(Injury.fresh(InjuryType.BURN, BodyPart.TORSO, damage * 8), Injury.fresh(InjuryType.BURN, BodyPart.arm(random), damage * 8));
		}
		if (source.is(DamageTypeTags.IS_EXPLOSION)) {
			return explosion(damage, random);
		}
		if (source.is(DamageTypes.FIREBALL) || source.is(DamageTypes.UNATTRIBUTED_FIREBALL)) {
			return List.of(Injury.fresh(InjuryType.BURN, BodyPart.hit(random), damage * 9));
		}
		if (source.is(DamageTypeTags.IS_FIRE)) { // comes again and again, so the same few parts get worse
			return List.of(Injury.fresh(InjuryType.BURN, random.nextBoolean() ? BodyPart.TORSO : BodyPart.leg(random), damage * 6));
		}
		if (source.is(DamageTypeTags.IS_FALL)) {
			return fall(damage, random);
		}
		if (source.is(DamageTypes.FLY_INTO_WALL)) {
			return List.of(blow(BodyPart.HEAD, damage, random), blow(BodyPart.arm(random), damage, random));
		}
		if (source.is(DamageTypes.STALAGMITE)) {
			return List.of(Injury.fresh(InjuryType.DEEP_WOUND, BodyPart.leg(random), damage * 8));
		}
		if (source.is(DamageTypeTags.DAMAGES_HELMET)) { // falling blocks, anvils, stalactites
			return List.of(blow(BodyPart.HEAD, damage, random), blow(BodyPart.arm(random), damage / 2, random));
		}
		if (source.is(DamageTypes.CACTUS) || source.is(DamageTypes.SWEET_BERRY_BUSH) || source.is(DamageTypes.THORNS) || source.is(DamageTypes.STING)) {
			return List.of(Injury.fresh(InjuryType.SCRATCH, source.is(DamageTypes.SWEET_BERRY_BUSH) ? BodyPart.leg(random) : BodyPart.arm(random), damage * 12));
		}
		if (source.is(DamageTypes.SONIC_BOOM)) {
			return List.of(Injury.fresh(InjuryType.BRUISE, BodyPart.TORSO, damage * 8), Injury.fresh(InjuryType.BRUISE, BodyPart.HEAD, damage * 6));
		}
		if (source.is(DamageTypes.ARROW) || source.is(DamageTypes.TRIDENT)) {
			return arrow(player, source, damage);
		}
		if (source.is(DamageTypeTags.IS_PROJECTILE) && !source.is(DamageTypes.WITHER_SKULL)) {
			return List.of(blow(BodyPart.hit(random), damage, random));
		}
		if (source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MACE_SMASH)) {
			return List.of(melee(source, damage, random));
		}
		return List.of();
	}

	/** One that is strong enough may reach an organ. Bones hold it, but it can pass between two ribs. */
	private static List<Injury> arrow(Player player, DamageSource source, float damage) {
		RandomSource random = player.getRandom();
		Passage passage = way(player, source);
		Injury wound = Injury.fresh(InjuryType.DEEP_WOUND, passage == null ? BodyPart.hit(random) : passage.stretches().getFirst().part(), damage * 8).lodged();
		if (passage == null || !(player instanceof ServerPlayer hit) || random.nextFloat() > (damage - 2) / 8) {
			return List.of(wound);
		}
		double end = passage.in() + ARROW_DEPTH;
		for (Passage.Stretch bone : passage.organs()) {
			if (bone.organ().bone() && (bone.organ() != Organ.RIBS || random.nextFloat() < RIBS_HOLD)) {
				end = Math.min(end, bone.in()); // the spine as well: an arrow does not cut it
			}
		}
		List<Injury> all = new ArrayList<>(List.of(wound));
		all.addAll(Health.hurtInside(hit, passage.until(end), damage * 6));
		return all;
	}

	/** Of an arrow or a trident through a player, or null. */
	private static Passage way(Player player, DamageSource source) {
		Entity arrow = source.getDirectEntity();
		if (arrow != null && arrow.getDeltaMovement().lengthSqr() > 1.0E-4) {
			Vec3 way = arrow.getDeltaMovement().normalize();
			Passage passage = Anatomy.passage(player, arrow.position().subtract(way.scale(2)), way);
			if (passage != null && !passage.missed()) {
				return passage;
			}
		}
		return null;
	}

	private static Injury melee(DamageSource source, float damage, RandomSource random) {
		BodyPart part = BodyPart.hit(random);
		Entity attacker = source.getEntity();
		ItemStack weapon = attacker instanceof LivingEntity living ? living.getWeaponItem() : ItemStack.EMPTY;
		boolean blade = weapon.is(ItemTags.SWORDS) || weapon.is(ItemTags.AXES) || weapon.is(ItemTags.HOES);
		if (!blade && attacker != null) {
			if (attacker.getType().is(BLUNT) || attacker instanceof Player || source.is(DamageTypes.MACE_SMASH)) {
				return blow(part, damage, random);
			}
			if (attacker.getType().is(BITES) && random.nextFloat() < 0.4f) {
				return Injury.fresh(InjuryType.BITE, part, damage * 9);
			}
		}
		return damage >= 3 ? Injury.fresh(InjuryType.LACERATION, part, damage * 7) : Injury.fresh(InjuryType.SCRATCH, part, damage * 12);
	}

	/** Something blunt: a bruise, or a broken bone if it was hard. */
	private static Injury blow(BodyPart part, float damage, RandomSource random) {
		return random.nextFloat() < (damage - 6) / 10 ? Injury.fresh(InjuryType.BROKEN_BONE, part, 30 + damage * 4) : Injury.fresh(InjuryType.BRUISE, part, damage * 8);
	}

	/** Damage 1 is a fall of four blocks. */
	private static List<Injury> fall(float damage, RandomSource random) {
		List<Injury> wounds = new ArrayList<>();
		BodyPart first = BodyPart.leg(random);
		BodyPart second = first == BodyPart.LEFT_LEG ? BodyPart.RIGHT_LEG : BodyPart.LEFT_LEG;
		if (random.nextFloat() < (damage - 2) / 5) {
			wounds.add(Injury.fresh(InjuryType.BROKEN_BONE, first, 35 + damage * 4));
		} else {
			wounds.add(Injury.fresh(InjuryType.BRUISE, first, damage * 12));
		}
		if (random.nextFloat() < (damage - 7) / 6) {
			wounds.add(Injury.fresh(InjuryType.BROKEN_BONE, second, 25 + damage * 4));
		} else if (damage >= 3) {
			wounds.add(Injury.fresh(InjuryType.BRUISE, second, damage * 8));
		}
		if (damage >= 12) {
			wounds.add(blow(BodyPart.arm(random), damage, random));
			wounds.add(Injury.fresh(InjuryType.LACERATION, BodyPart.HEAD, damage * 3));
		}
		return wounds;
	}

	private static List<Injury> explosion(float damage, RandomSource random) {
		List<Injury> wounds = new ArrayList<>();
		int count = Math.clamp(1 + (int) (damage / 5), 1, 5);
		for (int i = 0; i < count; i++) {
			InjuryType type = switch (random.nextInt(4)) {
				case 0 -> InjuryType.BURN;
				case 1 -> InjuryType.DEEP_WOUND;
				default -> InjuryType.LACERATION;
			};
			wounds.add(Injury.fresh(type, BodyPart.hit(random), 10 + damage * 3));
		}
		return wounds;
	}
}
