package dev.malady.climate;

import dev.malady.agility.Pace;
import dev.malady.Malady;
import dev.malady.api.Rate;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyRates;
import dev.malady.body.BodyStat;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.needs.Needs;
import dev.malady.wear.WearSlots;
import dev.malady.wear.Wearing;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/**
 * Being cold, hot and wet. A body bears a range of temperatures without effort; clothes widen it downwards, and being wet moves it upwards.
 * Outside of it the core temperature drifts away from 37 °C, the further the faster.
 */
public final class Climate {
	/** What a body in its usual thin clothes bears, °C. */
	private static final float LOWEST = 14;
	private static final float HIGHEST = 30;
	/** Warm clothes are a burden in the heat, by this part of their warmth. */
	private static final float STIFLING = 0.35f;
	private static final float WET_COLDER = 9;
	private static final float WET_COOLER = 11;
	/** The part of their warmth that soaked clothes lose. */
	private static final float WET_CLOTHES = 0.7f;
	private static final float BED_WARMTH = 12;

	/** By how much the core ends up below or above for each °C that is too cold or too hot. */
	private static final float CORE_PER_COLD = 0.3f;
	private static final float CORE_PER_HEAT = 0.2f;
	private static final float SECONDS_TO_DRIFT = 600;
	private static final float SECONDS_TO_RECOVER = 200;

	private static final float RAIN_PER_SECOND = 100 / 100f;
	private static final float WATER_PER_SECOND = 40;

	/** From here on cold and heat hurt, and further on twice as fast. */
	private static final float DEADLY_COLD = 32;
	private static final float DEADLY_HEAT = 40.7f;
	/** Skin that feels colder than this freezes. */
	private static final float FROST = -6;

	private static final ResourceKey<DamageType> HYPOTHERMIA = ResourceKey.create(Registries.DAMAGE_TYPE, Malady.id("hypothermia"));
	private static final ResourceKey<DamageType> HEATSTROKE = ResourceKey.create(Registries.DAMAGE_TYPE, Malady.id("heatstroke"));

	private static final AttachmentType<Surroundings> SURROUNDINGS = AttachmentRegistry.create(Malady.id("surroundings"), builder -> builder
			.syncWith(Surroundings.STREAM_CODEC, AttachmentSyncPredicate.all()));

	private Climate() {
	}

	public static void register() {
		ClimateEffects.register();
		DynamicRegistries.registerSynced(Clothing.REGISTRY, Clothing.CODEC);
	}

	/** What the weather is like for a player, on both sides. */
	public static Surroundings around(Player player) {
		return player.getAttachedOrElse(SURROUNDINGS, Surroundings.MILD);
	}

	// ------------------------------------------------------------------ what it does to a body

	/** By how much an infection raises the temperature, °C. */
	public static float fever(float infection) {
		return 3.4f * Mth.clamp((infection - 25) / 60, 0, 1);
	}

	/** With what other illnesses add to it. */
	public static float fever(Body body, float infection) {
		return Math.min(4, fever(infection) + body.get(BodyStat.FEVER));
	}

	/** 0 to 1: shivering, clumsy, slow. */
	public static float chill(Body body) {
		return Mth.clamp((36 - body.get(BodyStat.TEMPERATURE)) / 4, 0, 1);
	}

	/** 0 to 1: from fever as well. */
	public static float heat(Body body) {
		return Mth.clamp((body.get(BodyStat.TEMPERATURE) - 38) / 3, 0, 1);
	}

	/** The part of its stamina a cold or hot body still has. */
	public static float staminaFactor(Body body) {
		return (1 - 0.5f * chill(body)) * (1 - 0.6f * heat(body));
	}

	/** How much faster a body loses water: by sweat. */
	public static float thirstFactor(Player player, Body body) {
		return 1 + 1.5f * Mth.clamp((around(player).feels() - 28) / 20, 0, 1) + heat(body);
	}

