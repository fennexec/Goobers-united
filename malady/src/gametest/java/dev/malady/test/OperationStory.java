package dev.malady.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.malady.agility.Agility;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.client.TreatingClient;
import dev.malady.client.screen.BodyScreen;
import dev.malady.food.MaladyItems;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Surgery;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Operating;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * One story from the shot to the healed body, by hand and with real keys on both sides, and with all that goes wrong between two players: getting up, leaving the game, being attacked and dying
 * in the middle of an operation. After each chapter the server and both games have to know the same.
 */
final class OperationStory {
	private static final int Y = -60;
	private static final int PATIENCE = 60;

	private final ClientGameTestContext context;
	private final TestServerContext server;
	private final TwoPlayers.Guest guest;
	private long began = System.nanoTime();

	private OperationStory(ClientGameTestContext context, TestServerContext server, TwoPlayers.Guest guest) {
		this.context = context;
		this.server = server;
		this.guest = guest;
	}

	static void tell(ClientGameTestContext context, TestServerContext server, TwoPlayers.Guest guest) {
		new OperationStory(context, server, guest).tell();
	}

	/** What there is to know about both players, without the numbers that change by the second. */
	static String seen(Level level) {
		StringBuilder text = new StringBuilder();
		level.players().stream().sorted(Comparator.comparing(player -> player.getGameProfile().name())).forEach(player -> {
			text.append(player.getGameProfile().name()).append(Trauma.collapsed(player) ? " unconscious" : Trauma.onBack(player) ? " on the back" : Agility.crawls(player) ? " crawls" : " up");
			Treating.Active active = Treating.active(player);
			text.append(active == null ? "" : " does " + active.treatment().id()).append(Treating.work(player) == null ? "" : " by hand");
			for (Injury injury : Trauma.injuries(player).list()) {
				var care = injury.care();
				text.append(' ').append(injury.type()).append('/').append(injury.part()).append('/').append(care.surgery()).append('/').append(care.dressing())
						.append(care.closed() ? "/closed" : "").append(care.found() ? "/found" : "");
			}
			text.append("; ");
		});
		return text.toString();
	}

	private static Player other(Minecraft client) {
		return client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
	}

	private <T> T ask(Function<MinecraftServer, T> question) {
		return server.computeOnServer(question::apply);
	}

	private <T> T askOf(String name, Function<ServerPlayer, T> question) {
		return ask(s -> question.apply(TwoPlayers.player(s, name)));
	}

	private void check(boolean condition, String message) {
		if (!condition) {
			context.takeScreenshot("malady-story-wrong");
			throw new AssertionError(message + ". The server: " + ask(s -> seen(s.overworld())) + " This game: " + context.computeOnClient(client -> client.level == null ? "none" : seen(client.level) + client.screen));
		}
	}

	private void until(String what, int ticks, Predicate<MinecraftServer> condition) {
		for (int i = 0; i < ticks; i++) {
			if (ask(condition::test)) {
				return;
			}
			context.waitTick();
		}
		check(false, "never: " + what);
	}

	private void untilOf(String name, String what, int ticks, Predicate<ServerPlayer> condition) {
		until(name + " " + what, ticks, s -> TwoPlayers.player(s, name) != null && condition.test(TwoPlayers.player(s, name)));
	}

	/** Everyone has to know the same, a moment later at most. */
	private void chapter(String name) {
		String here = "";
		String there = "";
		String real = "";
		for (int i = 0; i < 12; i++) {
			context.waitTicks(5);
			real = ask(s -> seen(s.overworld()));
			here = context.computeOnClient(client -> seen(client.level));
			there = guest.ask(context, "see");
			if (real.equals(here) && real.equals(there)) {
				System.out.printf("STORY %-28s %5.1f s  %s%n", name, (System.nanoTime() - began) / 1e9, real);
				return;
			}
		}
		check(false, name + ": they do not know the same. The other game: " + there + " This one: " + here);
	}

	private void places() {
		server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 45");
		server.runCommand("tp Patient 0.5 " + Y + " 2.1 90 0");
		context.waitTicks(8);
	}

	private static int count(ServerPlayer player, Item item) {
		return player.getInventory().countItem(item);
	}

	private static Injury first(Player player) {
		return Trauma.injuries(player).list().getFirst();
	}

