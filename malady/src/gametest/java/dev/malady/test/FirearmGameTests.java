package dev.malady.test;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.malady.api.Health;
import dev.malady.body.BodyStat;
import dev.malady.injury.BodyPart;
import dev.malady.injury.ForeignBody;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Lodged;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Treatment;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Wounds that other mods add, and things that are stuck in them: see {@link TestFirearms}. */
public final class FirearmGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static DamageSource damage(GameTestHelper helper, ResourceKey<DamageType> type, Vec3 at) {
		return new DamageSource(helper.getLevel().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(type), at);
	}

	private static Injury shards(int count) {
		return Injury.fresh(TestFirearms.SHRAPNEL_WOUND, BodyPart.LEFT_ARM, 60).lodged(TestFirearms.SHRAPNEL, count);
	}

	/** Minutes in seconds, as {@link Trauma} lets them pass. */
	private static void pass(ServerPlayer player, int minutes) {
		int ticks = player.tickCount;
		player.tickCount = 20;
		for (int second = 0; second < 60 * minutes; second++) {
			Health.change(player, body -> body.with(BodyStat.VITALITY, 100).with(BodyStat.BLOOD, 100).with(BodyStat.HYDRATION, 80).with(BodyStat.NUTRITION, 80));
			Trauma.tick(player);
		}
		player.tickCount = ticks;
	}

	@GameTest
	public void aBulletHitsWhereItHits(GameTestHelper helper) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		for (float yaw : new float[] {0, 90, 215}) {
			player.yBodyRot = yaw;
			double angle = Math.toRadians(yaw);
			Vec3 right = new Vec3(-Math.cos(angle), 0, -Math.sin(angle));
			Vec3 feet = player.position();
			check(helper, BodyPart.at(player, feet.add(0, 1.6, 0)) == BodyPart.HEAD && BodyPart.at(player, feet.add(0, 1, 0)) == BodyPart.TORSO, "head and torso at " + yaw);
			check(helper, BodyPart.at(player, feet.add(right.scale(0.27)).add(0, 1, 0)) == BodyPart.RIGHT_ARM && BodyPart.at(player, feet.add(right.scale(-0.27)).add(0, 1, 0)) == BodyPart.LEFT_ARM, "arms at " + yaw);
			check(helper, BodyPart.at(player, feet.add(right.scale(0.1)).add(0, 0.3, 0)) == BodyPart.RIGHT_LEG && BodyPart.at(player, feet.add(right.scale(-0.1)).add(0, 0.3, 0)) == BodyPart.LEFT_LEG, "legs at " + yaw);
		}
		player.hurtServer(helper.getLevel(), damage(helper, TestFirearms.SHOT, player.position().add(0, 1.6, 0)), 5);
		List<Injury> wounds = Health.injuries(player).list();
		check(helper, wounds.size() == 1 && wounds.getFirst().type() == TestFirearms.GUNSHOT && wounds.getFirst().part() == BodyPart.HEAD && wounds.getFirst().care().lodged()
				&& wounds.getFirst().care().stuck().body() == TestFirearms.BULLET, "a shot into the head: " + wounds);
		check(helper, Math.abs(Health.body(player).get(BodyStat.VITALITY) - 82.5f) < 0.5f, "costs vitality like other wounds: " + Health.body(player));
		player.invulnerableTime = 0;
		player.hurtServer(helper.getLevel(), helper.getLevel().damageSources().cactus(), 1);
		check(helper, Health.injuries(player).list().getLast().type() == InjuryType.SCRATCH, "the rest is up to Malady: " + Health.injuries(player));
		ApiGameTests.remove(player);
		helper.succeed();
	}

	@GameTest
	public void shardsComeOutOneByOne(GameTestHelper helper) {
		Injury injury = shards(3);
		check(helper, injury.flow() < Injury.fresh(TestFirearms.SHRAPNEL_WOUND, BodyPart.LEFT_ARM, 60).flow(), "they hold blood back");
		for (int left = 2; left >= 0; left--) {
			check(helper, Treatment.EXTRACT.applies(injury) && !Treatment.STITCH.applies(injury) && !Treatment.BANDAGE.applies(injury), "first they have to go: " + injury);
			injury = Treatment.EXTRACT.apply(injury);
			check(helper, injury.care().stuck().count() == left && injury.care().stuck().missed() == 0, "one less: " + injury);
		}
		check(helper, injury.care().equals(Injury.fresh(TestFirearms.SHRAPNEL_WOUND, BodyPart.LEFT_ARM, 60).care()) && injury.bleeding() < 20, "nothing left: " + injury);
		check(helper, !Treatment.EXTRACT.applies(injury) && Treatment.STITCH.applies(injury), "then it can be closed");
		Injury bullet = Treatment.PULL_OUT.apply(Injury.fresh(TestFirearms.GUNSHOT, BodyPart.TORSO, 50).lodged(TestFirearms.BULLET, 1), 0.2f);
		check(helper, bullet.care().stuck().equals(Lodged.NOTHING), "nothing can be overlooked behind a single bullet: " + bullet);
		helper.succeed();
	}

	/** In a hurry one is overlooked. It is sewn in, festers, is found, and then it heals. */
	@GameTest(maxTicks = 100)
	public void whatIsOverlookedFesters(GameTestHelper helper) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Injury injury = shards(3);
		injury = Treatment.EXTRACT.apply(injury, 0.5f);
		check(helper, injury.care().stuck().count() == 1 && injury.care().stuck().missed() == 1, "one is overlooked: " + injury);
		injury = Treatment.EXTRACT.apply(injury, 0.5f);
		check(helper, !injury.care().lodged() && injury.care().stuck().missed() == 1 && !injury.leftInside() && !Treatment.EXTRACT.applies(injury), "nobody knows: " + injury);
		for (Treatment treatment : new Treatment[] {Treatment.DISINFECT, Treatment.STITCH, Treatment.BANDAGE}) {
			check(helper, treatment.applies(injury), "treated like any other: " + treatment);
			injury = treatment.apply(injury);
		}
		Health.injure(player, injury);
		int minutes = 0;
		while (!Health.injuries(player).list().getFirst().leftInside() && minutes++ < 60) {
			pass(player, 1);
		}
		Injury found = Health.injuries(player).list().getFirst();
		check(helper, minutes >= 3 && minutes <= 25, "found after " + minutes + " minutes: " + found);
		check(helper, !Treatment.EXTRACT.applies(found), "not through the bandage");
		found = Treatment.UNDRESS.apply(found);
		check(helper, Treatment.EXTRACT.applies(found), "it can be taken out");
		found = Treatment.EXTRACT.apply(found, 0.5f);
		check(helper, found.care().stuck().equals(Lodged.NOTHING) && !found.care().closed(), "it is out, and the wound open again: " + found);
		Injury clean = Treatment.BANDAGE.apply(Treatment.DISINFECT.apply(found));
		Health.changeInjuries(player, injuries -> injuries.with(0, clean));
		for (minutes = 0; minutes < 60 && !Health.injuries(player).list().isEmpty(); minutes++) {
			pass(player, 1);
			if (!Health.injuries(player).list().isEmpty() && minutes % 5 == 4) {
				Health.changeInjuries(player, injuries -> injuries.with(0, Treatment.BANDAGE.apply(Treatment.DISINFECT.apply(Treatment.UNDRESS.apply(injuries.list().getFirst())))));
			}
		}
		check(helper, Health.injuries(player).list().isEmpty(), "heals: " + Health.injuries(player));
		ApiGameTests.remove(player);
		helper.succeed();
	}

	@GameTest
	public void oldWorldsAndMissingMods(GameTestHelper helper) {
		String old = "{\"type\": \"deep_wound\", \"part\": \"torso\", \"severity\": 40, \"care\": {\"lodged\": true, \"cleaned\": 1}}";
		Injury arrow = Injury.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(old)).getOrThrow();
		check(helper, arrow.type() == InjuryType.DEEP_WOUND && arrow.care().stuck().equals(Lodged.of(ForeignBody.ARROW, 1)) && arrow.care().cleaned() == 1, "an arrow from before: " + arrow);
		Injuries all = Injuries.NONE;
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Health.injure(player, arrow);
		Health.injure(player, Treatment.EXTRACT.apply(shards(4), 0.3f));
		Health.injure(player, Injury.fresh(InjuryType.BURN, BodyPart.HEAD, 20));
		all = Health.injuries(player);
		var saved = Injuries.CODEC.encodeStart(JsonOps.INSTANCE, all).getOrThrow();
		check(helper, saved.toString().contains("\"deep_wound\"") && saved.toString().contains("\"malady-test:shrapnel_wound\""), "ids: " + saved);
		check(helper, Injuries.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().equals(all), "saved and loaded: " + saved);
		var buffer = Unpooled.buffer();
		Injuries.STREAM_CODEC.encode(buffer, all);
		check(helper, Injuries.STREAM_CODEC.decode(buffer).equals(all) && buffer.readableBytes() == 0, "sent");
		String gone = saved.toString().replace("malady-test:shrapnel_wound", "gone:wound");
		var left = Injuries.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(gone)).getOrThrow().list();
		check(helper, left.size() == 2 && left.getFirst().equals(arrow) && left.getLast().type() == InjuryType.BURN, "only the wound of the missing mod is gone: " + left);
		gone = saved.toString().replace("malady-test:shrapnel\"", "gone:thing\"");
		left = Injuries.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(gone)).getOrThrow().list();
		check(helper, left.size() == 3 && left.get(1).care().stuck().equals(Lodged.NOTHING), "an unknown thing is no longer in it: " + left);
		check(helper, InjuryType.valueOf("BITE") == InjuryType.BITE && InjuryType.values()[0] == InjuryType.BRUISE, "as when it was an enum");
		ApiGameTests.remove(player);
		helper.succeed();
	}
}
