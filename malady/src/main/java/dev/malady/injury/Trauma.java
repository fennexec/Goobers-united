package dev.malady.injury;

import com.mojang.serialization.Codec;
import dev.malady.Balance;
import dev.malady.Malady;
import dev.malady.agility.Agility;
import dev.malady.api.HealthEvents;
import dev.malady.api.Rate;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyRates;
import dev.malady.body.BodyStat;
import dev.malady.needs.Condition;
import dev.malady.needs.Needs;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;

import java.util.function.UnaryOperator;

/**
 * Being hurt. Damage leaves wounds and costs vitality instead of hearts; Minecraft's own health always stays full until death.
 * A body whose vitality or blood runs out collapses first. Being hurt again then, or collapsing twice in a short time, kills.
 */
public final class Trauma {
	/** Uses of the empty hand by a helper, five a second while the key is held. */
	public static final int HELP_NEEDED = 20;

	private static final float VITALITY_PER_WOUNDING_DAMAGE = 3.5f;
	private static final float VITALITY_PER_OTHER_DAMAGE = 5;
	/** A single blow that costs this much vitality kills at once, as a fall of 25 blocks. */
	private static final float KILLED_AT_ONCE = 150;
	private static final float COLLAPSE_BLOOD = 45;
	private static final float DEATH_BLOOD = 30;
	/** The first seconds after a collapse, in which nothing hurts: the blow that felled someone does not kill with the next. */
	private static final int SPARED_SECONDS = 3;
	private static final int WAKE_SECONDS = 40;
	/** A spine better than this carries again. */
	private static final float LEGLESS = 25;
	/** Vitality a second, with a lung pressed together completely. */
	private static final float SUFFOCATING = 0.5f;
	private static final float WAKE_CHANCE_WITHOUT_BLOOD = 0.35f;
	private static final float UNSEEN_CHANCE = 0.65f;
	/** For this long after waking up, the next collapse is death. */
	private static final int FRAIL_TICKS = 3600;

	private static final float VITALITY_PER_SECOND = 100 / 600f;
	private static final float BLOOD_PER_SECOND = 100 / 1200f;
	private static final float PAIN_RELIEF_PER_SECOND = 100 / 300f;
	private static final float ANTIBIOTICS_PER_SECOND = 100 / 600f;
	/** An infection this bad poisons the blood, which costs vitality. */
	private static final float SEPSIS = 85;
	private static final float SEPSIS_PER_SECOND = 0.35f;

	private static final ResourceKey<DamageType> BLEEDING = ResourceKey.create(Registries.DAMAGE_TYPE, Malady.id("bleeding"));
	private static final ResourceKey<DamageType> INFECTION = ResourceKey.create(Registries.DAMAGE_TYPE, Malady.id("infection"));
	private static final ResourceKey<DamageType> COLLAPSED = ResourceKey.create(Registries.DAMAGE_TYPE, Malady.id("collapse"));

	private static final AttachmentType<Injuries> INJURIES = AttachmentRegistry.create(Malady.id("injuries"), builder -> builder
			.persistent(Injuries.CODEC).syncWith(Injuries.STREAM_CODEC, AttachmentSyncPredicate.all()));
	private static final AttachmentType<Collapse> COLLAPSE = AttachmentRegistry.create(Malady.id("collapse"), builder -> builder
			.persistent(Collapse.CODEC).syncWith(Collapse.STREAM_CODEC, AttachmentSyncPredicate.all()));
	/** Awake, but lying on the back to be operated: since when, or since a surgeon last did something. */
	private static final AttachmentType<Long> ON_BACK = AttachmentRegistry.create(Malady.id("on_back"), builder -> builder.syncWith(ByteBufCodecs.VAR_LONG, AttachmentSyncPredicate.all()));
	/** So long after the last cut or stitch one gets up again. */
	private static final int LIES_STILL = 600;
	/** The game time until which the next collapse is death. */
	private static final AttachmentType<Long> FRAIL_UNTIL = AttachmentRegistry.createPersistent(Malady.id("frail_until"), Codec.LONG);

	private Trauma() {
	}