	/** @return the place in the list, on the patient, of what was hurt inside */
	private int organ() {
		return askOf("Patient", patient -> {
			var list = Trauma.injuries(patient).list();
			for (int i = 0; i < list.size(); i++) {
				if (list.get(i).type().hidden()) {
					return i;
				}
			}
			return -1;
		});
	}

	private Injury inside() {
		int index = organ();
		return askOf("Patient", patient -> Trauma.injuries(patient).list().get(index));
	}

	private void begin(Treatment treatment) {
		places();
		int index = organ();
		context.runOnClient(client -> TreatingClient.treat(other(client), index, treatment, false));
		untilOf("Healer", "begins to " + treatment, PATIENCE, healer -> Treating.active(healer) != null);
	}

	private void byHand(Treatment treatment) {
		begin(treatment);
		finish(treatment);
	}

	private void finish(Treatment treatment) {
		MaladyPictures.play(context, "story-" + treatment.id(), picture -> { });
		untilOf("Healer", "ends to " + treatment, PATIENCE, healer -> Treating.active(healer) == null);
		context.waitTicks(20); // the result is read
		context.setScreen(() -> null);
	}

	private void refused(Treatment treatment, String why) {
		places();
		int index = organ();
		context.runOnClient(client -> TreatingClient.treat(other(client), index, treatment, false));
		context.waitTicks(PATIENCE);
		check(askOf("Healer", healer -> Treating.active(healer) == null) && context.computeOnClient(client -> client.screen == null), "refused, " + why);
	}

	/** An operation that was broken off changes nothing and leaves nobody stuck. */
	private void brokenOff(String why, Surgery stays, int kits) {
		untilOf("Healer", "stops, " + why, 100, healer -> Treating.active(healer) == null);
		context.waitTicks(30);
		check(context.computeOnClient(client -> client.screen == null), "the screen closes, " + why);
		check(inside().care().surgery() == stays && !inside().care().closed(), "it stays as it was, " + why + ": " + inside());
		check(askOf("Healer", healer -> count(healer, MaladyItems.SUTURE_KIT)) == kits, "nothing was used, " + why);
		check(askOf("Healer", OperationStory::fast), "the surgeon can walk again, " + why);
	}

	private static boolean fast(ServerPlayer player) {
		return player.getAttribute(Attributes.MOVEMENT_SPEED).getModifiers().stream().noneMatch(modifier -> modifier.id().getPath().equals("treating"));
	}

	private void tell() {
		server.runCommand("gamerule doMobSpawning false");
		server.runCommand("time set noon");
		for (String name : List.of("Healer", "Patient")) {
			server.runCommand("clear " + name);
			server.runCommand("malady body reset " + name);
			for (String item : List.of("painkillers", "scalpel", "clamp", "suture_kit 12", "gauze 4", "bandage 8", "disinfectant 8")) {
				server.runCommand("give " + name + " malady:" + item);
			}
		}
		places();
		shotAndHelpedUp();
		firstAid();
		openedAndDisturbed();
		sewnAndHealed();
		theOtherWayRound();
		deathOnTheTable();
	}

