package dev.malady.test;

import dev.malady.client.TreatingClient;
import dev.malady.client.screen.BodyScreen;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import dev.malady.wear.WearSlots;
import dev.malady.wear.Wearing;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * Two real players in two games: {@code ./gradlew runTwoPlayers}, pictures in build/run/twoPlayers/screenshots and guest/screenshots.
 * The first game, Healer, has the server in it and starts the second one, Patient, which does what it is told through a socket.
 */
final class TwoPlayers {
	private static final String TALK = "MALADY_GUEST";
	private static final int Y = -60;

	private TwoPlayers() {
	}

	static void run(ClientGameTestContext context) {
		String guest = System.getenv(TALK);
		try {
			if (guest != null) {
				String[] ports = guest.split(",");
				guest(context, Integer.parseInt(ports[0]), ports[1]);
			} else {
				host(context);
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	// The second game

	private static void guest(ClientGameTestContext context, int talk, String server) throws IOException {
		try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), talk)) {
			BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
			PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
			in.readLine(); // the server is there
			join(context, server);
			out.println("ready");
			while (true) {
				if (!in.ready()) { // the game goes on meanwhile
					context.waitTick();
					continue;
				}
				String[] order = in.readLine().split(" ");
				switch (order[0]) {
					case "picture" -> context.takeScreenshot(order[1]);
					case "camera" -> camera(context, order);
					case "hand" -> hand(context, order[1]);
					case "watch" -> watch(context, order[1]);
					case "door" -> seesDoor(context, order[1], order[2].equals("barges"), order[3].equals("right"), Integer.parseInt(order[4]));
					case "run" -> run(context, Integer.parseInt(order[1]));
					case "open" -> doorsAre(context, order[1], true);
					case "closed" -> doorsAre(context, order[1], false);
					case "hangs" -> context.waitFor(client -> client.level.players().stream().anyMatch(each -> {
						var pose = each == client.player ? null : dev.malady.client.agility.Hanging.of(each, 1);
						return pose != null && (order[1].equals("leaps") ? pose.leap() >= 1 : pose.weight() == 1);
					}), 100);
					case "slides" -> context.waitFor(client -> client.level.players().stream().anyMatch(each -> {
						var pose = each == client.player ? null : dev.malady.client.agility.Running.of(each, 1);
						return pose != null && pose.slide() > 0.5f;
					}), 60);
					case "crawls" -> context.waitFor(client -> client.level.players().stream().anyMatch(each -> each != client.player && dev.malady.client.agility.AgilityClient.crawl(each, 1) != null), 100);
					case "live" -> context.runOnClient(client -> {
						var healer = client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
						var work = Treating.work(healer);
						if (work == null || work.progress() < 0.15f) {
							throw new AssertionError("the hand of the other is not seen: " + work);
						}
					});
					case "see" -> {
						String seen = context.computeOnClient(client -> OperationStory.seen(client.level));
						out.println(seen);
					}
					case "press" -> {
						context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z);
						context.waitTicks(2);
					}
					case "use" -> {
						context.runOnClient(client -> client.player.getInventory().setSelectedSlot(Integer.parseInt(order[1])));
						context.waitTicks(5);
						context.getInput().holdKeyFor(options -> options.keyUse, Integer.parseInt(order[2]));
						context.waitTicks(5);
					}
					case "treat" -> {
						Treatment treatment = Treatment.valueOf(order[2]);
						context.runOnClient(client -> TreatingClient.treat(other(client), Integer.parseInt(order[1]), treatment, false));
						context.waitFor(client -> Treating.active(client.player) != null, 60);
						MaladyPictures.play(context, "story-guest-" + treatment.id(), picture -> { });
						context.waitFor(client -> Treating.active(client.player) == null, 60);
						context.waitTicks(20);
						context.setScreen(() -> null);
					}
					case "rejoin" -> {
						context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("back soon")));
						context.setScreen(TitleScreen::new);
						context.waitTicks(40);
						join(context, server);
					}
					case "respawn" -> {
						context.waitFor(client -> client.screen instanceof net.minecraft.client.gui.screens.DeathScreen, 100);
						context.runOnClient(client -> {
							client.player.respawn();
							client.setScreen(null);
						});
						context.waitFor(client -> client.player != null && client.player.isAlive(), 100);
						context.waitTicks(10);
					}
					case "quit" -> {
						out.println("ok");
						context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("done")));
						context.setScreen(TitleScreen::new);
						return;
					}
					default -> throw new AssertionError(order[0]);
				}
				out.println("ok");
			}
		}
	}

	private static void join(ClientGameTestContext context, String server) {
		context.runOnClient(client -> {
			client.options.pauseOnLostFocus = false;
			ServerData data = new ServerData("host", server, ServerData.Type.OTHER);
			ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(server), data, false, null);
		});
		context.waitFor(client -> client.player != null && client.screen == null, 1200);
		context.waitTicks(20);
	}

	private static void camera(ClientGameTestContext context, String[] order) {
		double[] at = order.length < 6 ? null : new double[5];
		for (int i = 0; at != null && i < 5; i++) {
			at[i] = Double.parseDouble(order[i + 1]);
		}
		context.runOnClient(client -> {
			MaladyPictures.camera = at;
			client.options.hideGui = at != null;
		});
	}

	/** Pictures of the other one going over something, as soon as it is seen. */
	private static void watch(ClientGameTestContext context, String name) {
		for (int i = 0; i < 5; i++) {
			float from = 2 + 3.5f * i;
			context.waitFor(client -> {
				var other = client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
				var over = dev.malady.client.agility.AgilityClient.over(other, 1);
				return over != null && over.ticks() >= Math.min(from, over.move().ticks());
			}, 200);
			context.takeScreenshot("malady-" + name + "-seen-" + i);
		}
	}

	private static void hand(ClientGameTestContext context, String hand) {
		context.runOnClient(client -> {
			client.options.mainHand().set(hand.equals("left") ? HumanoidArm.LEFT : HumanoidArm.RIGHT);
			client.options.broadcastOptions();
		});
	}

	// The first game

	record Guest(Process process, BufferedReader in, PrintWriter out) {
		void tell(ClientGameTestContext context, String order) {
			out.println(order);
			hear(context, "ok");
		}

		void hear(ClientGameTestContext context, String answer) {
			String heard = line(context);
			if (!answer.equals(heard)) {
				throw new AssertionError("the second game says " + heard);
			}
		}

		/** An order that is answered with something. */
		String ask(ClientGameTestContext context, String order) {
			out.println(order);
			String answer = line(context);
			hear(context, "ok");
			return answer;
		}

		private String line(ClientGameTestContext context) {
			try {
				for (int i = 0; i < 2400; i++) {
					if (in.ready()) {
						return in.readLine();
					}
					if (!process.isAlive()) {
						break;
					}
					context.waitTick(); // our server goes on
				}
			} catch (IOException e) {
				throw new AssertionError(e);
			}
			throw new AssertionError("the second game does not answer, see guest.log; alive: " + process.isAlive());
		}
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			return socket.getLocalPort();
		}
	}

	/** This same game once more, with another name and folder. */
	private static Process secondGame(int talk, int port) throws IOException {
		var info = ProcessHandle.current().info();
		List<String> command = new ArrayList<>();
		command.add(info.command().orElseThrow());
		command.addAll(List.of(info.arguments().orElseThrow()));
		command.replaceAll(argument -> argument.equals("Healer") ? "Patient" : argument);
		Path folder = Path.of("guest");
		Files.createDirectories(folder);
		ProcessBuilder builder = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true).redirectOutput(new File("guest.log"));
		builder.environment().put(TALK, talk + ",127.0.0.1:" + port);
		return builder.start();
	}

	private static void host(ClientGameTestContext context) throws IOException {
		int port = freePort();
		Properties properties = new Properties();
		properties.setProperty("server-ip", "127.0.0.1"); // nobody else can join
		properties.setProperty("server-port", String.valueOf(port));
		properties.setProperty("max-players", "2");
		Process process = null;
		try (ServerSocket talk = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			talk.setSoTimeout(90_000);
			process = secondGame(talk.getLocalPort(), port); // starts while the server does
			context.runOnClient(client -> client.options.pauseOnLostFocus = false);
			try (var server = context.worldBuilder().createServer(properties); var connection = server.connect(); Socket socket = talk.accept()) {
				Guest guest = new Guest(process, new BufferedReader(new InputStreamReader(socket.getInputStream())), new PrintWriter(socket.getOutputStream(), true));
				guest.out.println("join");
				guest.hear(context, "ready");
				connection.getClientWorld().waitForChunksRender();
				server.runCommand("gamemode survival @a");
				server.runCommand("time set noon");
				String parts = System.getenv("MALADY_PARTS"); // while working on them
				List<String> wanted = parts == null ? List.of("together", "pulse", "surgery", "story", "work", "moves", "doors") : List.of(parts.split(","));
				if (wanted.contains("together")) {
					together(context, server, guest);
				}
				if (wanted.contains("pulse")) {
					pulse(context, server, guest);
				}
				if (wanted.contains("surgery")) {
					surgery(context, server, guest);
				}
				if (wanted.contains("story")) {
					OperationStory.tell(context, server, guest);
				}
				if (wanted.contains("work")) {
					work(context, server, guest);
				}
				if (wanted.contains("moves")) {
					moves(context, server, guest);
				}
				if (wanted.contains("doors")) {
					doors(context, server, guest);
				}
				guest.tell(context, "quit");
			}
		} finally {
			if (process != null) {
				try {
					if (!process.waitFor(15, TimeUnit.SECONDS)) {
						process.destroy();
					}
				} catch (InterruptedException e) {
					process.destroy();
				}
			}
		}
	}

	static ServerPlayer player(MinecraftServer server, String name) {
		return server.getPlayerList().getPlayerByName(name);
	}

	/** A way to treat someone: where they stand, who looks where. */
	private record Scene(String name, InjuryType type, BodyPart part, Treatment treatment, double distance, float patientYaw, boolean leftHanded, boolean lies) {
	}

	private static final Scene[] SCENES = {
			new Scene("left-arm", InjuryType.LACERATION, BodyPart.LEFT_ARM, Treatment.STITCH, 1.8, 180, false, false),
			new Scene("right-arm", InjuryType.LACERATION, BodyPart.RIGHT_ARM, Treatment.BANDAGE, 1.8, 180, false, false),
			new Scene("head", InjuryType.LACERATION, BodyPart.HEAD, Treatment.BANDAGE, 1.8, 180, false, false),
			new Scene("torso-lefty", InjuryType.DEEP_WOUND, BodyPart.TORSO, Treatment.STITCH, 1.8, 180, true, false),
			new Scene("leg", InjuryType.BROKEN_BONE, BodyPart.LEFT_LEG, Treatment.SPLINT, 1.8, 180, false, false),
			new Scene("behind", InjuryType.LACERATION, BodyPart.LEFT_ARM, Treatment.BANDAGE, 1.8, 0, false, false),
			new Scene("beside", InjuryType.LACERATION, BodyPart.RIGHT_ARM, Treatment.STITCH, 2.6, 90, true, false),
			new Scene("lying", InjuryType.DEEP_WOUND, BodyPart.TORSO, Treatment.STITCH, 1.6, 90, false, true),
	};

	/** All kinds of wounds, fresh and treated, on the patient. */
	private static void wounds(ClientGameTestContext context, TestServerContext server, Guest guest) {
		server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 5");
		server.runCommand("tp Patient 0.5 " + Y + " 2.4 180 0");
		InjuryType[] types = {InjuryType.SCRATCH, InjuryType.DEEP_WOUND, InjuryType.LACERATION, InjuryType.BITE, InjuryType.BURN, InjuryType.BROKEN_BONE};
		for (int treated = 0; treated < 2; treated++) {
			boolean done = treated == 1;
			server.runCommand("malady body reset Patient");
			server.runOnServer(s -> {
				ServerPlayer patient = player(s, "Patient");
				for (int i = 0; i < types.length; i++) {
					Injury injury = Injury.fresh(types[i], BodyPart.values()[i], 60);
					if (!done) {
						injury = types[i] == InjuryType.DEEP_WOUND ? injury.lodged() : injury;
					} else {
						for (Treatment treatment : new Treatment[] {Treatment.DISINFECT, Treatment.STITCH, Treatment.SALVE, Treatment.SPLINT}) {
							injury = treatment.applies(injury) ? treatment.apply(injury) : injury;
						}
					}
					Trauma.injure(patient, injury);
				}
			});
			context.waitTicks(12);
			context.runOnClient(client -> client.options.hideGui = true);
			context.takeScreenshot("malady-wounds-" + treated);
			guest.tell(context, "camera 0.1 " + (Y + 1.3) + " 0.9 -15 12");
			guest.tell(context, "picture malady-wounds-" + treated + "-near");
			guest.tell(context, "camera");
			context.runOnClient(client -> client.options.hideGui = false);
		}
	}

	/** The healer wears a mask and puts a watch on the unconscious patient; both see it. */
	private static void clothes(ClientGameTestContext context, TestServerContext server, Guest guest) {
		server.runCommand("malady body reset Patient");
		server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 45");
		server.runCommand("tp Patient 0.5 " + Y + " 2.1 90 0");
		server.runCommand("item replace entity Healer hotbar.7 with malady:surgical_mask");
		server.runCommand("item replace entity Healer hotbar.8 with malady:smart_watch 1");
		server.runCommand("malady body set Patient vitality 3");
		server.runCommand("damage Patient 4 minecraft:generic");
		context.waitFor(client -> client.level.players().stream().anyMatch(Trauma::collapsed));
		context.waitTicks(20);
		for (int slot = 7; slot < 9; slot++) {
			int now = slot;
			if (slot == 7) {
				server.runCommand("tp Healer 0.5 " + Y + " 0.5 180 0"); // looks at nobody
			} else {
				server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 45");
			}
			context.runOnClient(client -> client.player.getInventory().setSelectedSlot(now));
			context.waitTicks(10);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
		}
		context.runOnClient(client -> { // the attachments of both are known here
			var patient = client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
			if (!Wearing.wears(client.player, Wearing.COVERS_BREATH) || !Wearing.wears(patient, Wearing.MEASURES_VITALS) || Wearing.wears(client.player, Wearing.MEASURES_VITALS)) {
				throw new AssertionError("healer " + Wearing.all(client.player) + ", patient " + Wearing.all(patient));
			}
		});
		context.takeScreenshot("malady-clothes-patient");
		server.runCommand("malady body reset Patient");
		server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 5");
		server.runCommand("tp Patient 0.5 " + Y + " 2.4 180 0");
		context.waitTicks(30);
		context.takeScreenshot("malady-clothes-watch");
		guest.tell(context, "picture malady-clothes-mask");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
		server.runOnServer(s -> s.getPlayerList().getPlayers().forEach(player -> WearSlots.REGISTRY.forEach(slot -> Wearing.set(player, slot, ItemStack.EMPTY))));
	}

	/** Treating oneself, seen by the other from the front. */
	private static final Scene[] ALONE = {
			new Scene("own-left-arm", InjuryType.LACERATION, BodyPart.LEFT_ARM, Treatment.STITCH, 0, 0, false, false),
			new Scene("own-right-arm", InjuryType.LACERATION, BodyPart.RIGHT_ARM, Treatment.STITCH, 0, 0, false, false),
			new Scene("own-head-lefty", InjuryType.LACERATION, BodyPart.HEAD, Treatment.BANDAGE, 0, 0, true, false),
			new Scene("own-torso-lefty", InjuryType.DEEP_WOUND, BodyPart.TORSO, Treatment.STITCH, 0, 0, true, false),
			new Scene("own-leg", InjuryType.BROKEN_BONE, BodyPart.RIGHT_LEG, Treatment.SPLINT, 0, 0, false, false),
			new Scene("own-leg-lefty", InjuryType.LACERATION, BodyPart.LEFT_LEG, Treatment.BANDAGE, 0, 0, true, false),
	};

	private static void together(ClientGameTestContext context, TestServerContext server, Guest guest) {
		server.runCommand("give Healer malady:suture_kit 30");
		server.runCommand("give Healer malady:bandage 30");
		server.runCommand("give Healer malady:splint 30");
		guest.tell(context, "camera");
		wounds(context, server, guest);
		clothes(context, server, guest);
		String only = System.getenv("MALADY_ONLY"); // scenes, while working on them
		for (Scene scene : SCENES) {
			if (only != null && !List.of(only.split(",")).contains(scene.name)) {
				continue;
			}
			start(context, server, scene, true);
			context.waitTicks(26);
			checkDistance(context, scene);
			pictures(context, guest, scene.name, 0.5 + scene.distance * 0.6);
			server.runCommand("tp Healer 0.5 " + Y + " -8"); // walks away
			context.waitFor(client -> Treating.active(client.player) == null, 20);
			start(context, server, scene, false);
			finish(context, server, scene, "Patient", guest);
		}
		for (Scene scene : ALONE) {
			if (only != null && !List.of(only.split(",")).contains(scene.name)) {
				continue;
			}
			start(context, server, scene, true);
			context.waitTicks(26);
			context.takeScreenshot("malady-" + scene.name + "-own");
			guest.tell(context, "camera 0.5 " + (Y + 1.6) + " 3.4 180 14");
			guest.tell(context, "picture malady-" + scene.name + "-seen");
			guest.tell(context, "camera -2.4 " + (Y + 1.5) + " 0.9 -90 12");
			guest.tell(context, "picture malady-" + scene.name + "-side");
			guest.tell(context, "camera 0.5 " + (Y + 3.6) + " 0.8 0 90");
			guest.tell(context, "picture malady-" + scene.name + "-top");
			guest.tell(context, "camera");
			server.runCommand("tp Healer 0.5 " + Y + " -8");
			context.waitFor(client -> Treating.active(client.player) == null, 20);
			start(context, server, scene, false);
			finish(context, server, scene, "Healer", guest);
		}
	}

	/** One of them fells a tree, with either hand, and drills a fire; the other one watches. */
	private static void work(ClientGameTestContext context, TestServerContext server, Guest guest) {
		server.runCommand("malady body reset Healer");
		server.runCommand("malady body reset Patient");
		server.runCommand("tp Patient 0.5 " + Y + " 7 180 5");
		for (String side : new String[] {"right", "left"}) {
			hand(context, side);
			server.runCommand("fill 0 " + Y + " 3 0 " + (Y + 6) + " 3 minecraft:oak_log");
			server.runCommand("fill -1 " + (Y + 5) + " 2 1 " + (Y + 7) + " 4 minecraft:oak_leaves[distance=1] keep");
			server.runCommand("tp Healer 0.5 " + Y + " 0.7 0 10");
			server.runCommand("item replace entity Healer weapon.mainhand with minecraft:wooden_axe");
			context.waitTicks(20);
			context.getInput().holdKey(options -> options.keyAttack);
			context.waitFor(client -> dev.malady.hearth.Work.of(client.player) != null, 40);
			guest.tell(context, "camera -2.6 " + (Y + 1.6) + " 1.2 -95 8");
			for (int i = 0; i < 4; i++) {
				context.takeScreenshot("malady-chops-" + side + i + "-own");
				guest.tell(context, "picture malady-chops-" + side + i + "-side");
				context.waitTicks(3);
			}
			context.getInput().releaseKey(options -> options.keyAttack);
			context.waitTicks(25);
			server.runCommand("fill -1 " + Y + " 2 1 " + (Y + 7) + " 4 minecraft:air");
		}
		hand(context, "right");
		String piece = "{wood:\"minecraft:oak_log\"}";
		server.runCommand("setblock 0 " + Y + " 2 malady:campfire{wood:[" + piece + "," + piece + "," + piece + "," + piece + "]}");
		server.runCommand("item replace entity Healer weapon.mainhand with minecraft:stick");
		server.runCommand("tp Healer 0.5 " + Y + " 0.7 0 45");
		context.waitTicks(15);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> dev.malady.hearth.Work.of(client.player) != null, 40);
		context.waitTicks(10);
		guest.tell(context, "picture malady-drills-side");
		guest.tell(context, "camera");
		server.runCommand("setblock 0 " + Y + " 2 minecraft:air");
	}

	/** One climbs a wall and crawls, the other one sees it. */
	private static void moves(ClientGameTestContext context, TestServerContext server, Guest guest) {
		var input = context.getInput();
		System.out.println("STAMINA before the moves: " + context.computeOnClient(client -> dev.malady.body.Bodies.get(client.player).get(dev.malady.body.BodyStat.STAMINA)));
		server.runCommand("malady body reset Healer");
		server.runCommand("malady body reset Patient");
		server.runCommand("clear Healer");
		server.runCommand("tp Patient -4 " + Y + " 2 -90 5");
		server.runCommand("fill 0 " + Y + " 3 3 " + (Y + 1) + " 5 minecraft:stone_bricks");
		server.runCommand("tp Healer 0.5 " + Y + " 2.4 0 0");
		context.waitTicks(20);
		guest.tell(context, "camera -2.6 " + (Y + 1.7) + " 2.0 -75 0");
		guest.out.println("watch climb");
		context.waitTicks(5);
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keyJump);
		guest.hear(context, "ok");
		input.releaseKey(options -> options.keyJump);
		input.releaseKey(options -> options.keyUp);
		server.runCommand("fill 0 " + Y + " 3 3 " + (Y + 1) + " 5 minecraft:air");
		server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 10");
		context.waitTicks(15);
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z);
		input.holdKey(options -> options.keyUp);
		guest.tell(context, "crawls");
		context.waitTicks(15);
		guest.tell(context, "camera -1.4 " + (Y + 1.1) + " 1.6 -80 24");
		for (int i = 0; i < 3; i++) {
			guest.tell(context, "picture malady-crawl-seen-" + i);
			context.waitTicks(3);
		}
		input.releaseKey(options -> options.keyUp);
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z);
		// Slides past the other one
		System.out.println("STAMINA before the slide: " + context.computeOnClient(client -> dev.malady.body.Bodies.get(client.player).get(dev.malady.body.BodyStat.STAMINA)));
		server.runCommand("tp Healer 0.5 " + Y + " -9 0 5");
		context.waitTicks(15);
		guest.tell(context, "camera -3.4 " + (Y + 1.4) + " 1.5 -90 12");
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keySprint);
		context.waitFor(client -> client.player.getZ() > -1.5, 100);
		input.holdKeyFor(options -> options.keyShift, 2);
		context.waitFor(client -> dev.malady.agility.Agility.sliding(client.player) != null, 10);
		if (!context.computeOnClient(client -> dev.malady.agility.Agility.sliding(client.player).fast())) {
			throw new AssertionError("slides out of a sprint");
		}
		guest.tell(context, "slides");
		for (int i = 0; i < 3; i++) {
			guest.tell(context, "picture malady-slide-seen-" + i);
			context.waitTicks(2);
		}
		input.releaseKey(options -> options.keySprint);
		input.releaseKey(options -> options.keyUp);
		context.waitTicks(30);
		// Hangs for longer than a server lets anyone float
		server.runCommand("fill -1 " + Y + " 3 3 " + (Y + 2) + " 5 minecraft:stone_bricks");
		server.runCommand("tp Healer 0.5 " + Y + " 2.0 0 0");
		context.waitTicks(15);
		guest.tell(context, "camera -2.8 " + (Y + 2) + " 0.6 -58 0");
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keyJump);
		input.holdKey(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN);
		guest.tell(context, "hangs on");
		input.releaseKey(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN);
		input.releaseKey(options -> options.keyUp);
		input.releaseKey(options -> options.keyJump);
		guest.tell(context, "picture malady-hang-seen-0");
		input.holdKey(options -> options.keyLeft);
		for (int i = 1; i < 4; i++) {
			context.waitTicks(3);
			guest.tell(context, "picture malady-hang-seen-" + i);
		}
		context.waitTicks(100);
		input.releaseKey(options -> options.keyLeft);
		guest.tell(context, "hangs on");
		input.holdKey(options -> options.keyJump);
		guest.tell(context, "hangs leaps");
		for (int i = 4; i < 7; i++) {
			guest.tell(context, "picture malady-hang-seen-" + i);
		}
		input.releaseKey(options -> options.keyJump);
		context.waitTicks(20);
		server.runCommand("fill -1 " + Y + " 3 3 " + (Y + 2) + " 5 minecraft:air");
		guest.tell(context, "camera");
	}

	// ------------------------------------------------------------------ doors

	private static final int DOOR = 8;

	private static boolean isOpen(net.minecraft.world.level.Level level, int x) {
		return level.getBlockState(new net.minecraft.core.BlockPos(x, Y, DOOR)).getValue(net.minecraft.world.level.block.DoorBlock.OPEN)
				&& level.getBlockState(new net.minecraft.core.BlockPos(x, Y + 1, DOOR)).getValue(net.minecraft.world.level.block.DoorBlock.OPEN);
	}

	/** From someone to the closed leaf, along the way. */
	private static double gap(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, net.minecraft.world.entity.player.Player player) {
		var leaf = level.getBlockState(pos).setValue(net.minecraft.world.level.block.DoorBlock.OPEN, false).getShape(level, pos).bounds().move(pos);
		return Math.max(0, leaf.minZ - player.getBoundingBox().maxZ);
	}

	private static void doorsAre(ClientGameTestContext context, String places, boolean open) {
		context.runOnClient(client -> {
			for (String x : places.split(",")) {
				if (isOpen(client.level, Integer.parseInt(x)) != open || dev.malady.client.agility.DoorSwings.hides(new net.minecraft.core.BlockPos(Integer.parseInt(x), Y, DOOR))) {
					throw new AssertionError("the door at " + x + " is not at rest and " + (open ? "open" : "closed"));
				}
			}
		});
	}

	/** Runs straight ahead for so many ticks. */
	private static void run(ClientGameTestContext context, int ticks) {
		context.getInput().holdKey(options -> options.keyUp);
		context.getInput().holdKey(options -> options.keySprint);
		context.waitTicks(ticks);
		context.getInput().releaseKey(options -> options.keySprint);
		context.getInput().releaseKey(options -> options.keyUp);
	}

	/** Watches the other one at a door: the arm, the leaf on its hinge, and that both are over in the end. */
	private static void seesDoor(ClientGameTestContext context, String name, boolean barges, boolean right, int x) {
		var pos = new net.minecraft.core.BlockPos(x, Y, DOOR);
		context.waitFor(client -> {
			var touch = dev.malady.agility.Doors.of(other(client));
			return touch != null && touch.barges() == barges && client.level.getGameTime() - touch.since() < 8;
		}, 200);
		int[] pictures = {1, 3, 5, 7, 10};
		int next = 0;
		float most = 0;
		long first = -1;
		long last = -1;
		double moved = -1; // how far away the other one is when the leaf begins to move
		StringBuilder seen = new StringBuilder();
		for (int i = 0; i < 24; i++) {
			record Now(long age, double z, float weight, boolean barges, boolean right, boolean swings, boolean open, float opened, double gap) {
			}
			Now now = context.computeOnClient(client -> {
				var player = other(client);
				var touch = dev.malady.agility.Doors.of(player);
				var pose = dev.malady.client.agility.DoorHands.of(player, 1);
				return new Now(touch == null ? -1 : client.level.getGameTime() - touch.since(), player.getZ(), pose == null ? 0 : pose.weight(), pose != null && pose.barges(), pose != null && pose.right(),
						dev.malady.client.agility.DoorSwings.hides(pos), isOpen(client.level, x),
						dev.malady.client.agility.DoorSwings.opened(pos), gap(client.level, pos, player));
			});
			if (barges && now.swings && now.opened > 0.05f && moved < 0) {
				moved = now.gap;
			}
			if (barges && now.age >= 0 && now.gap == 0 && now.opened >= 0 && now.opened < 0.3f) {
				throw new AssertionError(name + ": goes through a closed door: " + now + seen);
			}
			seen.append(String.format(java.util.Locale.ROOT, " [%d z%.2f gap%.2f arm%.2f door%.2f%s%s]", now.age, now.z, now.gap, now.weight, now.opened, now.swings ? " swings" : "", now.open ? " open" : ""));
			if (now.weight > 0 && (now.barges != barges || now.right != right)) {
				throw new AssertionError(name + ": the wrong arm or way: " + now);
			}
			most = Math.max(most, now.weight);
			if (now.swings) {
				first = first < 0 ? now.age : first;
				last = now.age;
			}
			if (next < pictures.length && now.age >= pictures[next]) {
				context.takeScreenshot("malady-door-" + name + "-seen-" + next++);
			} else {
				context.waitTick();
			}
		}
		System.out.println("DOOR " + name + " most " + most + " swings " + first + " to " + last + ":" + seen);
		if (most < 0.7f || first < 0) {
			throw new AssertionError(name + ": arm " + most + ", first seen swinging " + first + ":" + seen);
		}
		if (barges && (moved < 0 || moved > 0.5)) { // the arm is so far ahead
			throw new AssertionError(name + ": the door moves by itself, from " + moved + ":" + seen);
		}
		context.runOnClient(client -> {
			if (dev.malady.agility.Doors.of(other(client)) != null || dev.malady.client.agility.DoorSwings.hides(pos)) {
				throw new AssertionError(name + ": does not end");
			}
		});
	}

	private static void newDoor(TestServerContext server, String facing, String hinge) {
		server.runCommand("malady body reset Healer");
		server.runCommand("malady body reset Patient");
		server.runCommand("fill 0 " + Y + " 8 1 " + (Y + 1) + " 8 minecraft:air strict");
		server.runCommand("setblock 1 " + Y + " 8 minecraft:stone_bricks");
		server.runCommand("setblock 1 " + (Y + 1) + " 8 minecraft:stone_bricks");
		MaladyPictures.door(server, 0, facing, hinge);
	}

	private static void serverHas(TestServerContext server, String what, int... places) {
		server.runOnServer(s -> {
			for (int x : places) {
				if (!isOpen(s.overworld(), x)) {
					throw new AssertionError(what + ": closed on the server at " + x);
				}
			}
			for (ServerPlayer player : s.getPlayerList().getPlayers()) { // a bruise is by chance
				System.out.println("DOOR " + what + " " + player.getScoreboardName() + " at " + player.position() + " " + Trauma.injuries(player).list());
			}
		});
	}

	/** Each of them opens doors and runs through them while the other one watches, and then both at once. */
	private static void doors(ClientGameTestContext context, TestServerContext server, Guest guest) {
		var input = context.getInput();
		hand(context, "right");
		server.runCommand("clear @a");
		server.runCommand("fill -4 " + Y + " 8 5 " + (Y + 2) + " 8 minecraft:stone_bricks");
		String side = "camera -1.4 " + (Y + 1.5) + " 10.3 -139 6";
		String front = "camera 1.0 " + (Y + 1.4) + " 11.0 168 4";
		String behind = "camera -1.7 " + (Y + 1.7) + " 5.4 -48 10";
		// By hand
		newDoor(server, "south", "left");
		server.runCommand("tp Patient -3 " + Y + " 13 180 5");
		guest.tell(context, behind);
		for (String how : new String[] {"open", "close"}) {
			server.runCommand("tp Healer 0.5 " + Y + " 6.9 " + (how.equals("open") ? "0 15" : "-17 15"));
			context.waitTicks(15);
			guest.out.println("door " + how + " hand right 0");
			input.pressKey(options -> options.keyUse);
			guest.hear(context, "ok");
			guest.tell(context, (how.equals("open") ? "open" : "closed") + " 0");
			doorsAre(context, "0", how.equals("open"));
		}
		// At a run: name, facing, hinge, camera, what is held
		String[][] runs = {{"barge", "south", "left", side, ""}, {"barge-front", "south", "right", front, ""}, {"barge-pull", "north", "left", side, ""}, {"barge-held", "south", "left", front, "minecraft:stone_axe"}};
		for (String[] run : runs) {
			newDoor(server, run[1], run[2]);
			server.runCommand("item replace entity Healer weapon.mainhand with " + (run[4].isEmpty() ? "minecraft:air" : run[4]));
			server.runCommand("tp Healer 0.5 " + Y + " 1.5 0 5");
			context.waitTicks(15);
			guest.tell(context, run[3]);
			guest.out.println("door " + run[0] + " barges " + (run[4].isEmpty() ? "right" : "left") + " 0");
			run(context, 45);
			guest.hear(context, "ok");
			guest.tell(context, "open 0");
			doorsAre(context, "0", true);
			serverHas(server, run[0], 0);
			context.runOnClient(client -> {
				if (client.player.getZ() < 9) {
					throw new AssertionError(run[0] + ": stopped at " + client.player.position());
				}
			});
		}
		server.runCommand("clear Healer");
		// Two leaves
		newDoor(server, "south", "right");
		server.runCommand("fill 1 " + Y + " 8 1 " + (Y + 1) + " 8 minecraft:air strict");
		MaladyPictures.door(server, 1, "south", "left");
		server.runCommand("tp Healer 1.0 " + Y + " 1.5 0 5");
		context.waitTicks(15);
		guest.tell(context, "camera 1.0 " + (Y + 1.5) + " 11.6 180 4");
		guest.out.println("door double barges right 0");
		run(context, 45);
		guest.hear(context, "ok");
		guest.tell(context, "open 0,1");
		doorsAre(context, "0,1", true);
		serverHas(server, "double", 0, 1);
		// The other way round: the one with the server watches the one who joined
		newDoor(server, "south", "left");
		guest.tell(context, "camera");
		server.runCommand("tp Healer -3 " + Y + " 13 180 5");
		server.runCommand("tp Patient 0.5 " + Y + " 1.5 0 5");
		context.waitTicks(15);
		camera(context, side.split(" "));
		guest.out.println("run 45");
		seesDoor(context, "barge-guest", true, true, 0);
		guest.hear(context, "ok");
		camera(context, new String[] {"camera"});
		guest.tell(context, "open 0");
		doorsAre(context, "0", true);
		serverHas(server, "barge-guest", 0);
		// Both at the same door, from both sides
		for (int i = 0; i < 3; i++) {
			newDoor(server, "south", "left");
			server.runCommand("tp Healer 0.5 " + Y + " 1.5 0 5");
			server.runCommand("tp Patient 0.5 " + Y + " " + (14.7 + (i - 1) * 0.6) + " 180 5");
			context.waitTicks(20);
			guest.out.println("run 35");
			run(context, 35);
			guest.hear(context, "ok");
			context.waitTicks(25);
			guest.tell(context, "open 0");
			doorsAre(context, "0", true);
			serverHas(server, "both-" + i, 0);
		}
		server.runCommand("fill -4 " + Y + " 8 5 " + (Y + 2) + " 8 minecraft:air");
	}

	private static void pictures(ClientGameTestContext context, Guest guest, String name, double middle) {
		context.takeScreenshot("malady-" + name + "-own");
		guest.tell(context, "picture malady-" + name + "-seen");
		guest.tell(context, "camera -2.4 " + (Y + 1.5) + " " + middle + " -90 12");
		guest.tell(context, "picture malady-" + name + "-side");
		guest.tell(context, "camera 0.5 " + (Y + 3.6) + " " + middle + " 0 90");
		guest.tell(context, "picture malady-" + name + "-top");
		guest.tell(context, "camera");
	}

	/** Wounds one of them, and lets the healer begin. */
	private static void start(ClientGameTestContext context, TestServerContext server, Scene scene, boolean quick) {
		boolean alone = scene.distance == 0;
		server.runCommand("malady body reset Healer");
		server.runCommand("malady body reset Patient");
		hand(context, scene.leftHanded ? "left" : "right");
		// The healer at 0 looks to +z, where the patient is
		server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 " + (scene.lies ? 45 : 5));
		server.runCommand("tp Patient 0.5 " + Y + " " + (alone ? 6 : 0.5 + scene.distance) + " " + scene.patientYaw + " 0");
		server.runOnServer(s -> Trauma.injure(player(s, alone ? "Healer" : "Patient"), Injury.fresh(scene.type, scene.part, 60)));
		server.runCommand("malady body set Healer pain_relief 100");
		if (scene.lies) {
			server.runCommand("malady body set Patient vitality 3");
			server.runCommand("damage Patient 4 minecraft:generic");
			context.waitFor(client -> client.level.players().stream().anyMatch(Trauma::collapsed));
			context.waitTicks(20);
		}
		context.waitTicks(15);
		context.runOnClient(client -> {
			var patient = alone ? client.player : client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
			var list = Trauma.injuries(patient).list();
			for (int i = 0; i < list.size(); i++) {
				if (list.get(i).part() == scene.part && scene.treatment.applies(list.get(i))) {
					TreatingClient.treat(patient, i, scene.treatment, quick);
					return;
				}
			}
			throw new AssertionError("no wound: " + list);
		});
	}

	/** Does it by hand, and looks whether the server has it. */
	private static void finish(ClientGameTestContext context, TestServerContext server, Scene scene, String patient, Guest guest) {
		MaladyPictures.play(context, scene.name, picture -> { // the other player sees it at the same time
			guest.tell(context, "live");
			guest.tell(context, "picture malady-live-" + picture + "-seen");
			double middle = 0.5 + scene.distance * 0.6;
			guest.tell(context, scene.distance == 0 ? "camera 0.1 " + (Y + 1.7) + " 2.6 190 14" : "camera -1.2 " + (Y + 1.7) + " " + (middle - 0.3) + " -80 14");
			guest.tell(context, "picture malady-live-" + picture + "-near");
			guest.tell(context, "camera");
		});
		context.waitFor(client -> Treating.active(client.player) == null && client.screen instanceof BodyScreen);
		context.setScreen(() -> null);
		server.runOnServer(s -> {
			var list = Trauma.injuries(player(s, patient)).list();
			if (list.stream().anyMatch(injury -> injury.part() == scene.part && scene.treatment.applies(injury))) {
				throw new AssertionError(scene.name + ": not treated: " + list);
			}
		});
	}

	/** The healer feels the pulse of the patient, who stands and then lies, by hand and in a hurry. The numbers are the patient's, though only told once a second. */
	private static void pulse(ClientGameTestContext context, TestServerContext server, Guest guest) {
		for (boolean lies : new boolean[] {false, true}) {
			server.runCommand("malady body reset Healer");
			server.runCommand("malady body reset Patient");
			hand(context, "right");
			server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 " + (lies ? 45 : 5));
			server.runCommand("tp Patient 0.5 " + Y + " 1.9 180 0");
			server.runCommand("malady body set Patient blood 72");
			if (lies) {
				server.runCommand("malady body set Patient vitality 3");
				server.runCommand("damage Patient 4 minecraft:generic");
				context.waitFor(client -> client.level.players().stream().anyMatch(Trauma::collapsed));
			}
			context.waitTicks(35);
			for (boolean quick : new boolean[] {true, false}) {
				String name = "pulse-" + (lies ? "lies" : "stands");
				context.runOnClient(client -> {
					var patient = client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
					float blood = dev.malady.body.Bodies.get(patient).get(dev.malady.body.BodyStat.BLOOD);
					if (blood < 65 || blood > 76) {
						throw new AssertionError("the healer does not know the blood of the patient: " + blood);
					}
					TreatingClient.feelPulse(patient, quick);
				});
				if (quick) {
					context.waitTicks(35);
					context.takeScreenshot("malady-" + name + "-hands");
					guest.tell(context, "picture malady-" + name + "-offered");
					guest.tell(context, "camera -1.6 " + (Y + 1.6) + " 1.0 -85 14");
					guest.tell(context, "picture malady-" + name + "-near");
					guest.tell(context, "camera");
				} else {
					MaladyPictures.play(context, name, picture -> guest.tell(context, "live"));
				}
				context.waitFor(client -> Treating.active(client.player) == null && client.screen instanceof BodyScreen);
				context.runOnClient(client -> {
					var patient = client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
					var felt = TreatingClient.felt(patient);
					if (felt == null || felt.beats() < 50 || felt.reads() != dev.malady.treatment.Pulse.Reads.THIN) {
						throw new AssertionError(name + ": " + felt);
					}
				});
				context.setScreen(() -> null);
			}
		}
		server.runCommand("malady body reset Patient");
	}

	/** A whole operation on a patient who is awake, lies down for it and has taken painkillers. */
	private static void surgery(ClientGameTestContext context, TestServerContext server, Guest guest) {
		for (String item : new String[] {"scalpel", "clamp", "suture_kit 24", "clean_water_bottle 4", "surgical_mask"}) {
			server.runCommand("give Healer malady:" + item);
		}
		hand(context, "right");
		String only = System.getenv("MALADY_ONLY");
		for (InjuryType type : List.of(InjuryType.HURT_LIVER, InjuryType.HURT_GUTS, InjuryType.HURT_LUNG, InjuryType.HURT_STOMACH, InjuryType.HURT_KIDNEY, InjuryType.HURT_HEART, InjuryType.TORN_ARTERY)) {
			String organ = type.getSerializedName();
			if (only != null && !List.of(only.split(",")).contains(organ)) {
				continue;
			}
			boolean first = type == InjuryType.HURT_LIVER;
			server.runCommand("malady body reset Healer");
			server.runCommand("malady body reset Patient");
			server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 45");
			server.runCommand("tp Patient 0.5 " + Y + " 2.1 90 0");
			server.runOnServer(s -> {
				ServerPlayer patient = player(s, "Patient");
				Injury injury = Injury.fresh(type, BodyPart.TORSO, 60);
				Trauma.injure(patient, injury.withCare(injury.care().withFound(true)));
				dev.malady.agility.AgilityAccess.crawl(patient, true);
			});
			context.waitTicks(20);
			for (Treatment step : new Treatment[] {Treatment.OPEN, Treatment.CLAMP, Treatment.SEW, Treatment.CLOSE}) {
				server.runCommand("malady body set Patient pain_relief 100");
				server.runCommand("malady body set Patient blood 90");
				context.waitTicks(25);
				boolean applies = context.computeOnClient(client -> step.applies(Trauma.injuries(other(client)).list().getFirst()));
				if (!applies) {
					continue;
				}
				String name = "surgery-" + organ + "-" + step.id();
				if (first) {
					context.setScreen(() -> new BodyScreen(other(net.minecraft.client.Minecraft.getInstance())));
					context.waitTicks(3);
					context.takeScreenshot("malady-" + name + "-body");
					context.runOnClient(client -> TreatingClient.treat(other(client), 0, step, true));
					context.waitTicks(40);
					context.takeScreenshot("malady-" + name + "-hands");
					guest.tell(context, "picture malady-" + name + "-patient");
					guest.tell(context, "camera -1.5 " + (Y + 1.7) + " 1.2 -75 28");
					guest.tell(context, "picture malady-" + name + "-near");
					guest.tell(context, "camera");
					context.runOnClient(client -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.malady.treatment.TreatResultPayload(-1)));
					server.runCommand("tp Healer 0.5 " + Y + " -8");
					context.waitFor(client -> Treating.active(client.player) == null, 40);
					server.runCommand("tp Healer 0.5 " + Y + " 0.5 0 45");
					context.waitTicks(10);
				}
				context.runOnClient(client -> TreatingClient.treat(other(client), 0, step, false));
				MaladyPictures.play(context, name, picture -> guest.tell(context, "live"));
				context.waitFor(client -> Treating.active(client.player) == null && client.screen instanceof BodyScreen);
				context.setScreen(() -> null);
			}
			server.runOnServer(s -> {
				var list = Trauma.injuries(player(s, "Patient")).list();
				if (list.size() != 2 || !list.getFirst().care().closed() || list.getFirst().care().opened()) {
					throw new AssertionError(organ + " is not sewn: " + list);
				}
			});
		}
		server.runCommand("malady body reset Patient");
	}

	private static net.minecraft.world.entity.player.Player other(net.minecraft.client.Minecraft client) {
		return client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
	}

	/** After the steps the healer is where the hands reach the wound. */
	private static void checkDistance(ClientGameTestContext context, Scene scene) {
		context.runOnClient(client -> {
			var pose = TreatingClient.pose(client.player, 1);
			double far = pose.place().subtract(client.player.position()).horizontalDistance();
			double apart = client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow().position().distanceTo(client.player.position());
			if (!scene.lies && apart < 0.85) {
				throw new AssertionError(scene.name + ": only " + apart + " from the patient");
			}
			double wanted = pose.stance().distance(scene.part);
			if (Math.abs(far - wanted) > 0.12) {
				throw new AssertionError(scene.name + ": the wound is " + far + " away, not " + wanted);
			}
		});
	}
}
