package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopActions;
import dev.nextech.mod.sync.LaptopAppActionPayload;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * What a modified client can send: every laptop request and every app action with invented, foreign
 * and garbled arguments. Nothing may throw, change another player's devices, work from afar, or
 * get past the request budget.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class HostileRequestGameTests {
	private static final BlockPos LAPTOP = new BlockPos(1, 1, 1);
	private static final List<BlockPos> DEVICES = List.of(new BlockPos(3, 1, 1), new BlockPos(5, 1, 1), new BlockPos(1, 1, 3), new BlockPos(3, 1, 3),
			new BlockPos(5, 1, 3), new BlockPos(1, 1, 5), new BlockPos(3, 1, 5));

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static List<Block> blocks() {
		return List.of(NetworkContent.ROUTER, EnergyContent.GENERATOR, EnergyContent.BATTERY, EnergyContent.POWER_SWITCH, EnergyContent.CIRCUIT_BREAKER,
				NetworkContent.TERMINAL, NetworkContent.SERVER);
	}

	private static void build(GameTestHelper helper, UUID owner) {
		owned(helper, LAPTOP, NetworkContent.LAPTOP, owner);
		for (int i = 0; i < DEVICES.size(); i++) {
			owned(helper, DEVICES.get(i), blocks().get(i), owner);
		}
	}

	private static List<UUID> ids(GameTestHelper helper) {
		List<UUID> out = new ArrayList<>();
		for (BlockPos p : DEVICES) {
			Optional<DeviceId> id = helper.getBlockEntity(p, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "bound");
			out.add(id.get().uuid());
		}
		check(helper, helper.getBlockEntity(LAPTOP, DeviceHostBlockEntity.class).deviceId().isPresent(), "laptop bound");
		return out;
	}

	private static LaptopBlockEntity on(GameTestHelper helper) {
		LaptopBlockEntity laptop = helper.getBlockEntity(LAPTOP, LaptopBlockEntity.class);
		laptop.setCharge(LaptopBlockEntity.CAPACITY);
		check(helper, laptop.isOn() || laptop.switchOn(), "the laptop starts");
		return laptop;
	}

	/** Block states and owners of the devices: what a stranger must not change. */
	private static String fingerprint(GameTestHelper helper) {
		StringBuilder out = new StringBuilder();
		for (BlockPos p : DEVICES) {
			DeviceId id = helper.getBlockEntity(p, DeviceHostBlockEntity.class).deviceId().orElseThrow();
			out.append(helper.getBlockState(p)).append(' ').append(NexTechRuntime.devices().orElseThrow().find(id).flatMap(d -> d.owner())).append('\n');
		}
		return out.toString();
	}

	private static String garbage(Random random, List<UUID> ids) {
		return switch (random.nextInt(14)) {
			case 0 -> "";
			case 1 -> "-1";
			case 2 -> "99999999999999999999999";
			case 3 -> Long.toString(random.nextLong());
			case 4 -> "\n\n\n";
			case 5 -> ":::";
			case 6 -> "|".repeat(40);
			case 7 -> "\u00a7c\u0000\uD800%s%n${jndi}";
			case 8 -> "x".repeat(2200);
			case 9 -> ids.get(random.nextInt(ids.size())) + "\n" + "y".repeat(random.nextInt(2100));
			case 10 -> new UUID(random.nextLong(), random.nextLong()) + "\n../../level.dat";
			case 11 -> "g:" + ids.get(random.nextInt(ids.size())) + "\nname";
			case 12 -> "d:" + ids.get(random.nextInt(ids.size()));
			default -> ids.get(random.nextInt(ids.size())).toString();
		};
	}

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_apps")
	public void inventedAppActionsNeitherThrowNorTouchForeignDevices(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		build(helper, owner.getUUID());
		helper.startSequence().thenWaitUntil(() -> ids(helper)).thenIdle(20).thenExecute(() -> {
			LaptopBlockEntity laptop = on(helper);
			List<UUID> ids = ids(helper);
			// every action the owner's screens offer, following buttons a few steps deep: the best guesses a cheat has
			Set<String> known = new LinkedHashSet<>();
			String before = fingerprint(helper);
			Random random = new Random(42);
			List<String> failures = new ArrayList<>();
			int tried = 0;
			for (LaptopApp app : LaptopApps.all()) {
				known.clear();
				for (ServerPlayer viewer : List.of(owner, stranger)) {
					collect(app, new AppSession(viewer, laptop, app.id()), known, failures);
				}
				List<String> actions = new ArrayList<>(known);
				AppSession session = new AppSession(stranger, laptop, app.id());
				for (int i = 0; i < 600; i++) {
					String action = actions.isEmpty() || random.nextInt(8) == 0 ? garbage(random, ids) : actions.get(random.nextInt(actions.size()));
					int colon = action.indexOf(':');
					if (random.nextInt(3) == 0) {
						action = (colon < 0 ? action + ":" : action.substring(0, colon + 1)) + garbage(random, ids);
					}
					Map<String, String> fields = new LinkedHashMap<>();
					for (String f : List.of("name", "text", "channel", "threshold", "delay", "retries", "radius", "subnet", "key", "ticks", "pulse", "percent",
							"time", "address", "range", "hostname")) {
						if (random.nextBoolean()) {
							String v = garbage(random, ids);
							fields.put(f, v.length() > 128 ? v.substring(0, 128) : v);
						}
					}
					tried++;
					attempt(app, session, action, fields, failures);
					if (random.nextInt(60) == 0) {
						session = new AppSession(stranger, laptop, app.id());
					}
				}
			}
			check(helper, failures.isEmpty(), failures.size() + " failed: " + failures.stream().distinct().limit(6).toList());
			check(helper, tried == 600 * LaptopApps.all().size() && tried >= 4800, "tried " + tried);
			check(helper, before.equals(fingerprint(helper)), "a stranger changed something:\n" + before + "->\n" + fingerprint(helper));
		}).thenIdle(5).thenSucceed();
	}

	private static void collect(LaptopApp app, AppSession session, Set<String> known, List<String> failures) {
		for (int depth = 0; depth < 3; depth++) {
			for (String action : buttons(app, session, failures)) {
				if (known.size() < 400 && known.add(action) && isNavigation(action)) {
					attempt(app, session, action, Map.of(), failures);
				}
			}
		}
	}

	/** Only opening pages, so collecting the owner's buttons does not itself change the owner's devices. */
	private static boolean isNavigation(String action) {
		return action.startsWith("open") || action.startsWith("page") || action.startsWith("show") || action.startsWith("select") || action.equals("new")
				|| action.equals("back");
	}

	private static List<String> buttons(LaptopApp app, AppSession session, List<String> failures) {
		List<String> out = new ArrayList<>();
		try {
			AppView view = app.view(session);
			view.lines().forEach(l -> l.buttons().forEach(b -> out.add(b.action())));
			view.formButtons().forEach(b -> out.add(b.action()));
		} catch (RuntimeException e) {
			failures.add(app.id() + " view: " + e);
		}
		return out;
	}

	private static void attempt(LaptopApp app, AppSession session, String action, Map<String, String> fields, List<String> failures) {
		try {
			app.act(session, action, fields);
			app.view(session);
		} catch (RuntimeException e) {
			failures.add(app.id() + " '" + action.replace("\n", "\\n").substring(0, Math.min(50, action.replace("\n", "\\n").length())) + "': " + e
					+ " at " + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : "?"));
		}
	}

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_apps")
	public void inventedLaptopRequestsAreHarmlessAndBounded(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		List<ServerPlayer> strangers = new ArrayList<>(); // each has their own rate limit, so together they get through every action
		for (int i = 0; i < 12; i++) {
			strangers.add(helper.makeMockServerPlayerInLevel());
		}
		build(helper, owner.getUUID());
		Random random = new Random(7);
		String[] before = new String[1];
		String[] host = new String[1];
		var sequence = helper.startSequence().thenWaitUntil(() -> ids(helper)).thenIdle(20).thenExecute(() -> {
			strangers.forEach(p -> p.setPos(Vec3.atCenterOf(helper.absolutePos(LAPTOP))));
			host[0] = on(helper).state().hostname();
			before[0] = fingerprint(helper);
		});
		int[] next = new int[1];
		for (int round = 0; round < 40; round++) {
			sequence.thenIdle(LaptopActions.ACTION_TICKS).thenExecute(() -> {
				List<UUID> ids = ids(helper);
				for (ServerPlayer stranger : strangers) {
					Action action = Action.values()[next[0]++ % Action.values().length];
					if (action == Action.SHUT_DOWN) {
						continue; // anyone at a laptop may switch it off
					}
					LaptopActions.handle(stranger, new LaptopActionPayload(helper.absolutePos(LAPTOP), action,
							random.nextBoolean() ? Optional.of(ids.get(random.nextInt(ids.size()))) : Optional.empty(), random.nextInt(), garbage(random, ids)));
				}
			});
		}
		sequence.thenExecute(() -> {
			check(helper, before[0].equals(fingerprint(helper)), "a stranger changed a device");
			LaptopBlockEntity laptop = on(helper);
			check(helper, host[0].equals(laptop.state().hostname()), "only the owner renames the laptop, not " + laptop.state().hostname());
			check(helper, laptop.snapshot(owner, false) != null, "the owner's screen still opens");
		}).thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_apps")
	public void requestsFromAfarAndFloodsAreIgnored(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		build(helper, owner.getUUID());
		String app = LaptopApps.all().getFirst().id();
		helper.startSequence().thenWaitUntil(() -> ids(helper)).thenIdle(5).thenExecute(() -> {
			on(helper);
			BlockPos pos = helper.absolutePos(LAPTOP);
			owner.setPos(Vec3.atCenterOf(pos).add(LaptopActions.REACH + 1, 0, 0));
			LaptopActions.handleApp(owner, new LaptopAppActionPayload(pos, app, LaptopAppActionPayload.OPEN, Map.of()));
			LaptopActions.handle(owner, new LaptopActionPayload(pos, Action.SHUT_DOWN, Optional.empty(), 0, ""));
			check(helper, LaptopActions.sessions(owner).isEmpty() && on(helper).isOn(), "nothing works from afar");
		}).thenIdle(LaptopActions.BURST / LaptopActions.PER_TICK).thenExecute(() -> {
			BlockPos pos = helper.absolutePos(LAPTOP);
			owner.setPos(Vec3.atCenterOf(pos));
			for (int i = 0; i < LaptopActions.BURST; i++) {
				LaptopActions.handle(owner, LaptopActionPayload.of(pos, Action.NOTE_CLEAR));
			}
			LaptopActions.handleApp(owner, new LaptopAppActionPayload(pos, app, LaptopAppActionPayload.OPEN, Map.of()));
			check(helper, LaptopActions.sessions(owner).isEmpty(), "past the budget nothing is handled");
		}).thenIdle(1).thenExecute(() -> {
			LaptopActions.handleApp(owner, new LaptopAppActionPayload(helper.absolutePos(LAPTOP), app, LaptopAppActionPayload.OPEN, Map.of()));
			check(helper, LaptopActions.sessions(owner).isPresent(), "a tick later the player can work again");
		}).thenSucceed();
	}
}