	private void shotAndHelpedUp() {
		server.runOnServer(s -> {
			ServerPlayer patient = TwoPlayers.player(s, "Patient");
			Trauma.injure(patient, Injury.fresh(InjuryType.DEEP_WOUND, BodyPart.TORSO, 36));
			Trauma.injure(patient, Injury.fresh(InjuryType.HURT_LIVER, BodyPart.TORSO, 65));
		});
		server.runCommand("malady body set Patient vitality 3");
		server.runCommand("damage Patient 4 minecraft:generic");
		untilOf("Patient", "falls", 40, Trauma::collapsed);
		chapter("shot");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(8)); // nothing in the hand
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyUse);
		untilOf("Patient", "wakes", 300, patient -> !Trauma.collapsed(patient));
		context.getInput().releaseKey(options -> options.keyUse);
		chapter("helped up");
	}

	/** Does what the body screen shows in gold until it shows nothing any more. */
	private void firstAid() {
		List<String> done = new ArrayList<>();
		while (true) {
			places();
			context.getInput().pressKey(InputConstants.KEY_H);
			context.waitFor(client -> client.screen instanceof BodyScreen, 40);
			Object[] next = context.computeOnClient(client -> {
				var list = Trauma.injuries(other(client)).list();
				for (int i = list.size() - 1; i >= 0; i--) {
					Treatment treatment = ((BodyScreen) client.screen).next(list.get(i));
					if (treatment != null) {
						return new Object[] {i, treatment};
					}
				}
				return null;
			});
			if (next == null) {
				context.setScreen(() -> null);
				break;
			}
			Treatment treatment = (Treatment) next[1];
			done.add(treatment.id());
			check(done.size() < 12 && !treatment.surgical(), "the advice comes to an end: " + done);
			context.runOnClient(client -> TreatingClient.treat(other(client), (int) next[0], treatment, false));
			untilOf("Healer", "begins to " + treatment, PATIENCE, healer -> Treating.active(healer) != null);
			finish(treatment);
		}
		System.out.println("STORY first aid as advised: " + done);
		float flow = askOf("Patient", patient -> (float) Trauma.injuries(patient).list().stream().mapToDouble(Injury::flow).sum());
		check(done.size() >= 3 && flow < 5 && inside().known(), "first aid helped: " + done + ", still " + flow);
		chapter("first aid");
	}

	private void openedAndDisturbed() {
		refused(Treatment.OPEN, "the patient stands");
		server.runCommand("malady body set Patient pain_relief 0");
		guest.tell(context, "press crawl");
		untilOf("Patient", "crawls", 40, Agility::crawls);
		refused(Treatment.OPEN, "it would hurt");
		guest.tell(context, "press crawl");
		untilOf("Patient", "is up", 40, patient -> !Agility.crawls(patient));
		for (int i = 0; i < 2; i++) {
			guest.tell(context, "use 0 50");
		}
		float relief = askOf("Patient", patient -> Bodies.get(patient).get(BodyStat.PAIN_RELIEF));
		int pills = askOf("Patient", patient -> dev.malady.treatment.Medicine.left(patient.getInventory().getItem(0)));
		check(relief >= Operating.NUMB && pills == 6, "two painkillers are enough: " + relief + " %, still " + pills);
		guest.tell(context, "press crawl");
		untilOf("Patient", "crawls", 40, Agility::crawls);
		byHand(Treatment.OPEN);
		check(inside().care().surgery() == Surgery.OPEN && askOf("Patient", Trauma::onBack), "open: " + inside());
		chapter("opened");
		guest.tell(context, "picture malady-story-on-the-back");

		int kits = askOf("Healer", healer -> count(healer, MaladyItems.SUTURE_KIT));
		begin(Treatment.CLAMP);
		context.waitTicks(20);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		brokenOff("closed the screen", Surgery.OPEN, kits);
		chapter("surgeon stops");

		begin(Treatment.CLAMP);
		context.waitTicks(20);
		guest.tell(context, "press crawl");
		brokenOff("the patient got up", Surgery.OPEN, kits);
		check(askOf("Patient", patient -> !Trauma.onBack(patient) && !Agility.crawls(patient)), "stands with an open body");
		chapter("patient gets up");
		guest.tell(context, "press crawl");
		untilOf("Patient", "crawls", 40, Agility::crawls);

		server.runCommand("time set midnight");
		context.waitTicks(40);
		float[] dark = {askOf("Patient", Operating::dark), context.computeOnClient(client -> Operating.dark(other(client)))};
		check(dark[0] > 0.3f && Math.abs(dark[0] - dark[1]) < 0.01f, "the night is as dark for the surgeon: " + dark[0] + ", seen " + dark[1]);
		byHand(Treatment.CLAMP);
		server.runCommand("time set noon");
		check(inside().care().surgery() == Surgery.CLAMPED, "clamped: " + inside());
		chapter("clamped at night");

		begin(Treatment.SEW);
		context.waitTicks(20);
		server.runOnServer(s -> {
			ServerPlayer healer = TwoPlayers.player(s, "Healer");
			var zombie = EntityType.ZOMBIE.create(healer.level(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
			healer.invulnerableTime = 0;
			healer.hurtServer(healer.level(), healer.damageSources().mobAttack(zombie), 2);
		});
		brokenOff("attacked", Surgery.CLAMPED, kits);
		server.runCommand("malady body reset Healer");
		chapter("surgeon attacked");

		begin(Treatment.SEW);
		context.waitTicks(20);
		guest.out().println("rejoin");
		untilOf("Healer", "stops, the patient left", 200, healer -> Treating.active(healer) == null);
		guest.hear(context, "ok");
		context.waitTicks(20);
		brokenOff("the patient left", Surgery.CLAMPED, kits);
		check(askOf("Patient", patient -> !Trauma.onBack(patient)), "comes back on their feet");
		chapter("patient left and is back");
	}

	private void sewnAndHealed() {
		guest.tell(context, "press crawl");
		untilOf("Patient", "crawls", 40, Agility::crawls);
		int kits = askOf("Healer", healer -> count(healer, MaladyItems.SUTURE_KIT));
		byHand(Treatment.SEW);
		byHand(Treatment.CLOSE);
		check(askOf("Healer", healer -> count(healer, MaladyItems.SUTURE_KIT)) == kits - 2, "two suture kits");
		check(inside().care().closed() && !inside().care().opened(), "sewn: " + inside());
		chapter("sewn and closed");
		untilOf("Patient", "may turn around", 700, patient -> !Trauma.onBack(patient));
		guest.tell(context, "press crawl");
		untilOf("Patient", "gets up", 40, patient -> !Agility.crawls(patient));
		chapter("gets up");
		int minutes = askOf("Patient", patient -> {
			int ticks = patient.tickCount;
			int seconds = 0;
			for (; seconds < 1800 && !Trauma.injuries(patient).list().isEmpty(); seconds++) {
				Bodies.update(patient, body -> body.with(BodyStat.HYDRATION, 90).with(BodyStat.NUTRITION, 90));
				patient.tickCount = (patient.tickCount / 20 + 1) * 20;
				Trauma.tick(patient);
			}
			patient.tickCount = ticks;
			return seconds / 60;
		});
		check(askOf("Patient", patient -> patient.isAlive() && !Trauma.collapsed(patient) && Trauma.injuries(patient).list().isEmpty()), "healed");
		System.out.println("STORY healed after " + minutes + " more minutes");
		chapter("healed");
	}

	/** Now the second game does the work, and this one lies there. */
	private void theOtherWayRound() {
		server.runCommand("tp Patient 0.5 " + Y + " 0.5 0 45");
		server.runCommand("tp Healer 0.5 " + Y + " 2.1 90 0");
		server.runOnServer(s -> {
			Injury guts = Injury.fresh(InjuryType.HURT_GUTS, BodyPart.TORSO, 55);
			Trauma.injure(TwoPlayers.player(s, "Healer"), guts.withCare(guts.care().withFound(true)));
		});
		server.runCommand("malady body set Healer pain_relief 100");
		context.getInput().pressKey(InputConstants.KEY_Z);
		untilOf("Healer", "crawls", 40, Agility::crawls);
		for (Treatment treatment : List.of(Treatment.OPEN, Treatment.SEW, Treatment.CLOSE)) {
			guest.tell(context, "treat 0 " + treatment.name());
			check(askOf("Healer", healer -> treatment == Treatment.OPEN ? first(healer).care().opened() : first(healer).care().closed()), "the other one can as well: " + treatment);
			if (treatment == Treatment.OPEN) {
				context.takeScreenshot("malady-story-own-back");
			}
			chapter("the other way: " + treatment.id());
		}
		check(askOf("Healer", healer -> !first(healer).care().opened()), "closed");
		context.getInput().pressKey(InputConstants.KEY_Z);
		untilOf("Healer", "gets up", 40, healer -> !Trauma.onBack(healer) && !Agility.crawls(healer));
		server.runCommand("malady body reset Healer");
		chapter("gets up at once");
	}

	private void deathOnTheTable() {
		server.runOnServer(s -> {
			Injury liver = Treatment.OPEN.apply(Injury.fresh(InjuryType.HURT_LIVER, BodyPart.TORSO, 80), 0.8f);
			Trauma.injure(TwoPlayers.player(s, "Patient"), liver.withCare(liver.care().withFound(true)));
		});
		guest.tell(context, "press crawl");
		untilOf("Patient", "crawls", 40, Agility::crawls);
		begin(Treatment.CLAMP);
		context.waitTicks(20);
		server.runCommand("malady body set Patient blood 20");
		untilOf("Healer", "stops, the patient died", 100, healer -> Treating.active(healer) == null);
		context.waitTicks(20);
		check(context.computeOnClient(client -> client.screen == null) && askOf("Healer", OperationStory::fast), "the screen closes, the patient died");
		guest.tell(context, "respawn");
		untilOf("Patient", "lives again", 100, Player::isAlive);
		check(askOf("Patient", patient -> Trauma.injuries(patient).list().isEmpty() && !Trauma.onBack(patient) && !Agility.crawls(patient)), "a new life, a whole body");
		chapter("died and respawned");
	}
}
