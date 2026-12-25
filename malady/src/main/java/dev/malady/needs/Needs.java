package dev.malady.needs;

import dev.malady.Malady;
import dev.malady.api.HealthEvents;
import dev.malady.api.Rate;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyRates;
import dev.malady.body.BodyStat;
import dev.malady.climate.Climate;
import dev.malady.injury.Trauma;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/** Hydration, nutrition, diet, stamina and fatigue: how they change, and what a lack of them does. */
public final class Needs {
	/** The body is updated this often, in ticks. */
	private static final int INTERVAL = 5;
	private static final float SECONDS = INTERVAL / 20f;

	// A day in Minecraft is 1200 seconds
	private static final float HYDRATION_PER_SECOND = 100 / 1500f;
	private static final float NUTRITION_PER_SECOND = 100 / 3000f;
	private static final float DIET_PER_SECOND = 100 / 6000f;
	private static final float FATIGUE_PER_SECOND = 100 / 2400f;

	// Per unit of exertion: a sprint, 0.56 units a second, doubles hunger and thirst and empties stamina in 20 seconds
	private static final float HYDRATION_PER_EXERTION = 0.12f;
	private static final float NUTRITION_PER_EXERTION = 0.06f;
	private static final float STAMINA_PER_EXERTION = 9;
	private static final float STAMINA_PER_HIT = 2.5f;

	private static final float NAP_FROM_FATIGUE = 40;
	private static final float SLEEP_PER_SECOND = 1.5f;
	/** Stamina needed to begin sprinting again, so that it does not stutter when empty. */
	private static final float SPRINT_FROM_STAMINA = 15;

	private static final ResourceKey<DamageType> THIRST = ResourceKey.create(Registries.DAMAGE_TYPE, Malady.id("thirst"));
	private static final AttachmentType<Exertion> EXERTION = AttachmentRegistry.create(Malady.id("exertion"), builder -> builder.initializer(Exertion::new));

	private Needs() {
	}

	/** Loads this class in time, which registers the attachment. */
	public static void register() {
	}

	/** Whether needs change at all: not in creative or spectator mode, and not in peaceful. */
	public static boolean active(ServerPlayer player) {
		return player.isAlive() && !player.getAbilities().invulnerable && player.level().getDifficulty() != Difficulty.PEACEFUL;
	}

	/** Something strenuous, in Minecraft's units of exhaustion. */
	public static void exert(ServerPlayer player, float amount) {
		player.getAttachedOrCreate(EXERTION).amount += amount;
	}

	/** A hit at something. */
	public static void hit(ServerPlayer player) {
		player.getAttachedOrCreate(EXERTION).stamina += STAMINA_PER_HIT;
	}

	/** An effort that takes some stamina at once. */
	public static void strain(ServerPlayer player, float stamina) {
		player.getAttachedOrCreate(EXERTION).stamina += stamina;
	}

	/** Whether there is breath to sprint; known on both sides. */
	public static boolean canSprint(Player player) {
		return player.getAbilities().invulnerable || Bodies.get(player).get(BodyStat.STAMINA) > (player.isSprinting() ? 0 : SPRINT_FROM_STAMINA) && Trauma.canRun(player);
	}

	/** Called every tick for every player. */
	public static void tick(ServerPlayer player) {
		if (player.tickCount % INTERVAL != 0) {
			return;
		}
		Exertion exertion = player.getAttachedOrCreate(EXERTION);
		if (active(player)) {
			boolean still = player.getX() == exertion.lastX && player.getZ() == exertion.lastZ;
			Bodies.update(player, body -> step(player, body, exertion, still));
		} else if (player.isAlive()) {
			Bodies.update(player, body -> body.with(BodyStat.STAMINA, 100)); // or nobody could sprint after a switch to peaceful
		}
		exertion.amount = 0;
		exertion.stamina = 0;
		exertion.lastX = player.getX();
		exertion.lastZ = player.getZ();
		if (player.tickCount % 20 == 0) {
			applyEffects(player, active(player) ? Bodies.get(player) : Body.HEALTHY);
			if (active(player)) {
				harm(player, Bodies.get(player));
			}
		}
	}

	/** Whether a player rests: lies, sits or stands. */
	public static boolean still(ServerPlayer player) {
		return player.isSleeping() || player.isPassenger() || player.getDeltaMovement().horizontalDistanceSqr() < 1e-4;
	}