	/** How much faster a body uses up its food: shivering is work. */
	public static float hungerFactor(Body body) {
		return 1 + chill(body);
	}

	/** °C too cold (below 0) or too hot (above 0) for a body with these clothes. */
	static float strain(float feels, float warmth, float wetness) {
		float wet = wetness / 100;
		float lowest = LOWEST - warmth * (1 - WET_CLOTHES * wet) + WET_COLDER * wet;
		float highest = Math.max(lowest + 4, HIGHEST - STIFLING * warmth + WET_COOLER * wet);
		return feels < lowest ? feels - lowest : Math.max(0, feels - highest);
	}

	/** The core temperature after some seconds under a {@link #strain}. */
	static float core(float core, float strain, float fever, boolean dry, float seconds) {
		// Without water there is no sweat
		float goal = Mth.clamp(37 + fever + (strain < 0 ? CORE_PER_COLD : dry ? 1.5f * CORE_PER_HEAT : CORE_PER_HEAT) * strain, 24, 44);
		boolean recovers = Math.abs(goal - 37) < Math.abs(core - 37) || fever > 0 && goal > core;
		return goal + (core - goal) * (float) Math.exp(-seconds / (recovers ? SECONDS_TO_RECOVER : SECONDS_TO_DRIFT));
	}

	// ------------------------------------------------------------------ every second

	/** Called every tick for every player. */
	public static void tick(ServerPlayer player) {
		if (player.tickCount % 20 != 0 || !player.isAlive()) {
			return;
		}
		Clothing.Outfit outfit = Clothing.Outfit.of(player);
		Surroundings around = measure(player);
		if (!Needs.active(player)) {
			tell(player, around);
			Bodies.update(player, body -> body.with(BodyStat.WETNESS, 0).with(BodyStat.TEMPERATURE, 37));
			applyEffects(player, Body.HEALTHY);
			return;
		}
		float warmth = outfit.total() + (player.isSleeping() ? BED_WARMTH : 0);
		float wetness = wetness(player, Bodies.get(player).get(BodyStat.WETNESS), outfit.dryness(), around);
		float exposure = BodyRates.of(player, Rate.EXPOSURE);
		float strain = exposure * strain(around.feels(), warmth, wetness);
		if (strain > 0 && player.hasEffect(MobEffects.FIRE_RESISTANCE)) {
			strain *= 0.25f;
		}
		tell(player, around.withComfort(Mth.clamp(strain / 25, -1, 1)));
		float felt = strain;
		float fever = fever(Bodies.get(player), Trauma.injuries(player).infection());
		Bodies.update(player, body -> body
				.with(BodyStat.WETNESS, wetness)
				.with(BodyStat.TEMPERATURE, core(body.get(BodyStat.TEMPERATURE), felt, fever, body.get(BodyStat.HYDRATION) < 15, 1)));
		Body body = Bodies.get(player);
		applyEffects(player, body);
		if (Trauma.collapsed(player)) {
			return; // or nobody could be saved, who fell from the cold
		}
		if (body.get(BodyStat.TEMPERATURE) < 36.3f) {
			frostbite(player, outfit, around.feels(), wetness, exposure, player.getRandom());
		}
		harm(player, body.get(BodyStat.TEMPERATURE));
	}

	private static void tell(ServerPlayer player, Surroundings around) {
		if (!around.equals(player.getAttached(SURROUNDINGS))) {
			player.setAttached(SURROUNDINGS, around);
		}
	}

