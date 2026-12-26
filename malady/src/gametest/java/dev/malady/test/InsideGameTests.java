package dev.malady.test;

import com.mojang.serialization.JsonOps;
import dev.malady.agility.Agility;
import dev.malady.anatomy.Organ;
import dev.malady.anatomy.Passage;
import dev.malady.api.Health;
import dev.malady.body.BodyStat;
import dev.malady.food.MaladyItems;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Dressing;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import dev.malady.treatment.Advice;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Organs of players: what their injuries do, and what helps. */
public final class InsideGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Injury only(ServerPlayer player) {
		return Health.injuries(player).list().getFirst();
	}

	/** @param minutes until it was gone, they lay there, or an hour was over */
	private record Course(float minutes, boolean healed, boolean collapsed, float leastBlood, float mostInfection, float mostStrain) {
	}

	/** One injury of a player who eats and rests a little. @param how well all that is advised is done at once, or less than 0 for nothing at all */
	private static Course course(GameTestHelper helper, InjuryType type, BodyPart part, float severity, float how, Treatment... never) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Health.injure(player, Injury.fresh(type, part, severity));
		int ticks = player.tickCount;
		float blood = 100;
		float infection = 0;
		float strain = 0;
		int second = 0;
		for (; second < 3600 && player.isAlive() && !Health.collapsed(player) && !Health.injuries(player).list().isEmpty(); second++) {
			Injury now = only(player);
			Treatment next = how < 0 || second % 10 != 9 ? null : Advice.inside(now, treatment -> !treatment.surgical() && !List.of(never).contains(treatment));
			if (next != null) {
				Health.changeInjuries(player, all -> all.with(0, next.apply(all.list().getFirst(), how)));
			}
			infection = Math.max(infection, now.care().infection());
			strain = Math.max(strain, now.care().strain());
			player.tickCount = (player.tickCount / 20 + 1) * 20;
			Trauma.tick(player);
			blood = Math.min(blood, Health.body(player).get(BodyStat.BLOOD));
		}
		player.tickCount = ticks;
		Course course = new Course(second / 60f, Health.injuries(player).list().isEmpty(), Health.collapsed(player) || !player.isAlive(), blood, infection, strain);
		ApiGameTests.remove(player);
		return course;
	}

	/** "Everything survivable can be treated without electricity", also in a hurry; and what is bad kills if nobody cares. */
	@GameTest(maxTicks = 100)
	public void firstAidSavesFromAllOfThem(GameTestHelper helper) {
		for (InjuryType type : InjuryType.values()) {
			if (type.organ() == null) {
				continue;
			}
			BodyPart part = type == InjuryType.TORN_ARTERY ? BodyPart.LEFT_LEG : BodyPart.TORSO;
			Course nothing = course(helper, type, part, 65, -1);
			Course hurry = course(helper, type, part, 65, 0.5f);
			Course good = course(helper, type, part, 65, 1);
			String what = type + ": " + nothing + ", in a hurry " + hurry + ", well done " + good;
			check(helper, type == InjuryType.HURT_SPINE ? nothing.healed : nothing.collapsed, "without care. " + what);
			check(helper, good.healed && good.leastBlood > 70 && good.mostInfection < 50 && good.minutes < 40, "well done. " + what);
			check(helper, hurry.healed && hurry.minutes >= good.minutes, "in a hurry. " + what);
			check(helper, good.minutes < 0.75f * nothing.minutes || nothing.collapsed, "it is worth it. " + what);
			Course small = course(helper, type, part, 20, -1);
			check(helper, small.healed || type == InjuryType.TORN_ARTERY, "a small one heals by itself. " + type + ": " + small);
		}
		Course neck = course(helper, InjuryType.TORN_ARTERY, BodyPart.HEAD, 50, 1);
		check(helper, neck.healed, "packed, as nobody ties off a neck: " + neck);
		Course artery = course(helper, InjuryType.TORN_ARTERY, BodyPart.LEFT_ARM, 80, -1);
		check(helper, artery.minutes > 0.5f && artery.minutes < 3, "seconds count, but there are some: " + artery);
		helper.succeed();
	}

	@GameTest
	public void aTourniquetMustComeOff(GameTestHelper helper) {
		Injury torn = Injury.fresh(InjuryType.TORN_ARTERY, BodyPart.RIGHT_ARM, 60);
		Injury tied = Treatment.TOURNIQUET.apply(torn);
		check(helper, tied.flow() < 0.05f * torn.flow() && Treatment.LOOSEN.applies(tied) && !Treatment.PACK.applies(tied) && !Treatment.UNDRESS.applies(tied), "tied off: " + tied);
		Course in = course(helper, InjuryType.TORN_ARTERY, BodyPart.RIGHT_ARM, 60, 1);
		check(helper, in.mostStrain > 20 && in.mostStrain < 90, "the blood clots in time: " + in);
		Course forgotten = course(helper, InjuryType.TORN_ARTERY, BodyPart.RIGHT_ARM, 60, 1, Treatment.LOOSEN);
		check(helper, forgotten.mostStrain < 90, "as advised it is not forgotten: " + forgotten);
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Health.injure(player, tied);
		for (int i = 0; i < 900; i++) {
			player.tickCount = (player.tickCount / 20 + 1) * 20;
			Trauma.tick(player);
		}
		check(helper, only(player).care().strain() == 100 && only(player).severity() > 60, "the arm begins to die: " + only(player));
		ApiGameTests.remove(player);
		helper.succeed();
	}

	/** Nobody knows what is hurt inside before it was looked for. */
	@GameTest(maxTicks = 200)
	public void itHasToBeFound(GameTestHelper helper) {
		Injury liver = Injury.fresh(InjuryType.HURT_LIVER, BodyPart.TORSO, 50);
		check(helper, !liver.known() && !liver.title().equals(liver.type().title()), "only hurt inside");
		check(helper, Treatment.PRESS.applies(liver) && !Treatment.LISTEN.applies(liver) && !Treatment.PACK.applies(liver) && !Treatment.BANDAGE.applies(liver) && !Treatment.DISINFECT.applies(liver), "press the belly first");
		check(helper, !Treatment.PRESS.apply(liver, 0.2f).known() && Treatment.PRESS.apply(liver, 0.5f).known(), "found, if one takes care");
		Injury lung = Injury.fresh(InjuryType.HURT_LUNG, BodyPart.TORSO, 50);
		check(helper, Treatment.LISTEN.applies(lung) && !Treatment.PRESS.applies(lung) && Treatment.SEAL.applies(Treatment.LISTEN.apply(lung)), "listen to the chest");
		check(helper, Injury.fresh(InjuryType.TORN_ARTERY, BodyPart.LEFT_LEG, 50).known() && Injury.fresh(InjuryType.HURT_SPINE, BodyPart.TORSO, 50).known(), "these everybody sees");

		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Health.injure(player, lung);
		check(helper, Condition.BLEEDING.severity(Health.body(player), Health.injuries(player)) == 0 && Condition.HURT_INSIDE.severity(Health.body(player), Health.injuries(player)) > 0, "no blood outside");
		Treating.start(player, player, 0, Treatment.LISTEN, true);
		check(helper, Treating.active(player) == null, "not without a stethoscope");
		player.getInventory().add(new ItemStack(MaladyItems.STETHOSCOPE));
		Treating.start(player, player, 0, Treatment.LISTEN, true);
		helper.runAfterDelay(150, () -> {
			check(helper, only(player).known() && player.getInventory().countItem(MaladyItems.STETHOSCOPE) == 1, "found, and the stethoscope is still there");
			ApiGameTests.remove(player);
			helper.succeed();
		});
	}

	@GameTest
	public void itIsSavedAndSent(GameTestHelper helper) {
		for (Injury injury : List.of(Treatment.TOURNIQUET.apply(Injury.fresh(InjuryType.TORN_ARTERY, BodyPart.LEFT_ARM, 50), 0.7f),
				Treatment.SEAL.apply(Injury.fresh(InjuryType.HURT_LUNG, BodyPart.TORSO, 50), 0.4f).withCare(Treatment.LISTEN.apply(Injury.fresh(InjuryType.HURT_LUNG, BodyPart.TORSO, 50)).care().withStrain(37).withCleaned(2, 0).withClosed(0.6f)))) {
			var saved = Injury.CODEC.encodeStart(JsonOps.INSTANCE, injury).getOrThrow();
			check(helper, Injury.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().equals(injury), "saved: " + saved);
			var buffer = Unpooled.buffer();
			Injury.STREAM_CODEC.encode(buffer, injury);
			Injury sent = Injury.STREAM_CODEC.decode(buffer);
			check(helper, sent.equals(injury) && buffer.readableBytes() == 0, "sent: " + injury + ", got " + sent);
		}
		helper.succeed();
	}

	@GameTest
	public void theyWeighOnTheBody(GameTestHelper helper) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Health.injure(player, Injury.fresh(InjuryType.HURT_LUNG, BodyPart.TORSO, 70));
		float breath = Trauma.staminaFactor(player);
		Health.changeInjuries(player, all -> all.with(0, all.list().getFirst().withCare(all.list().getFirst().care().withStrain(90))));
		check(helper, breath < 0.6f && Trauma.staminaFactor(player) < 0.5f * breath, "short of breath: " + breath + ", " + Trauma.staminaFactor(player));
		Health.healFully(player);
		check(helper, !Agility.crawls(player), "stands");
		Health.injure(player, Injury.fresh(InjuryType.HURT_SPINE, BodyPart.TORSO, 60));
		check(helper, Agility.crawls(player) && !Trauma.canRun(player) && Treatment.SPLINT.applies(only(player)), "the legs give way");
		check(helper, only(player).care().dressing() == Dressing.NONE && !Treatment.BANDAGE.applies(only(player)), "a brace, no bandage");
		Health.healFully(player);
		check(helper, !Agility.crawls(player), "and carry again");
		ApiGameTests.remove(player);
		helper.succeed();
	}

	/** A line through an organ hurts it, unless the game rule spares it. */
	@GameTest
	public void whatIsOnTheWayIsHurt(GameTestHelper helper) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Set<InjuryType> seen = new java.util.HashSet<>();
		for (Organ organ : EnumSet.allOf(Organ.class)) {
			Passage through = new Passage(List.of(new Passage.Stretch(BodyPart.TORSO, null, 0, 0.25), new Passage.Stretch(BodyPart.TORSO, organ, 0.05, 0.2)));
			List<Injury> hurt = Health.hurtInside(player, through, 60);
			check(helper, hurt.size() <= 1 && (hurt.isEmpty() || hurt.getFirst().severity() > 40), organ + ": " + hurt);
			hurt.forEach(each -> seen.add(each.type()));
			check(helper, hurt.isEmpty() == (organ == Organ.BRAIN || organ == Organ.SKULL || organ == Organ.RIBS || organ == Organ.BONE), organ + ": " + hurt);
		}
		check(helper, seen.size() == 8, "all kinds: " + seen);
		Passage both = new Passage(new ArrayList<>(List.of(new Passage.Stretch(BodyPart.TORSO, Organ.LEFT_LUNG, 0.05, 0.1), new Passage.Stretch(BodyPart.TORSO, Organ.RIGHT_LUNG, 0.1, 0.3))));
		check(helper, Health.hurtInside(player, both, 60).size() == 1, "one for both lungs");
		var rules = helper.getLevel().getGameRules();
		var before = rules.copy(helper.getLevel().enabledFeatures());
		try {
			var server = helper.getLevel().getServer();
			server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "gamerule maladyOrgans false");
			check(helper, Health.hurtInside(player, both, 60).isEmpty(), "spared");
		} finally {
			rules.assignFrom(before, helper.getLevel().getServer());
		}
		ApiGameTests.remove(player);
		helper.succeed();
	}

	private static dev.malady.treatment.Pulse feel(ServerPlayer player, float well) {
		return dev.malady.treatment.PulseAccess.feel(player, well);
	}

	@GameTest
	public void thePulseTells(GameTestHelper helper) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		var calm = feel(player, 1);
		check(helper, calm.reads() == dev.malady.treatment.Pulse.Reads.CALM && calm.beats() >= 60 && calm.beats() <= 80, "healthy: " + calm);
		check(helper, feel(player, 0.1f).beats() == 0 && feel(player, 0.1f).reads() == dev.malady.treatment.Pulse.Reads.UNSURE, "shaking fingers tell nothing");
		check(helper, feel(player, 0.5f).beats() % 20 == 0, "in a hurry only about");
		Health.change(player, body -> body.with(BodyStat.BLOOD, 70));
		var thin = feel(player, 1);
		check(helper, thin.reads() == dev.malady.treatment.Pulse.Reads.THIN && thin.beats() > calm.beats() + 20, "little blood: " + thin);
		Health.injure(player, Injury.fresh(InjuryType.HURT_LIVER, BodyPart.TORSO, 60));
		check(helper, feel(player, 1).reads() == dev.malady.treatment.Pulse.Reads.INSIDE, "and it is lost inside: " + feel(player, 1));
		check(helper, feel(player, 0.5f).reads() == dev.malady.treatment.Pulse.Reads.THIN, "which nobody tells in a hurry");
		Health.injure(player, Injury.fresh(InjuryType.HURT_HEART, BodyPart.TORSO, 30));
		check(helper, feel(player, 1).reads() == dev.malady.treatment.Pulse.Reads.STUMBLES, "the heart: " + feel(player, 1));
		Health.changeInjuries(player, all -> dev.malady.injury.Injuries.NONE);
		Health.change(player, body -> body.with(BodyStat.BLOOD, 100).with(BodyStat.TEMPERATURE, 32));
		check(helper, feel(player, 1).reads() == dev.malady.treatment.Pulse.Reads.COLD && feel(player, 1).beats() < calm.beats(), "cold: " + feel(player, 1));
		Health.change(player, body -> body.with(BodyStat.TEMPERATURE, 39.5f));
		check(helper, feel(player, 1).reads() == dev.malady.treatment.Pulse.Reads.HOT, "fever: " + feel(player, 1));

		check(helper, dev.malady.treatment.Pulse.arm(player) == BodyPart.LEFT_ARM, "the left wrist");
		Injury tied = Treatment.TOURNIQUET.apply(Injury.fresh(InjuryType.TORN_ARTERY, BodyPart.LEFT_ARM, 40));
		Health.injure(player, tied);
		check(helper, dev.malady.treatment.Pulse.arm(player) == BodyPart.RIGHT_ARM, "or the right one, if that is tied off");
		Health.injure(player, Treatment.TOURNIQUET.apply(Injury.fresh(InjuryType.TORN_ARTERY, BodyPart.RIGHT_ARM, 40)));
		check(helper, feel(player, 1).reads() == dev.malady.treatment.Pulse.Reads.NONE && feel(player, 1).beats() == 0, "nothing below a tourniquet");
		ApiGameTests.remove(player);
		helper.succeed();
	}

	@GameTest(maxTicks = 200)
	public void fingersAtAWrist(GameTestHelper helper) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Treating.start(player, player, -1, Treatment.PULSE, false);
		var active = Treating.active(player);
		check(helper, active != null && active.treatment() == Treatment.PULSE && active.injury() == -1 && active.part() == BodyPart.LEFT_ARM, "without any wound: " + active);
		Treating.start(player, player, -1, Treatment.LISTEN, false);
		check(helper, Treating.active(player).equals(active), "one thing at a time");
		Treating.result(player, 1);
		helper.runAfterDelay(30, () -> {
			check(helper, Treating.active(player) == null && Health.injuries(player).list().isEmpty(), "done, and nothing has changed");
			Treating.start(player, player, -1, Treatment.BANDAGE, true);
			check(helper, Treating.active(player) == null, "all else needs a wound");
			Treating.start(player, player, -1, Treatment.PULSE, true);
			check(helper, Treating.active(player).ticks() == Treatment.PULSE.ticks(), "in a hurry");
			helper.runAfterDelay(Treatment.PULSE.ticks() + 5, () -> {
				check(helper, Treating.active(player) == null, "over");
				ApiGameTests.remove(player);
				helper.succeed();
			});
		});
	}

	/** The whole way, as advised. @return the injury after so many minutes, or null if it has healed */
	private static Injury later(GameTestHelper helper, Injury injury, int minutes) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Health.injure(player, injury);
		for (int i = 0; i < 60 * minutes && !Health.injuries(player).list().isEmpty(); i++) {
			Health.change(player, body -> body.with(BodyStat.BLOOD, 100).with(BodyStat.VITALITY, 100));
			player.tickCount = (player.tickCount / 20 + 1) * 20;
			Trauma.tick(player);
		}
		Injury left = Health.injuries(player).list().isEmpty() ? null : only(player);
		ApiGameTests.remove(player);
		return left;
	}

	@GameTest
	public void surgeryStepByStep(GameTestHelper helper) {
		for (InjuryType type : List.of(InjuryType.HURT_LIVER, InjuryType.HURT_KIDNEY, InjuryType.HURT_LUNG, InjuryType.HURT_HEART, InjuryType.HURT_STOMACH, InjuryType.HURT_GUTS, InjuryType.TORN_ARTERY)) {
			boolean bleeds = type == InjuryType.HURT_LIVER || type == InjuryType.HURT_KIDNEY || type == InjuryType.TORN_ARTERY;
			Injury injury = Injury.fresh(type, BodyPart.TORSO, 60);
			check(helper, injury.known() == Treatment.OPEN.applies(injury), "not before it is known: " + type);
			injury = injury.withCare(injury.care().withFound(true));
			List<Treatment> done = new ArrayList<>();
			Injury open = null;
			for (Treatment next; done.size() < 9 && (next = Advice.inside(injury, treatment -> true)) != null; ) {
				check(helper, next.applies(injury), next + " for " + injury);
				injury = next.apply(injury, 0.9f);
				done.add(next);
				open = next == Treatment.OPEN ? injury : open;
			}
			List<Treatment> cut = done.subList(done.indexOf(Treatment.OPEN), done.size());
			check(helper, cut.equals(bleeds ? List.of(Treatment.OPEN, Treatment.CLAMP, Treatment.RINSE, Treatment.SEW, Treatment.CLOSE) : List.of(Treatment.OPEN, Treatment.RINSE, Treatment.SEW, Treatment.CLOSE)), type + ": " + done);
			check(helper, injury.care().closed() && !injury.care().opened() && !injury.care().dressed() && injury.flow() < 0.5f, "sewn and closed: " + injury);
			check(helper, !Treatment.PACK.applies(injury) && !Treatment.SEAL.applies(injury) && !Treatment.OPEN.applies(injury), "nothing more to do: " + injury);
			Injury left = later(helper, Injury.fresh(type, BodyPart.TORSO, 60).withBleeding(0), 8);
			Injury mended = later(helper, injury, 8);
			check(helper, mended == null || left != null && 60 - mended.severity() > 1.8f * (60 - left.severity()) && mended.care().infection() < 40, type + " heals faster: " + mended + ", else " + left);
			Injury forgotten = later(helper, open, 8);
			check(helper, forgotten != null && forgotten.severity() >= 60 && forgotten.care().infection() > 60, "an open body festers: " + forgotten);
		}
		check(helper, !Treatment.OPEN.applies(Injury.fresh(InjuryType.TORN_ARTERY, BodyPart.LEFT_ARM, 60)) && !Treatment.OPEN.applies(Injury.fresh(InjuryType.HURT_SPINE, BodyPart.TORSO, 60)), "neither arms nor the spine");
		for (Injury injury : List.of(Treatment.OPEN.apply(Injury.fresh(InjuryType.HURT_LIVER, BodyPart.TORSO, 50), 0.7f), Treatment.CLAMP.apply(Treatment.OPEN.apply(Injury.fresh(InjuryType.HURT_LIVER, BodyPart.TORSO, 50), 0.7f)))) {
			check(helper, Injury.CODEC.parse(JsonOps.INSTANCE, Injury.CODEC.encodeStart(JsonOps.INSTANCE, injury).getOrThrow()).getOrThrow().equals(injury), "saved: " + injury);
			var buffer = Unpooled.buffer();
			Injury.STREAM_CODEC.encode(buffer, injury);
			check(helper, Injury.STREAM_CODEC.decode(buffer).equals(injury), "sent: " + injury);
		}
		helper.succeed();
	}

	/** Another player, who lies down, with painkillers; and afterwards there is a cut to heal. */
	@GameTest(maxTicks = 400)
	public void anOperation(GameTestHelper helper) {
		ServerPlayer patient = ApiGameTests.player(helper, 2.5);
		ServerPlayer surgeon = ApiGameTests.player(helper, 3.5);
		Injury liver = Injury.fresh(InjuryType.HURT_LIVER, BodyPart.TORSO, 50);
		Health.injure(patient, liver.withCare(liver.care().withFound(true)));
		for (var item : List.of(MaladyItems.SCALPEL, MaladyItems.CLAMP)) {
			surgeon.getInventory().add(new ItemStack(item));
			patient.getInventory().add(new ItemStack(item));
		}
		surgeon.getInventory().add(new ItemStack(MaladyItems.SUTURE_KIT, 2));
		Treating.start(patient, patient, 0, Treatment.OPEN, true);
		check(helper, Treating.active(patient) == null, "nobody opens themselves");
		Treating.start(surgeon, patient, 0, Treatment.OPEN, true);
		check(helper, Treating.active(surgeon) == null, "not while the patient stands");
		dev.malady.agility.AgilityAccess.crawl(patient, true);
		Treating.start(surgeon, patient, 0, Treatment.OPEN, true);
		check(helper, Treating.active(surgeon) == null, "not without painkillers");
		Health.change(patient, body -> body.with(BodyStat.PAIN_RELIEF, 100));
		operate(helper, surgeon, patient, new ArrayList<>(List.of(Treatment.OPEN, Treatment.CLAMP, Treatment.SEW, Treatment.CLOSE)), () -> {
			var list = Health.injuries(patient).list();
			check(helper, list.size() == 2 && list.getFirst().care().closed() && !list.getFirst().care().opened(), "sewn: " + list);
			check(helper, list.get(1).type() == InjuryType.LACERATION && list.get(1).care().closed() && list.get(1).part() == BodyPart.TORSO, "and the cut: " + list);
			check(helper, surgeon.getInventory().countItem(MaladyItems.SUTURE_KIT) == 0 && surgeon.getInventory().countItem(MaladyItems.SCALPEL) == 1, "what it took");
			dev.malady.agility.AgilityAccess.crawl(patient, false);
			check(helper, !Trauma.onBack(patient), "gets up");
			ApiGameTests.remove(patient);
			ApiGameTests.remove(surgeon);
			helper.succeed();
		});
	}

	private static void operate(GameTestHelper helper, ServerPlayer surgeon, ServerPlayer patient, List<Treatment> steps, Runnable then) {
		if (steps.isEmpty()) {
			then.run();
			return;
		}
		Treatment step = steps.removeFirst();
		Treating.start(surgeon, patient, 0, step, false);
		check(helper, Treating.active(surgeon) != null && Trauma.onBack(patient), step + " begins: " + Health.injuries(patient));
		helper.runAfterDelay(5, () -> {
			Treating.result(surgeon, 0.9f);
			helper.runAfterDelay(25, () -> {
				check(helper, Treating.active(surgeon) == null, step + " is done");
				operate(helper, surgeon, patient, steps, then);
			});
		});
	}
}