	private static Body step(ServerPlayer player, Body body, Exertion exertion, boolean still) {
		float hydration = HYDRATION_PER_SECOND * SECONDS + HYDRATION_PER_EXERTION * exertion.amount;
		float nutrition = NUTRITION_PER_SECOND * SECONDS + NUTRITION_PER_EXERTION * exertion.amount;
		float hunger = BodyRates.of(player, Rate.HUNGER);
		float diet = DIET_PER_SECOND * SECONDS * hunger;
		if (player.hasEffect(MobEffects.HUNGER)) { // food poisoning
			int strength = player.getEffect(MobEffects.HUNGER).getAmplifier() + 1;
			hydration += 0.3f * strength * SECONDS;
			nutrition += 0.2f * strength * SECONDS;
		}
		hydration *= Climate.thirstFactor(player, body) * BodyRates.of(player, Rate.THIRST);
		nutrition *= Climate.hungerFactor(body) * hunger;
		float fatigue = player.isSleeping() ? -SLEEP_PER_SECOND : (still ? FATIGUE_PER_SECOND / 2 : FATIGUE_PER_SECOND) * BodyRates.of(player, Rate.TIRING);
		Body next = body
				.add(BodyStat.HYDRATION, -hydration)
				.add(BodyStat.NUTRITION, -nutrition)
				.add(BodyStat.PROTEIN, -diet)
				.add(BodyStat.VITAMINS, -diet)
				.add(BodyStat.CARBOHYDRATES, -diet)
				.add(BodyStat.FATIGUE, fatigue * SECONDS);

		float spent = (STAMINA_PER_EXERTION * exertion.amount + exertion.stamina) * BodyRates.of(player, Rate.EXHAUSTION);
		float recovered = exertion.amount + exertion.stamina > 0 ? 0 : (still ? 10 : 6) * (Condition.LOW_CARBOHYDRATES.severity(next) > 0 ? 0.6f : 1) * SECONDS;
		float stamina = Math.min(maxStamina(next) * Trauma.staminaFactor(player) * Climate.staminaFactor(next) * BodyRates.of(player, Rate.BREATH), next.get(BodyStat.STAMINA) - spent + recovered);
		return next.with(BodyStat.STAMINA, stamina);
	}

	/** The most stamina a tired, thirsty or hungry body has. */
	public static float maxStamina(Body body) {
		float tired = 1 - 0.5f * Math.clamp((body.get(BodyStat.FATIGUE) - 50) / 50, 0f, 1f);
		float thirsty = 1 - 0.4f * Math.clamp((30 - body.get(BodyStat.HYDRATION)) / 30, 0f, 1f);
		float hungry = 1 - 0.3f * Math.clamp((30 - body.get(BodyStat.NUTRITION)) / 30, 0f, 1f);
		return 100 * tired * thirsty * hungry;
	}

	private static void applyEffects(ServerPlayer player, Body body) {
		int thirsty = Condition.THIRSTY.severity(body);
		int hungry = Condition.HUNGRY.severity(body);
		int tired = Condition.TIRED.severity(body);
		int weak = Condition.LOW_PROTEIN.severity(body);
		// The first level is only a warning
		modify(player, Attributes.MOVEMENT_SPEED, -0.05f * (above(thirsty) + above(hungry) + above(tired)));
		modify(player, Attributes.ATTACK_DAMAGE, -0.1f * (weak + above(hungry)));
		modify(player, Attributes.BLOCK_BREAK_SPEED, -0.1f * (weak + above(tired) + above(thirsty)));
	}

	private static int above(int severity) {
		return Math.max(0, severity - 1);
	}

	private static void modify(ServerPlayer player, Holder<Attribute> attribute, float amount) {
		AttributeInstance instance = player.getAttribute(attribute);
		if (instance == null) {
			return;
		}
		if (amount == 0) {
			instance.removeModifier(Malady.id("needs"));
		} else {
			instance.addOrUpdateTransientModifier(new AttributeModifier(Malady.id("needs"), amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}
	}

	/** Once a second. */
	private static void harm(ServerPlayer player, Body body) {
		int second = player.tickCount / 20;
		if (body.get(BodyStat.HYDRATION) <= 0 && second % 8 == 0) {
			player.hurtServer(player.level(), player.damageSources().source(THIRST), 1);
		}
		if (body.get(BodyStat.NUTRITION) <= 0 && second % 16 == 0) {
			player.hurtServer(player.level(), player.damageSources().starve(), 1);
		}
	}

	/** Whether a body has what it needs to get better. */
	public static boolean canRecover(Body body) {
		return body.get(BodyStat.HYDRATION) > 25 && body.get(BodyStat.NUTRITION) > 25;
	}

	// ------------------------------------------------------------------ sleep

	/** Whether a player may sleep by day, or go on doing so. A nap passes in real time and moves no clock. */
	public static boolean mayNap(Player player) {
		return Bodies.get(player).get(BodyStat.FATIGUE) > (player.isSleeping() ? 0 : NAP_FROM_FATIGUE);
	}

	/** The night was slept through and the time moved to morning. */
	public static void sleptThroughNight(ServerPlayer player) {
		if (!active(player)) {
			return;
		}
		BodyRates.update(player);
		boolean sheltered = !player.level().canSeeSky(player.blockPosition().above());
		Bodies.update(player, body -> body
				.with(BodyStat.FATIGUE, sheltered ? 0 : body.get(BodyStat.FATIGUE) * 0.4f)
				.with(BodyStat.HYDRATION, afterNight(body.get(BodyStat.HYDRATION), 12 * BodyRates.of(player, Rate.THIRST)))
				.with(BodyStat.NUTRITION, afterNight(body.get(BodyStat.NUTRITION), 8 * BodyRates.of(player, Rate.HUNGER)))
				.with(BodyStat.STAMINA, 100));
		Climate.sleptThroughNight(player, sheltered);
		Trauma.sleep(player, sheltered ? 600 : 300);
		player.displayClientMessage(Component.translatable(sheltered ? "malady.sleep.good" : "malady.sleep.bad"), true);
		HealthEvents.SLEPT.invoker().slept(player, sheltered);
	}

	/** Nobody dies of thirst in their sleep: a night leaves at least 5. */
	private static float afterNight(float value, float used) {
		return Math.max(Math.min(value, 5), value - used);
	}
}