	/** Measures the weather around a player; without what clothes make of it. */
	static Surroundings measure(ServerPlayer player) {
		Level level = player.level();
		BlockPos eye = BlockPos.containing(player.getEyePosition());
		Room room = Room.around(level, eye);
		float open = room != null ? 0 : Weather.open(level, player.getEyePosition());
		float fire = Weather.heat(level, player.getEyePosition(), room != null);
		float air = Weather.air(level, eye, open, room != null);
		if (room != null) {
			fire = inRoom(air, fire, room.warming()) + room.conditioning(level);
		}
		air += fire;
		float wind = Weather.wind(level, eye.getY()) * open;
		float drying = 0.1f + 0.012f * Math.max(0, air) + 0.02f * wind + 0.03f * Math.max(0, fire);
		float feels = air - chillOfWind(air, wind) + sun(player, level, eye);
		if (player.isSprinting()) {
			feels += Pace.sprints(player) ? 6 : 4;
		}
		float under = under(player);
		if (under > 0) {
			float water = Weather.water(level, player.blockPosition());
			feels = Mth.lerp(Math.min(1, 1.3f * under), feels, water - 3); // it takes the warmth away
			air = under > 0.6f ? water : air;
			drying = 0;
		}
		if (player.isInPowderSnow) {
			feels = Math.min(feels, 0) - 12;
		}
		if (player.isOnFire()) {
			feels += 40;
		}
		// In steps, so that it is not sent again for nothing
		return new Surroundings(Math.round(air * 4) / 4f, Math.round(feels * 4) / 4f, Math.round(wind * 4) / 4f, drying, open, room == null ? 0 : room.volume(), 0);
	}

	/** The air at a place, °C, as a thermometer there shows it: with what warms the whole room, but not the fire beside it. */
	public static float air(Level level, BlockPos pos, Room room) {
		if (room == null) {
			return Weather.air(level, pos, Weather.open(level, net.minecraft.world.phys.Vec3.atCenterOf(pos)), false);
		}
		float air = Weather.air(level, pos, 0, true);
		return air + inRoom(air, 0, room.warming()) + room.conditioning(level);
	}

	/** °C from the fire beside one and the warmth of the whole room together. Ice does not cool a room below 5 °C. */
	static float inRoom(float air, float near, float warming) {
		if (warming < 0) {
			return near + Math.max(warming, Math.min(0, 5 - air));
		}
		return near < warming ? warming + 0.3f * Math.min(0, near) : near + 0.3f * warming;
	}

	static float chillOfWind(float air, float wind) {
		return Math.max(0, 30 - air) * 0.022f * Math.min(wind, 20);
	}

	/** °C more in the open sun; half with something on the head, and a quarter less with shaded eyes. */
	static float sun(ServerPlayer player, Level level, BlockPos eye) {
		if (!level.dimensionType().hasSkyLight() || level.dimensionType().hasFixedTime() || level.isRaining() || !level.canSeeSky(eye)) {
			return 0;
		}
		float height = Math.max(0, Mth.cos(level.getSunAngle(1)));
		boolean bare = player.getItemBySlot(EquipmentSlot.HEAD).isEmpty() && Wearing.get(player, WearSlots.HEAD).isEmpty();
		return 6 * height * (bare ? 1 : 0.5f) * (Wearing.wears(player, Wearing.SHADES_EYES) ? 0.75f : 1);
	}

	/** How much of a player is in water, 0 to 1. */
	private static float under(ServerPlayer player) {
		return Mth.clamp((float) player.getFluidHeight(FluidTags.WATER) / player.getBbHeight(), 0, 1);
	}

	private static float wetness(ServerPlayer player, float wetness, float dryness, Surroundings around) {
		Level level = player.level();
		float under = under(player);
		float limit = under > 0.6f ? 100 : under > 0.3f ? 75 : under > 0 ? 35 : 0;
		if (wetness < limit) {
			return Math.min(limit, wetness + WATER_PER_SECOND);
		}
		if (under > 0) {
			return wetness;
		}
		BlockPos head = BlockPos.containing(player.getEyePosition());
		Biome.Precipitation falls = level.precipitationAt(head);
		if (falls != Biome.Precipitation.NONE && !player.isUnderWater()) {
			float rate = RAIN_PER_SECOND * (level.isThundering() ? 1.6f : 1) * (falls == Biome.Precipitation.SNOW ? 0.2f : 1) * (1 - dryness);
			return Math.min(100, wetness + rate - (dryness >= 1 ? around.drying() * 0.3f : 0));
		}
		return Math.max(0, wetness - around.drying());
	}

