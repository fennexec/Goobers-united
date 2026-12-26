package dev.malady.test;

import dev.malady.api.Health;
import dev.malady.body.BodyStat;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Advice;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Locale;

/** How long the injuries of organs give, and how long they take: with ordinary hands, some of them late. */
public final class OrganTimesGameTests {
	private static final int HOUR = 3600;
	private static final int NEVER = -1;

	/** Who helps, and when: seconds until the first aid and until the operation. */
	private enum Help {
		NONE(NEVER, NEVER), SOON(30, NEVER), LATE(90, NEVER), OPERATED(30, 240);

		private final int aid;
		private final int surgery;

		Help(int aid, int surgery) {
			this.aid = aid;
			this.surgery = surgery;
		}
	}

	/** In seconds, or {@link #NEVER}. */
	private record Course(int collapse, int death, int healed, int better, float blood, float infection) {
		@Override
		public String toString() {
			return String.format(Locale.ROOT, "%-22s blood %3.0f inf %3.0f", death != NEVER ? "falls " + time(collapse) + " DEAD " + time(death) : (collapse != NEVER ? "falls " + time(collapse) + " " : "") + "half " + time(better) + " well " + time(healed), blood, infection);
		}
	}

	private static String time(int seconds) {
		return seconds == NEVER ? "-" : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
	}

	private static Treatment next(Injury injury, boolean surgery) {
		if (injury.type().organ() != null) {
			return Advice.inside(injury, treatment -> surgery || !treatment.surgical());
		}
		for (Treatment treatment : new Treatment[] {Treatment.STITCH, Treatment.BANDAGE}) {
			if (treatment.applies(injury)) {
				return treatment;
			}
		}
		return null;
	}

	private static Course course(GameTestHelper helper, Help help, List<Injury> injuries) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		injuries.forEach(injury -> Health.injure(player, injury));
		int ticks = player.tickCount;
		int collapse = NEVER;
		int death = NEVER;
		int healed = NEVER;
		int better = NEVER;
		float blood = 100;
		float infection = 0;
		for (int second = 0; second < HOUR; second++) {
			if (help.aid != NEVER && second >= help.aid && second % 10 == 0) { // one thing after another
				boolean surgery = help.surgery != NEVER && second >= help.surgery;
				var list = Health.injuries(player).list();
				for (int i = list.size() - 1; i >= 0; i--) { // organs come last, and first here
					Treatment next = next(list.get(i), surgery);
					if (next != null) {
						int at = i;
						Health.changeInjuries(player, all -> all.with(at, next.apply(all.list().get(at), 0.7f)));
						break;
					}
				}
			}
			player.tickCount = (player.tickCount / 20 + 1) * 20;
			Trauma.tick(player);
			var now = Health.injuries(player);
			blood = Math.min(blood, Health.body(player).get(BodyStat.BLOOD));
			infection = Math.max(infection, now.infection());
			if (collapse == NEVER && Health.collapsed(player)) {
				collapse = second;
			}
			if (!player.isAlive()) {
				death = second;
				break;
			}
			float left = (float) now.list().stream().mapToDouble(Injury::severity).max().orElse(0);
			if (better == NEVER && left <= injuries.getLast().severity() / 2) {
				better = second;
			}
			if (now.list().isEmpty()) {
				healed = second;
				break;
			}
		}
		player.tickCount = ticks;
		ApiGameTests.remove(player);
		return new Course(collapse, death, healed, better, blood, infection);
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	/** What docs/ORGANS.md promises. All of it is written to the log as well, to be read when something is changed. */
	@GameTest(maxTicks = 100)
	public void times(GameTestHelper helper) {
		for (InjuryType type : InjuryType.values()) {
			if (type.organ() == null) {
				continue;
			}
			for (BodyPart part : type == InjuryType.TORN_ARTERY ? new BodyPart[] {BodyPart.LEFT_LEG, BodyPart.TORSO} : new BodyPart[] {BodyPart.TORSO}) {
				for (int severity : new int[] {30, 50, 65, 90}) {
					Injury inside = Injury.fresh(type, part, severity);
					compare(helper, type + " in " + part + ", " + severity, type, part, severity, List.of(inside), false);
					if (severity == 65) { // with the way in and out of a bullet
						compare(helper, type + " in " + part + ", shot", type, part, severity, List.of(Injury.fresh(InjuryType.DEEP_WOUND, part, 36), Injury.fresh(InjuryType.DEEP_WOUND, part, 50), inside), true);
					}
				}
			}
		}
		helper.succeed();
	}

	private static void compare(GameTestHelper helper, String name, InjuryType type, BodyPart part, int severity, List<Injury> all, boolean shot) {
		Course none = course(helper, Help.NONE, all);
		Course soon = course(helper, Help.SOON, all);
		Course late = course(helper, Help.LATE, all);
		Course operated = course(helper, Help.OPERATED, all);
		String what = String.format(Locale.ROOT, "%-28s | none %s | soon %s | late %s | operated %s", name, none, soon, late, operated);
		System.out.println("TIMES " + what);
		check(helper, soon.collapse == NEVER && soon.healed != NEVER && soon.healed < 30 * 60, "first aid within half a minute saves, and it is over in a day and a half: " + what);
		check(helper, soon.healed <= late.healed || late.collapse != NEVER, "sooner is better, but who lies there heals faster: " + what);
		check(helper, none.healed == NEVER || soon.healed < 0.8f * none.healed, "first aid is worth it: " + what);
		boolean spine = type == InjuryType.HURT_SPINE;
		if (severity >= 65 && !spine) {
			check(helper, none.collapse != NEVER, "without help one falls: " + what);
			boolean artery = type == InjuryType.TORN_ARTERY;
			check(helper, none.collapse > (artery ? 75 : 150) && (!artery || none.collapse < 180), "but there is time to act: " + what);
		}
		if (!spine && part == BodyPart.TORSO && severity >= 65 && !shot) {
			float most = type == InjuryType.TORN_ARTERY ? 0.85f : 0.7f; // there the gauze does most of it
			check(helper, operated.healed != NEVER && operated.healed < most * soon.healed && operated.collapse == NEVER, "an operation is worth it: " + what);
		}
		if (spine && severity == 65 && !shot) {
			check(helper, soon.healed > 5 * 60, "nobody walks off with a broken spine: " + what);
		}
	}
}
