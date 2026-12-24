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
			context.runOnClient(client -> {
				client.options.pauseOnLostFocus = false;
				ServerData data = new ServerData("host", server, ServerData.Type.OTHER);
				ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(server), data, false, null);
			});
			context.waitFor(client -> client.player != null && client.screen == null, 1200);
			context.waitTicks(20);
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
					case "live" -> context.runOnClient(client -> {
						var healer = client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
						var work = Treating.work(healer);
						if (work == null || work.progress() < 0.15f) {
							throw new AssertionError("the hand of the other is not seen: " + work);
						}
					});
					case "quit" -> {
						out.println("ok");
						context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("done")));
						return;
					}
					default -> throw new AssertionError(order[0]);
				}
				out.println("ok");
			}
		}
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

	private static void hand(ClientGameTestContext context, String hand) {
		context.runOnClient(client -> {
			client.options.mainHand().set(hand.equals("left") ? HumanoidArm.LEFT : HumanoidArm.RIGHT);
			client.options.broadcastOptions();
		});
	}

	// The first game

	private record Guest(Process process, BufferedReader in, PrintWriter out) {
		void tell(ClientGameTestContext context, String order) {
			out.println(order);
			hear(context, "ok");
		}

		void hear(ClientGameTestContext context, String answer) {
			try {
				for (int i = 0; i < 2400; i++) {
					if (in.ready()) {
						if (!answer.equals(in.readLine())) {
							throw new AssertionError("the second game says something else");
						}
						return;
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
				together(context, server, guest);
				work(context, server, guest);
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
		server.runCommand("gamemode survival @a");
		server.runCommand("time set noon");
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
		server.runCommand("malady body reset @a");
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
