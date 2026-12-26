package dev.bellum.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.bellum.client.gun.GunClient;
import dev.bellum.client.gun.GunPose;
import dev.bellum.client.gun.HandlingClient;
import dev.bellum.gun.BellumItems;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.Grip;
import dev.bellum.gun.Handling;
import dev.bellum.gun.Magazine;
import dev.bellum.wound.BulletWounds;
import dev.malady.api.Health;
import dev.malady.body.BodyStat;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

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
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/** Two real games that shoot at each other: {@code ./gradlew runTwoPlayers}, about a minute and a half. The first has the server in it and starts the second one, which does what it is told over a socket. */
final class TwoShooters {
	private static final String TALK = "BELLUM_GUEST";
	private static final int Y = -60;
	private static final double AWAY = 8;
	private static final int WALKING_SHOTS = 8;

	/** Bellum's sounds that this game has played since it was last asked. */
	private static final List<String> HEARD = Collections.synchronizedList(new ArrayList<>());

	private TwoShooters() {
	}

	static void run(ClientGameTestContext context) {
		context.runOnClient(client -> {
			client.options.pauseOnLostFocus = false;
			client.options.enableVsync().set(false); // Wayland gives a hidden window no frames, and the whole game would wait for one
			client.options.framerateLimit().set(60);
			client.getSoundManager().addListener((sound, events, range) -> {
				if (sound.getLocation().getNamespace().equals("bellum")) {
					HEARD.add(sound.getLocation().getPath());
				}
			});
		});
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

	// ------------------------------------------------------------------ both

	private static Player other(Minecraft client) {
		return client.level.players().stream().filter(each -> each != client.player).findFirst().orElseThrow();
	}

	/** What both games and the server have to agree on. */
	private static String seen(Level level) {
		StringBuilder text = new StringBuilder();
		level.players().stream().sorted(Comparator.comparing(player -> player.getGameProfile().name())).forEach(player -> {
			text.append(player.getGameProfile().name()).append(player.isAlive() ? Health.collapsed(player) ? " unconscious" : "" : " dead");
			for (Injury injury : Health.injuries(player).list()) {
				text.append(' ').append(injury.type()).append('/').append(injury.part()).append('/').append(injury.care().stuck().count());
			}
			text.append("; ");
		});
		return text.toString();
	}

	/** Turns to the other one as they are seen now, and pulls the trigger in the same moment. */
	private static void shootAt(Minecraft client, double height) {
		Vec3 way = other(client).getPosition(1).add(0, height, 0).subtract(client.player.getEyePosition());
		client.player.setYRot((float) (Mth.atan2(way.z, way.x) * Mth.RAD_TO_DEG) - 90);
		client.player.setXRot((float) -(Mth.atan2(way.y, way.horizontalDistance()) * Mth.RAD_TO_DEG));
		ClientPreAttackCallback.EVENT.invoker().onClientPlayerPreAttack(client, client.player, 1);
	}

	// ------------------------------------------------------------------ the second game

	private static void guest(ClientGameTestContext context, int talk, String server) throws IOException {
		try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), talk)) {
			BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
			PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
			in.readLine(); // the server is there
			context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(server), new ServerData("host", server, ServerData.Type.OTHER), false, null));
			context.waitFor(client -> client.player != null && client.screen == null, 1200);
			context.waitTicks(20);
			out.println("ready");
			while (true) {
				if (!in.ready()) { // the game goes on meanwhile
					context.waitTick();
					continue;
				}
				String[] order = in.readLine().split(" ");
				String answer = "ok";
				switch (order[0]) {
					case "picture" -> context.takeScreenshot(order[1]);
					case "see" -> answer = context.computeOnClient(client -> seen(client.level));
					case "heard" -> {
						answer = String.join(",", HEARD);
						HEARD.clear();
					}
					case "camera" -> {
						BellumPictures.camera = order.length < 6 ? null : java.util.Arrays.stream(order).skip(1).mapToDouble(Double::parseDouble).toArray();
						context.runOnClient(client -> client.options.hideGui = BellumPictures.camera != null); // one's own gun as well
						context.waitTicks(2);
					}
					case "other" -> answer = context.computeOnClient(client -> { // how the other one holds the gun
						Player other = other(client);
						HandlingClient.Now doing = HandlingClient.now(other, 1);
						GunPose pose = GunPose.of(other, 1);
						return (GunClient.aims(other) ? "aims" : "low") + "," + (doing == null ? "idle" : doing.handling()) + "," + (pose != null && pose.left().y < -200 ? "one" : "two");
					});
					case "walk" -> { // from side to side
						for (int i = 0; i < Integer.parseInt(order[1]); i++) {
							boolean left = i % 2 == 0;
							context.getInput().holdKeyFor(options -> left ? options.keyLeft : options.keyRight, 40);
						}
					}
					case "shoot" -> context.runOnClient(client -> shootAt(client, Double.parseDouble(order[1])));
					case "respawn" -> {
						context.waitFor(client -> client.screen instanceof DeathScreen, 100);
						context.takeScreenshot("two-death");
						context.runOnClient(client -> {
							client.player.respawn();
							client.setScreen(null);
						});
						context.waitFor(client -> client.player != null && client.player.isAlive(), 100);
					}
					case "quit" -> {
						out.println("ok");
						context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
						context.setScreen(TitleScreen::new);
						return;
					}
					default -> throw new AssertionError(order[0]);
				}
				out.println(answer);
			}
		}
	}

	// ------------------------------------------------------------------ the first game

	private record Guest(ClientGameTestContext context, Process process, BufferedReader in, PrintWriter out) {
		String ask(String order) {
			out.println(order);
			return hear();
		}

		String hear() {
			try {
				for (int i = 0; i < 2400 && process.isAlive(); i++) {
					if (in.ready()) {
						return in.readLine();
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
		command.replaceAll(argument -> argument.equals("Shooter") ? "Target" : argument);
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
			try (var server = context.worldBuilder().createServer(properties); var connection = server.connect(); Socket socket = talk.accept()) {
				Guest guest = new Guest(context, process, new BufferedReader(new InputStreamReader(socket.getInputStream())), new PrintWriter(socket.getOutputStream(), true));
				guest.ask("join");
				connection.getClientWorld().waitForChunksRender();
				new Duel(context, server, guest).fight();
				guest.ask("quit");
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

	private record Duel(ClientGameTestContext context, TestServerContext server, Guest guest) {
		private <T> T askOf(String name, Function<ServerPlayer, T> question) {
			return server.computeOnServer(running -> question.apply(running.getPlayerList().getPlayerByName(name)));
		}

		private void check(boolean condition, String message) {
			if (!condition) {
				context.takeScreenshot("two-wrong");
				throw new AssertionError(message + ". The server: " + server.computeOnServer(running -> seen(running.overworld())));
			}
		}

		/** Everyone has to know the same, a moment later at most. */
		private void agree(String name) {
			String real = "";
			String here = "";
			String there = "";
			for (int i = 0; i < 12; i++) {
				context.waitTicks(5);
				real = server.computeOnServer(running -> seen(running.overworld()));
				here = context.computeOnClient(client -> seen(client.level));
				there = guest.ask("see");
				if (real.equals(here) && real.equals(there)) {
					System.out.println("DUEL " + name + ": " + real);
					return;
				}
			}
			check(false, name + ": they do not know the same. This game: " + here + " The other: " + there);
		}

		private void ready() {
			for (String name : List.of("Shooter", "Target")) {
				server.runCommand("malady body reset " + name);
				server.runOnServer(running -> {
					ServerPlayer player = running.getPlayerList().getPlayerByName(name);
					player.getInventory().clearContent();
					player.setItemInHand(InteractionHand.MAIN_HAND, BellumItems.loaded(Cartridge.FMJ_9MM));
					player.getInventory().setItem(20, BellumItems.magazine(Magazine.full(12, Cartridge.FMJ_9MM)));
				});
			}
			server.runCommand("tp Shooter 0.5 " + Y + " 0.5 0 0");
			server.runCommand("tp Target 0.5 " + Y + " " + (0.5 + AWAY) + " 180 0");
			context.waitTicks(25);
			guest.ask("heard");
			HEARD.clear();
		}

		private void fight() {
			server.runCommand("gamerule doMobSpawning false");
			server.runCommand("gamemode survival @a");
			server.runCommand("time set 4000");
			aimedShot();
			missed();
			shotWhileWalking();
			hurtShooter();
			shootsBack();
			killed();
		}

		private void aimedShot() {
			ready();
			context.getInput().holdKey(options -> options.keyUse);
			context.waitTicks(15);
			check(guest.ask("other").startsWith("aims,idle,two"), "the other one sees the aim: " + guest.ask("other"));
			guest.ask("picture two-aimed-at");
			float pitch = (float) (Math.atan2(1.62 - 1.0, AWAY) * Mth.RAD_TO_DEG);
			context.runOnClient(client -> client.player.setXRot(pitch));
			context.waitTicks(3);
			context.getInput().pressMouse(0);
			guest.ask("picture two-hit-0");
			guest.ask("picture two-hit-1");
			context.takeScreenshot("two-hits");
			context.getInput().releaseKey(options -> options.keyUse);
			agree("shot in the belly");
			check(askOf("Target", player -> Health.injuries(player).list().stream().anyMatch(injury -> injury.type() == BulletWounds.GUNSHOT) && Health.body(player).get(BodyStat.VITALITY) < 90), "wounded");
			check(askOf("Shooter", player -> Health.injuries(player).list().isEmpty()), "but only the one");
			String there = guest.ask("heard");
			System.out.println("DUEL heard by the one: " + there + "; by the shooter: " + HEARD);
			check(there.contains("shot") && there.contains("flesh") && HEARD.toString().contains("shot"), "both hear it: " + there + " and " + HEARD);
			check(java.util.Arrays.stream(there.split(",")).filter(sound -> sound.equals("shot")).count() == 1 && Collections.frequency(HEARD, "shot") == 1, "once: " + there + " and " + HEARD);
		}

		private void missed() {
			ready();
			context.runOnClient(client -> client.player.setYRot(8)); // a good block beside them
			context.waitTicks(3);
			context.getInput().pressMouse(0);
			context.waitTicks(15);
			agree("missed");
			check(askOf("Target", player -> Health.injuries(player).list().isEmpty()), "nobody is hurt");
			System.out.println("DUEL heard as it flies past: " + guest.ask("heard"));
		}

		/** Aimed right at the one that is seen, it has to hit, though others are seen a little late. */
		private void shotWhileWalking() {
			ready();
			context.getInput().holdKey(options -> options.keyUse);
			context.waitTicks(15);
			guest.out.println("walk " + (WALKING_SHOTS / 2));
			int hits = 0;
			StringBuilder late = new StringBuilder();
			for (int i = 0; i < WALKING_SHOTS; i++) {
				context.waitTicks(20);
				server.runCommand("malady body reset Target");
				context.waitTicks(2);
				Vec3 real = askOf("Target", player -> player.position());
				Vec3 looks = context.computeOnClient(client -> {
					Vec3 place = other(client).getPosition(1);
					shootAt(client, 1.0);
					return place;
				});
				late.append(String.format(java.util.Locale.ROOT, " %.2f", real.distanceTo(looks)));
				context.waitTicks(3);
				hits += askOf("Target", player -> Health.injuries(player).list().isEmpty()) ? 0 : 1;
			}
			context.getInput().releaseKey(options -> options.keyUse);
			guest.hear();
			System.out.println("DUEL " + hits + " of " + WALKING_SHOTS + " hit who walks; seen behind by" + late);
			check(hits >= WALKING_SHOTS - 1, "aimed at the one that is seen, only " + hits + " of " + WALKING_SHOTS + " hit; seen behind by" + late);
		}

		/** A broken arm hangs down for the other one as well, and the reload takes as long there as here. */
		private void hurtShooter() {
			ready();
			server.runOnServer(running -> Health.injure(running.getPlayerList().getPlayerByName("Shooter"), Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.LEFT_ARM, 70)));
			context.waitTicks(20);
			check(guest.ask("other").equals("low,idle,one"), "the arm hangs down: " + guest.ask("other"));
			guest.ask("camera -1.9 " + (Y + 1.7) + " 2.8 -140 8");
			guest.ask("picture two-one-hand");
			context.getInput().pressKey(InputConstants.KEY_R);
			float pace = askOf("Shooter", Grip::pace);
			int sound = Handling.RELOAD.ticks();
			context.waitTicks(sound + 6);
			String slow = guest.ask("other");
			check(slow.startsWith("low,RELOAD,"), "sound hands would be done, these are not: " + slow);
			guest.ask("picture two-slow-reload");
			context.waitTicks(12);
			guest.ask("picture two-slow-reload-later");
			context.waitTicks((int) (sound * (pace - 1)));
			check(guest.ask("other").equals("low,idle,one"), "and hangs down again: " + guest.ask("other"));
			guest.ask("camera");
			agree("a shooter with a broken arm, " + pace + " times as long");
		}

		private void shootsBack() {
			ready();
			guest.ask("shoot 0.3");
			agree("the other one shoots back, at the legs");
			check(askOf("Shooter", player -> Health.injuries(player).list().stream().anyMatch(injury -> injury.part() == BodyPart.LEFT_LEG || injury.part() == BodyPart.RIGHT_LEG)) || askOf("Shooter", player -> Health.injuries(player).list().isEmpty()), "legs, or between them");
			check(HEARD.contains("shot"), "heard here: " + HEARD);
		}

		private void killed() {
			ready();
			context.getInput().holdKey(options -> options.keyUse);
			context.waitTicks(15);
			context.runOnClient(client -> shootAt(client, 1.72));
			context.getInput().releaseKey(options -> options.keyUse);
			agree("shot in the head");
			check(askOf("Target", player -> !player.isAlive()), "dead");
			guest.ask("respawn");
			context.waitTicks(10);
			agree("lives again");
			check(askOf("Target", player -> player.isAlive() && Health.injuries(player).list().isEmpty()), "whole");
		}
	}
}