	private static void applyEffects(ServerPlayer player, Body body) {
		float chill = chill(body);
		float heat = heat(body);
		modify(player, Attributes.MOVEMENT_SPEED, -0.25f * chill - 0.2f * heat);
		modify(player, Attributes.BLOCK_BREAK_SPEED, -0.4f * chill - 0.25f * heat);
		modify(player, Attributes.ATTACK_SPEED, -0.3f * chill);
	}

	private static void modify(ServerPlayer player, Holder<Attribute> attribute, float amount) {
		AttributeInstance instance = player.getAttribute(attribute);
		if (instance == null) {
			return;
		}
		if (amount >= -0.005f) {
			instance.removeModifier(Malady.id("climate"));
		} else {
			instance.addOrUpdateTransientModifier(new AttributeModifier(Malady.id("climate"), amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}
	}

	private static void harm(ServerPlayer player, float core) {
		int second = player.tickCount / 20;
		boolean cold = core < DEADLY_COLD;
		if (cold || core > DEADLY_HEAT) {
			boolean worse = core < DEADLY_COLD - 2 || core > DEADLY_HEAT + 1;
			if (second % (worse ? 3 : 6) == 0) {
				player.hurtServer(player.level(), player.damageSources().source(cold ? HYPOTHERMIA : HEATSTROKE), 1);
			}
		}
	}

	/** Hands, feet and face freeze first, where nothing covers them. */
	private static void frostbite(ServerPlayer player, Clothing.Outfit outfit, float feels, float wetness, float exposure, RandomSource random) {
		BodyPart part = switch (random.nextInt(5)) {
			case 0 -> BodyPart.HEAD;
			case 1, 2 -> BodyPart.arm(random);
			default -> BodyPart.leg(random);
		};
		float covered = switch (part) {
			case HEAD -> 2 * outfit.at(EquipmentSlot.HEAD);
			case LEFT_ARM, RIGHT_ARM, TORSO -> outfit.at(EquipmentSlot.CHEST);
			case LEFT_LEG, RIGHT_LEG -> 1.5f * outfit.at(EquipmentSlot.FEET) + 0.5f * outfit.at(EquipmentSlot.LEGS);
		};
		if (random.nextFloat() < exposure * frostRisk(feels, covered, wetness)) {
			Trauma.injure(player, Injury.fresh(InjuryType.FROSTBITE, part, 12));
		}
	}

	/** The chance of frostbite each second. */
	static float frostRisk(float feels, float covered, float wetness) {
		float skin = feels + covered * (1 - WET_CLOTHES * wetness / 100) - 4 * wetness / 100;
		return Mth.clamp((FROST - skin) / 20, 0, 1) / 20;
	}

	// ------------------------------------------------------------------ sleep

	/** A night passed in a moment. It dries clothes under a roof, and leaves one cold or warm, but never kills. */
	public static void sleptThroughNight(ServerPlayer player, boolean sheltered) {
		Surroundings around = measure(player);
		float wetness = sheltered ? 0 : Bodies.get(player).get(BodyStat.WETNESS);
		float strain = BodyRates.of(player, Rate.EXPOSURE) * strain(around.feels(), Clothing.Outfit.of(player).total() + BED_WARMTH, wetness);
		float fever = fever(Bodies.get(player), Trauma.injuries(player).infection());
		Bodies.update(player, body -> body.with(BodyStat.WETNESS, wetness)
				.with(BodyStat.TEMPERATURE, Mth.clamp(core(body.get(BodyStat.TEMPERATURE), strain, fever, false, 400), 34.5f, 40)));
	}
}