	/** Loads this class in time, and keeps the unconscious from doing anything. */
	public static void register() {
		AttackBlockCallback.EVENT.register((player, level, hand, pos, side) -> collapsed(player) ? InteractionResult.FAIL : InteractionResult.PASS);
		AttackEntityCallback.EVENT.register((player, level, hand, target, hit) -> collapsed(player) ? InteractionResult.FAIL : InteractionResult.PASS);
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> collapsed(player) ? InteractionResult.FAIL : InteractionResult.PASS);
		UseItemCallback.EVENT.register((player, level, hand) -> collapsed(player) ? InteractionResult.FAIL : InteractionResult.PASS);
		UseEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
			if (collapsed(player)) {
				return InteractionResult.FAIL;
			}
			if (hand == InteractionHand.MAIN_HAND && player.getMainHandItem().isEmpty() && !player.isSpectator() && target instanceof Player patient && collapsed(patient)) {
				if (player instanceof ServerPlayer helper && patient instanceof ServerPlayer helped) {
					help(helper, helped);
				}
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		});
	}

	// ------------------------------------------------------------------ what a body has, on both sides

	public static Injuries injuries(Player player) {
		return player.getAttachedOrElse(INJURIES, Injuries.NONE);
	}

	/** The collapse, or null. */
	public static Collapse collapse(Player player) {
		return player.getAttached(COLLAPSE);
	}

	public static boolean collapsed(Player player) {
		return player.hasAttached(COLLAPSE);
	}

	/** Whether a player lies on the back, unconscious or because they are operated. */
	public static boolean onBack(Player player) {
		return collapsed(player) || player.hasAttached(ON_BACK);
	}

	/** An awake patient who already lies on the floor turns around, or goes on lying there. */
	public static void layDown(ServerPlayer player) {
		if (!collapsed(player) && !player.isSleeping()) {
			player.setAttached(ON_BACK, player.level().getGameTime());
		}
	}

	/** Lets who was operated get up. */
	public static void letGo(ServerPlayer player) {
		player.removeAttached(ON_BACK);
	}

	/** What a player feels, 0 to 100. */
	public static float pain(Player player) {
		Body body = Bodies.get(player);
		return Math.clamp(injuries(player).pain() + body.get(BodyStat.ACHE) - body.get(BodyStat.PAIN_RELIEF), 0, 100);
	}

	/** Whether the legs give way, as the spine is hurt: whoever tries to get up only crawls. */
	public static boolean legless(Player player) {
		return !player.getAbilities().invulnerable && !player.isPassenger() && !player.isSleeping() && injuries(player).list().stream()
				.anyMatch(injury -> injury.type() == InjuryType.HURT_SPINE && injury.severity() > LEGLESS);
	}

	/** Nobody runs on a broken leg. */
	public static boolean canRun(Player player) {
		return !collapsed(player) && !legless(player) && injuries(player).broken(BodyPart.LEFT_LEG, BodyPart.RIGHT_LEG) <= 20;
	}

	/** The leg a player limps on, or null. */
	public static BodyPart limp(Player player) {
		Injuries injuries = injuries(player);
		float left = injuries.impairment(BodyPart.LEFT_LEG);
		float right = injuries.impairment(BodyPart.RIGHT_LEG);
		return Math.max(left, right) < 0.3f ? null : left > right ? BodyPart.LEFT_LEG : BodyPart.RIGHT_LEG;
	}

	/** The part of its stamina a hurt body still has. */
	public static float staminaFactor(Player player) {
		float breath = (1 - 0.4f * injuries(player).impairment(BodyPart.TORSO)) * (1 - injuries(player).breathless());
		float blood = Math.clamp((Bodies.get(player).get(BodyStat.BLOOD) - 20) / 60, 0.3f, 1);
		return breath * blood * (1 - 0.4f * pain(player) / 100);
	}

	// ------------------------------------------------------------------ being hurt

	/** Replaces all wounds: after a treatment, for example. */
	public static void change(ServerPlayer player, UnaryOperator<Injuries> change) {
		player.setAttached(INJURIES, change.apply(injuries(player)));
	}

	/** Adds a wound without the damage that would cause it. */
	public static void injure(ServerPlayer player, Injury injury) {
		injure(player, injury, null);
	}

	private static void injure(ServerPlayer player, Injury injury, DamageSource source) {
		player.setAttached(INJURIES, injuries(player).with(injury));
		HealthEvents.INJURED.invoker().injured(player, injury, source);
	}

	/**
	 * Damage, after armor, absorption and everything else that softens it.
	 *
	 * @return whether it kills
	 */
	public static boolean hurt(ServerPlayer player, DamageSource source, float amount) {
		if (source.is(BLEEDING) || source.is(COLLAPSED) || source.is(INFECTION) || amount >= 1000) {
			return true;
		}
		float damage = amount * BodyRates.of(player, Rate.DAMAGE);
		if (damage <= 0) {
			return false;
		}
		float bleeding = BodyRates.of(player, Rate.BLEEDING);
		boolean relentless = source.is(DamageTypeTags.BYPASSES_INVULNERABILITY); // the void
		Collapse collapse = collapse(player);
		if (collapse != null && !relentless) {
			return collapse.seconds() >= SPARED_SECONDS;
		}
		var others = HealthEvents.WOUNDS.invoker().wounds(player, source, damage);
		var wounds = others != null ? others : Wounds.of(player, source, damage);
		wounds.forEach(wound -> injure(player, wound.withBleeding(wound.bleeding() * bleeding), source));
		float lost = wounds.isEmpty() ? damage * VITALITY_PER_OTHER_DAMAGE : damage * VITALITY_PER_WOUNDING_DAMAGE + Math.max(0, damage - 8) * 5;
		Bodies.update(player, body -> body.add(BodyStat.VITALITY, -lost));
		return lost >= KILLED_AT_ONCE || Bodies.get(player).get(BodyStat.VITALITY) <= 0 && (relentless || !fall(player));
	}

	/** Lets a player collapse, if this is not the end. */
	private static boolean fall(ServerPlayer player) {
		if (frail(player) || !Balance.collapses(player.level())) {
			return false;
		}
		boolean unseen = player.getRandom().nextFloat() < UNSEEN_CHANCE;
		player.setAttached(COLLAPSE, new Collapse(0, unseen, 0));
		player.stopRiding();
		player.closeContainer();
		player.stopUsingItem();
		player.setSprinting(false);
		player.clearFire();
		if (player.isSleeping()) {
			player.stopSleepInBed(true, true);
		}
		if (unseen) {
			player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(48), mob -> mob.getTarget() == player).forEach(mob -> mob.setTarget(null));
		}
		HealthEvents.COLLAPSED.invoker().collapsed(player);
		return true;
	}

	private static boolean frail(ServerPlayer player) {
		Long until = player.getAttached(FRAIL_UNTIL);
		return until != null && player.level().getGameTime() < until;
	}

	private static void wake(ServerPlayer player, ServerPlayer helper) {
		boolean lay = collapsed(player);
		player.removeAttached(COLLAPSE);
		player.setAttached(FRAIL_UNTIL, player.level().getGameTime() + FRAIL_TICKS);
		Bodies.update(player, body -> body
				.with(BodyStat.VITALITY, Math.max(20, body.get(BodyStat.VITALITY)))
				.with(BodyStat.BLOOD, Math.max(COLLAPSE_BLOOD + 5, body.get(BodyStat.BLOOD)))
				.with(BodyStat.STAMINA, 15));
		player.invulnerableTime = 40;
		if (lay) {
			HealthEvents.WOKE.invoker().woke(player, helper);
		}
	}

	private static void help(ServerPlayer helper, ServerPlayer patient) {
		Collapse collapse = collapse(patient);
		int done = collapse.help() + 1;
		helper.displayClientMessage(Component.translatable("malady.help", patient.getDisplayName(), 100 * done / HELP_NEEDED), true);
		if (done < HELP_NEEDED) {
			patient.setAttached(COLLAPSE, new Collapse(collapse.seconds(), collapse.unseen(), done));
		} else {
			patient.setAttached(INJURIES, injuries(patient).map(injury -> injury.withBleeding(injury.bleeding() * (injury.type().organ() == null ? 0.2f : 0.6f))));
			wake(patient, helper);
		}
	}

	private static void die(ServerPlayer player, ResourceKey<DamageType> cause) {
		player.invulnerableTime = 0;
		player.hurtServer(player.level(), player.damageSources().source(cause), Float.MAX_VALUE);
	}

	// ------------------------------------------------------------------ getting better

	/** Healing potions, regeneration and the like, in Minecraft's units: they dull pain and help a little, but close no wound. */
	public static void mend(ServerPlayer player, float amount) {
		Bodies.update(player, body -> body
				.add(BodyStat.PAIN_RELIEF, amount * 6)
				.add(BodyStat.VITALITY, amount * 2)
				.add(BodyStat.BLOOD, amount));
	}

	/** A totem of undying saved the player. */
	public static void revive(ServerPlayer player) {
		player.setAttached(INJURIES, injuries(player).map(injury -> injury.withBleeding(0).withCare(injury.care().withStrain(0))));
		wake(player, null);
		player.removeAttached(FRAIL_UNTIL);
		Bodies.update(player, body -> body.with(BodyStat.VITALITY, 60).with(BodyStat.BLOOD, Math.max(70, body.get(BodyStat.BLOOD))).with(BodyStat.PAIN_RELIEF, 80));
	}

	/** Heals everything. */
	public static void healFully(ServerPlayer player) {
		player.removeAttached(INJURIES);
		player.removeAttached(COLLAPSE);
		player.removeAttached(FRAIL_UNTIL);
		Bodies.update(player, body -> Body.HEALTHY);
	}

	/** A night's sleep: as many seconds of recovery. It never kills. */
	public static void sleep(ServerPlayer player, int seconds) {
		for (int i = 0; i < seconds; i++) {
			recover(player, 2);
		}
		Bodies.update(player, body -> body.with(BodyStat.BLOOD, Math.max(COLLAPSE_BLOOD + 1, body.get(BodyStat.BLOOD))).with(BodyStat.VITALITY, Math.max(10, body.get(BodyStat.VITALITY))));
	}

	/** One second of bleeding, clotting and healing. */
	private static void recover(ServerPlayer player, float rest) {
		Injuries injuries = injuries(player);
		Body body = Bodies.get(player);
		float healing = BodyRates.of(player, Rate.HEALING);
		boolean natural = player.level().getGameRules().getBoolean(GameRules.RULE_NATURAL_REGENERATION);
		float strength = !natural ? 0 : healing * rest * (Condition.LOW_PROTEIN.severity(body) > 0 ? 0.5f : 1) * (Needs.canRecover(body) ? 1 : 0.2f);
		float bleeding = injuries.bleeding() / 60;
		if (!injuries.list().isEmpty()) {
			// Low vitamins, weak defences. In peaceful nothing gets infected
			float germs = player.level().getDifficulty() == Difficulty.PEACEFUL ? 0 : BodyRates.of(player, Rate.INFECTION) * (1 + 0.4f * Condition.LOW_VITAMINS.severity(body));
			var with = new Injury.Healing(1 / 60f, strength, rest, germs, body.get(BodyStat.ANTIBIOTICS) > 0);
			player.setAttached(INJURIES, injuries.map(injury -> injury.later(with)));
		}
		boolean septic = injuries.infection() >= SEPSIS;
		float pressed = Math.max(0, injuries.pressed() - Injury.PRESSED) / (100 - Injury.PRESSED);
		boolean vital = Needs.canRecover(body) && natural && !septic && pressed == 0;
		Bodies.update(player, b -> b
				.add(BodyStat.BLOOD, (vital && bleeding == 0 ? BLOOD_PER_SECOND * rest * healing : 0) - bleeding)
				.add(BodyStat.VITALITY, (septic ? -SEPSIS_PER_SECOND : vital ? VITALITY_PER_SECOND * strength : 0) - SUFFOCATING * pressed)
				.add(BodyStat.ANTIBIOTICS, -ANTIBIOTICS_PER_SECOND)
				.add(BodyStat.PAIN_RELIEF, -PAIN_RELIEF_PER_SECOND));
	}

	/** Called every tick for every player. */
	public static void tick(ServerPlayer player) {
		if (player.tickCount % 20 != 0 || !player.isAlive()) {
			return;
		}
		Long lies = player.getAttached(ON_BACK);
		if (lies != null && (collapsed(player) || !Agility.crawls(player) || player.level().getGameTime() - lies > LIES_STILL)) {
			letGo(player);
		}
		if (player.getAbilities().invulnerable) {
			player.removeAttached(COLLAPSE);
			applyEffects(player, Injuries.NONE);
			return;
		}
		player.setHealth(player.getMaxHealth()); // the body decides, see hurt()
		boolean lying = collapsed(player);
		boolean worn = Bodies.get(player).get(BodyStat.VITALITY) <= 0; // by an illness, for example; before a second of healing hides it
		recover(player, lying || player.isSleeping() ? 2 : Needs.still(player) ? 1.5f : 1);
		if (player.hasEffect(MobEffects.REGENERATION)) {
			mend(player, 0.4f * (player.getEffect(MobEffects.REGENERATION).getAmplifier() + 1));
		}
		if (player.level().getDifficulty() == Difficulty.PEACEFUL) {
			mend(player, 1);
			recover(player, 20);
		}
		applyEffects(player, injuries(player));
		drip(player);
		Organs.tell(player, injuries(player));

		float blood = Bodies.get(player).get(BodyStat.BLOOD);
		if (blood <= DEATH_BLOOD) {
			die(player, BLEEDING);
		} else if (lying) {
			lie(player, blood);
		} else if (blood < COLLAPSE_BLOOD && !frail(player)) {
			fall(player);
		} else if ((worn || Bodies.get(player).get(BodyStat.VITALITY) <= 0) && !fall(player)) {
			die(player, injuries(player).infection() >= SEPSIS ? INFECTION : COLLAPSED);
		}
	}

	/** One second of lying unconscious. */
	private static void lie(ServerPlayer player, float blood) {
		Collapse collapse = collapse(player);
		int seconds = collapse.seconds() + 1;
		if (seconds < WAKE_SECONDS) {
			player.setAttached(COLLAPSE, new Collapse(seconds, collapse.unseen(), Math.max(0, collapse.help() - 2)));
		} else if (blood >= COLLAPSE_BLOOD || player.getRandom().nextFloat() < WAKE_CHANCE_WITHOUT_BLOOD) {
			wake(player, null);
		} else {
			die(player, COLLAPSED);
		}
	}

	private static void drip(ServerPlayer player) {
		float bleeding = injuries(player).bleedingOutside();
		if (bleeding > 1) {
			player.level().sendParticles(new DustParticleOptions(0x7A0C0C, 0.9f), player.getX(), player.getY() + player.getBbHeight() * 0.25, player.getZ(),
					Math.clamp((int) (bleeding / 3), 1, 8), 0.2, 0.12, 0.2, 0); // low, or it drips before the eyes of who kneels
		}
	}

	private static void applyEffects(ServerPlayer player, Injuries injuries) {
		float legs = injuries.impairment(BodyPart.LEFT_LEG) + injuries.impairment(BodyPart.RIGHT_LEG);
		boolean right = player.getMainArm() == HumanoidArm.RIGHT;
		float main = injuries.impairment(right ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM);
		float other = injuries.impairment(right ? BodyPart.LEFT_ARM : BodyPart.RIGHT_ARM);
		modify(player, Attributes.MOVEMENT_SPEED, -Math.min(0.55f, 0.4f * legs));
		modify(player, Attributes.JUMP_STRENGTH, -Math.min(0.3f, 0.2f * legs));
		modify(player, Attributes.BLOCK_BREAK_SPEED, -0.5f * main - 0.2f * other);
		modify(player, Attributes.ATTACK_DAMAGE, -0.4f * main);
		modify(player, Attributes.ATTACK_SPEED, -0.4f * main);
	}

	private static void modify(ServerPlayer player, Holder<Attribute> attribute, float amount) {
		AttributeInstance instance = player.getAttribute(attribute);
		if (instance == null) {
			return;
		}
		if (amount >= -0.005f) {
			instance.removeModifier(Malady.id("injuries"));
		} else {
			instance.addOrUpdateTransientModifier(new AttributeModifier(Malady.id("injuries"), amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}
	}
}
