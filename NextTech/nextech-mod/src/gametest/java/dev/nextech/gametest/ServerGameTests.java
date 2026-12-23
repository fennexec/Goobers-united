package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.service.AccessLevel;
import dev.nextech.core.service.ServiceAccess;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.core.service.StatusReport;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopServices;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.content.network.ServerState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M11.1 servers: a powered Server block is a network device of its own that answers the Status
 * service over real routed messages; the owner's laptops may view it, another player's laptop only
 * after asking and being allowed in the Devices app (and not after a revoke); a device that is no
 * laptop is refused; malformed, oversized and flooding requests are dropped or answered within the
 * limits; a server without power, unloaded or broken answers nothing (and keeps its settings while
 * unloaded or unpowered); a copy gets a fresh identity, no owner, no grants and serves nothing.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class ServerGameTests {
	private static final BlockPos DESK = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos LAB = new BlockPos(5, 1, 1);
	private static final BlockPos SERVER = new BlockPos(3, 1, 3);
	private static final List<BlockPos> CELLS = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(3, 1, 2));

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockEntity(relative, LaptopBlockEntity.class);
	}

	private static ServerBlockEntity server(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockEntity(relative, ServerBlockEntity.class);
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static boolean addressed(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false) && engine().info(id).flatMap(NetworkDeviceInfo::address).isPresent();
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static void cell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		CableService service = NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
		check(helper, service.place(new CablePos(p.getX(), p.getY(), p.getZ()), null).done(), "cable at " + relative);
	}

	private static void on(GameTestHelper helper, BlockPos... laptops) {
		for (BlockPos p : laptops) {
			laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
			check(helper, laptop(helper, p).switchOn(), "laptop at " + p + " on");
		}
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : "-").append(']'));
			out.append('\n');
		}
		return out.toString();
	}

	private static String text(StatusReport.Page page) {
		StringBuilder out = new StringBuilder();
		page.summary().forEach(f -> out.append(f.key()).append(": ").append(f.value()).append('\n'));
		page.problems().forEach(p -> out.append("! ").append(p).append('\n'));
		page.devices().forEach(d -> out.append(d.name()).append(" @ ").append(d.where()).append(" = ").append(d.state()).append('\n'));
		return out.toString();
	}

	/** Sends a request and remembers the outcome it replaces, so {@link #answered} waits for the new one. */
	private static Runnable ask(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> to, ServiceWire.Operation op, int page,
			AtomicReference<Optional<LaptopServices.Outcome>> before) {
		return () -> {
			LaptopServices s = laptop(helper, from).services();
			before.set(s.last(to.get()));
			LaptopServices.SendResult r = s.request(to.get(), op, page);
			check(helper, r == LaptopServices.SendResult.SENT, op + " from " + from + ": " + r);
		};
	}

	private static Runnable answered(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> to,
			AtomicReference<Optional<LaptopServices.Outcome>> before) {
		return () -> {
			Optional<LaptopServices.Outcome> now = laptop(helper, from).services().last(to.get());
			check(helper, now.isPresent() && !now.equals(before.get()), "no new outcome yet at " + from);
		};
	}

	private static LaptopServices.Outcome outcome(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> to) {
		return laptop(helper, from).services().last(to.get()).orElseThrow();
	}

	private static Optional<ServiceWire.Code> code(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> to) {
		return outcome(helper, from, to).code();
	}

	private static void away(ServerPlayer... players) {
		for (ServerPlayer p : players) {
			p.setPos(p.getX() + 5000, p.getY(), p.getZ()); // mock players outlive their test
		}
	}

	/** Desk laptop (owner), router, lab laptop (another player), server (owner) under power, all cabled through the router. */
	private static void layout(GameTestHelper helper, UUID owner, UUID stranger) {
		owned(helper, DESK, NetworkContent.LAPTOP, owner);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		owned(helper, LAB, NetworkContent.LAPTOP, stranger);
		TestPower.generator(helper, SERVER.below());
		owned(helper, SERVER, NetworkContent.SERVER, owner);
	}

	// ------------------------------------------------------------------ access and the Status service

	@GameTest(maxTicks = 1500, environment = "nextech-gametest:isolated_servers")
	public void theServerAnswersItsOwnersLaptopsAndAllowedLaptopsOnly(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<Optional<LaptopServices.Outcome>> before = new AtomicReference<>();
		AtomicReference<AppSession> session = new AtomicReference<>();
		BlockPos battery = new BlockPos(5, 1, 3);
		BlockPos sensor = new BlockPos(1, 1, 3);
		layout(helper, me, stranger.getUUID());
		owned(helper, battery, EnergyContent.BATTERY, me);
		owned(helper, sensor, EnergyContent.PRESENCE_SENSOR, me);
		LaptopApp dm = LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(lab.get())
						&& engine().isRegistered(srv.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()) && addressed(srv.get()), "all addressed"))
				.thenExecute(() -> {
					// a real network device of its own type, an energy consumer, with nothing but its block
					DeviceInfo info = devices().find(srv.get()).orElseThrow();
					check(helper, info.typeId().equals(NetworkKind.SERVER.type().id()) && info.owner().equals(Optional.of(me)), "record " + info.typeId());
					check(helper, server(helper, SERVER).hasPower(), "powered by its generator");
					check(helper, NexTechRuntime.energy().orElseThrow().node(srv.get()).isPresent(), "in the energy grid");
					check(helper, helper.getBlockState(SERVER).getValue(dev.nextech.mod.content.network.NetworkBlock.POWERED), "lights on");
					on(helper, DESK, LAB);
				})
				.thenWaitUntil(() -> check(helper, engine().route(desk.get(), srv.get()).reachable() && engine().route(lab.get(), srv.get()).reachable(),
						"routes through the router"))
				// the owner's laptop views without a grant
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenExecute(() -> check(helper, laptop(helper, DESK).services().request(srv.get(), ServiceWire.Operation.STATUS, 0)
						== LaptopServices.SendResult.WAITING, "one request at a time per server"))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> {
					LaptopServices.Outcome o = outcome(helper, DESK, srv);
					check(helper, o.kind() == LaptopServices.Kind.REPLY && o.code().equals(Optional.of(ServiceWire.Code.OK)) && o.status().isPresent(),
							"the owner's laptop reads the status: " + o);
					StatusReport.Page page = o.status().get();
					String t = text(page);
					check(helper, page.page() == 0 && page.pages() >= 2 && page.deviceTotal() >= 4, "summary page " + page.page() + "/" + page.pages()
							+ " devices " + page.deviceTotal() + "\n" + t);
					check(helper, t.contains("Server: Server " + srv.get().uuid().toString().substring(0, 8)) && t.contains("Devices: ")
							&& t.contains("Stored: ") && t.contains("Presence: nobody (0 of 1 sensor working)"), "summary:\n" + t);
					check(helper, page.problems().stream().anyMatch(p -> p.startsWith("Presence Sensor ")), "the unpowered sensor is a problem:\n" + t);
					check(helper, laptop(helper, DESK).services().request(srv.get(), ServiceWire.Operation.STATUS, 1) == LaptopServices.SendResult.TOO_SOON,
							"10 ticks between requests to one server");
				})
				.thenIdle(10)
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 1, before))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> {
					StatusReport.Page page = outcome(helper, DESK, srv).status().orElseThrow();
					String t = text(page);
					check(helper, page.page() == 1 && t.contains("Server @ ") && t.contains("= this server") && t.contains("Battery @ ")
							&& t.contains("Presence Sensor @ ") && t.contains("NO POWER: not detecting") && t.contains("Laptop @ "), "devices:\n" + t);
					check(helper, !t.contains("Router"), "the unowned router is not the owner's device:\n" + t);
				})
				// another player's laptop is refused, asks, and waits
				.thenExecute(ask(helper, LAB, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenWaitUntil(answered(helper, LAB, srv, before))
				.thenExecute(() -> {
					LaptopServices.Outcome o = outcome(helper, LAB, srv);
					check(helper, o.code().equals(Optional.of(ServiceWire.Code.DENIED)) && o.reason().equals("no access: ask the owner")
							&& o.status().isEmpty(), "refused: " + o);
				})
				.thenIdle(10)
				.thenExecute(ask(helper, LAB, srv, ServiceWire.Operation.ACCESS, 0, before))
				.thenWaitUntil(answered(helper, LAB, srv, before))
				.thenExecute(() -> {
					check(helper, code(helper, LAB, srv).equals(Optional.of(ServiceWire.Code.PENDING)), "waiting: " + outcome(helper, LAB, srv));
					ServerState state = server(helper, SERVER).state();
					check(helper, state.requests().size() == 1 && state.requests().getFirst().laptop().equals(lab.get().uuid())
							&& state.requests().getFirst().name().equals(laptop(helper, LAB).hostname()), "recorded by its authenticated id: " + state);
					check(helper, state.access().level(lab.get().uuid(), false) == AccessLevel.NONE, "asking gives nothing");
				})
				.thenIdle(10)
				.thenExecute(ask(helper, LAB, srv, ServiceWire.Operation.ACCESS, 0, before))
				.thenWaitUntil(answered(helper, LAB, srv, before))
				.thenExecute(() -> {
					check(helper, code(helper, LAB, srv).equals(Optional.of(ServiceWire.Code.PENDING)) && server(helper, SERVER).state().requests().size() == 1,
							"asking again records nothing new");
					// the owner sees it in the Devices app; a stranger cannot answer it
					session.set(new AppSession(owner, laptop(helper, DESK), DeviceManagerApp.ID));
					dm.act(session.get(), "open:" + srv.get().uuid(), Map.of());
					String page = text(dm.view(session.get()));
					check(helper, page.contains("Waiting requests 1/8") && page.contains(laptop(helper, LAB).hostname()) && page.contains("[Allow view]") && page.contains("[Allow control]")
							&& page.contains("Allowed laptops 0/16") && page.contains("Status"), "the server page:\n" + page);
					AppSession theirs = new AppSession(stranger, laptop(helper, DESK), DeviceManagerApp.ID);
					dm.act(theirs, "open:" + srv.get().uuid(), Map.of());
					dm.act(theirs, "srv:allow:" + lab.get().uuid(), Map.of());
					check(helper, !theirs.feedbackOk() && server(helper, SERVER).state().grants().isEmpty(), "a stranger cannot allow: " + theirs.feedback());
					dm.act(session.get(), "srv:allow:" + UUID.randomUUID(), Map.of());
					check(helper, !session.get().feedbackOk() && server(helper, SERVER).state().grants().isEmpty(), "only a waiting laptop can be allowed");
					dm.act(session.get(), "srv:allow:" + lab.get().uuid().toString().toUpperCase(), Map.of());
					check(helper, !session.get().feedbackOk(), "ids are exact");
					dm.act(session.get(), "srv:allow:" + lab.get().uuid(), Map.of());
					check(helper, session.get().feedbackOk() && server(helper, SERVER).state().access().level(lab.get().uuid(), false) == AccessLevel.VIEW,
							"allowed: " + session.get().feedback());
				})
				.thenIdle(10)
				.thenExecute(ask(helper, LAB, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenWaitUntil(answered(helper, LAB, srv, before))
				.thenExecute(() -> check(helper, code(helper, LAB, srv).equals(Optional.of(ServiceWire.Code.OK)), "allowed laptop reads: " + outcome(helper, LAB, srv)))
				.thenExecute(() -> {
					dm.act(session.get(), "srv:revoke:" + lab.get().uuid(), Map.of());
					check(helper, session.get().feedbackOk() && server(helper, SERVER).state().grants().isEmpty(), "revoked: " + session.get().feedback());
					dm.act(session.get(), "srv:rename", Map.of("name", " Base§r "));
					check(helper, server(helper, SERVER).state().name().equals("Baser"), "renamed: " + server(helper, SERVER).state().name());
					dm.act(session.get(), "srv:hide", Map.of());
					check(helper, !server(helper, SERVER).state().discoverable(), "hidden");
				})
				.thenIdle(10)
				.thenExecute(ask(helper, LAB, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenWaitUntil(answered(helper, LAB, srv, before))
				.thenExecute(() -> check(helper, code(helper, LAB, srv).equals(Optional.of(ServiceWire.Code.DENIED)), "revoked laptop refused again"))
				.thenIdle(25) // past the 20-tick report
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> {
					String t = text(outcome(helper, DESK, srv).status().orElseThrow());
					check(helper, t.contains("Server: Baser"), "the new name is served:\n" + t);
					away(owner, stranger);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ limits and untrusted input

	private static void raw(NetworkEndpoint from, AtomicReference<DeviceId> to, String text) {
		from.send(to.get(), ServerBlockEntity.SERVICE, MessagePayload.ofUtf8(text));
	}

	private static List<ServiceWire.Reply> replies(BlockPos abs) {
		return TestNetworkContent.received(abs).stream().filter(m -> m.channel().equals(ServerBlockEntity.SERVICE_REPLY)).map(Message::payload)
				.map(p -> ServiceWire.parseReply(p.asUtf8()).orElseThrow()).toList();
	}

	@GameTest(maxTicks = 1200, environment = "nextech-gametest:isolated_server_limits")
	public void requestsFromOtherDevicesMalformedRequestsAndFloodsStayBounded(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos probe = LAB; // a test endpoint instead of the second laptop: a device that is not a laptop
		BlockPos abs = helper.absolutePos(probe);
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> ep = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<Optional<LaptopServices.Outcome>> before = new AtomicReference<>();
		AtomicLong dropped = new AtomicLong();
		AtomicLong answered = new AtomicLong();
		AtomicLong snapshots = new AtomicLong();
		TestNetworkContent.resetEndpoint(abs);
		TestNetworkContent.setServiceClient(abs, true);
		owned(helper, DESK, NetworkContent.LAPTOP, me);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(probe, TestNetworkContent.TEST_ENDPOINT);
		TestPower.generator(helper, SERVER.below());
		owned(helper, SERVER, NetworkContent.SERVER, me);
		UUID id = UUID.randomUUID();
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, probe, ep))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(ep.get())
						&& engine().isRegistered(srv.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(ep.get()) && addressed(srv.get()), "all addressed"))
				.thenWaitUntil(() -> check(helper, engine().route(ep.get(), srv.get()).reachable() && !TestNetworkContent.endpoints(abs).isEmpty(), "routed"))
				.thenExecute(() -> raw(TestNetworkContent.endpoints(abs).getLast(), srv, ServiceWire.request(id, ServiceWire.Operation.STATUS, 0)))
				.thenWaitUntil(() -> check(helper, replies(abs).size() == 1, "a reply"))
				.thenExecute(() -> {
					ServiceWire.Reply r = replies(abs).getFirst();
					check(helper, r.id().equals(id) && r.code() == ServiceWire.Code.DENIED && r.body().equals("only laptops can use services"),
							"a device that is not a laptop is refused: " + r);
				})
				.thenIdle(12)
				.thenExecute(() -> raw(TestNetworkContent.endpoints(abs).getLast(), srv, "s1\n" + id + "\nreboot"))
				.thenWaitUntil(() -> check(helper, replies(abs).size() == 2, "a second reply"))
				.thenExecute(() -> {
					ServiceWire.Reply r = replies(abs).get(1);
					check(helper, r.code() == ServiceWire.Code.BAD && r.body().equals("unknown operation"), "malformed: " + r);
					dropped.set(server(helper, SERVER).dropped());
					answered.set(server(helper, SERVER).answered());
				})
				.thenIdle(12)
				.thenExecute(() -> raw(TestNetworkContent.endpoints(abs).getLast(), srv, "garbage without an id"))
				.thenIdle(12)
				.thenExecute(() -> raw(TestNetworkContent.endpoints(abs).getLast(), srv, ServiceWire.request(id, ServiceWire.Operation.ACCESS, 0)
						+ "x".repeat(3000)))
				.thenIdle(12)
				.thenExecute(() -> {
					check(helper, replies(abs).size() == 2, "nothing to answer to: no reply");
					check(helper, server(helper, SERVER).dropped() == dropped.get() + 2 && server(helper, SERVER).answered() == answered.get(),
							"both dropped: " + server(helper, SERVER).dropped());
					// a flood in one tick: one is answered, the rest dropped at once, before decoding
					NetworkEndpoint from = TestNetworkContent.endpoints(abs).getLast();
					for (int i = 0; i < 40; i++) {
						raw(from, srv, ServiceWire.request(UUID.randomUUID(), ServiceWire.Operation.STATUS, 0));
					}
				})
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, replies(abs).size() == 3, "one reply to a flood of 40: " + replies(abs).size());
					check(helper, server(helper, SERVER).dropped() == dropped.get() + 2 + 39 && server(helper, SERVER).answered() == answered.get() + 1,
							"39 dropped: " + server(helper, SERVER).dropped());
					on(helper, DESK);
					snapshots.set(server(helper, SERVER).snapshots());
				})
				// a reply from another device than the server is ignored by the laptop
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenExecute(() -> TestNetworkContent.endpoints(abs).getLast().send(desk.get(), ServerBlockEntity.SERVICE_REPLY,
						MessagePayload.ofUtf8(ServiceWire.reply(UUID.randomUUID(), ServiceWire.Code.DENIED, "forged"))))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> check(helper, code(helper, DESK, srv).equals(Optional.of(ServiceWire.Code.OK)), "the server's own reply counts: "
						+ outcome(helper, DESK, srv)))
				.thenIdle(10)
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 1, before))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> check(helper, server(helper, SERVER).snapshots() == snapshots.get() + 1,
						"two requests within 20 ticks share one report: " + (server(helper, SERVER).snapshots() - snapshots.get())))
				.thenIdle(25)
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 7, before))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> {
					check(helper, server(helper, SERVER).snapshots() == snapshots.get() + 2, "a later request takes a new one");
					check(helper, code(helper, DESK, srv).equals(Optional.of(ServiceWire.Code.BAD)) && outcome(helper, DESK, srv).reason().equals("no such page"),
							"a page past the report: " + outcome(helper, DESK, srv));
					TestNetworkContent.resetEndpoint(abs);
					away(owner);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ power, unloading, removal

	private static Runnable fails(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> to, AtomicReference<Optional<LaptopServices.Outcome>> before,
			AtomicReference<LaptopServices.SendResult> sent) {
		return () -> {
			LaptopServices s = laptop(helper, from).services();
			before.set(s.last(to.get()));
			sent.set(s.request(to.get(), ServiceWire.Operation.STATUS, 0));
		};
	}

	private static Runnable failed(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> to, AtomicReference<Optional<LaptopServices.Outcome>> before,
			AtomicReference<LaptopServices.SendResult> sent) {
		return () -> {
			if (sent.get() != LaptopServices.SendResult.SENT) {
				return; // refused by the network at once (no route to an offline device)
			}
			Optional<LaptopServices.Outcome> now = laptop(helper, from).services().last(to.get());
			check(helper, now.isPresent() && !now.equals(before.get()), "no outcome yet");
			check(helper, now.get().kind() != LaptopServices.Kind.REPLY, "an offline server answered: " + now.get());
		};
	}

	@GameTest(maxTicks = 1500, environment = "nextech-gametest:isolated_server_lifecycle")
	public void aServerWithoutPowerUnloadedOrBrokenAnswersNothing(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<Optional<LaptopServices.Outcome>> before = new AtomicReference<>();
		AtomicReference<LaptopServices.SendResult> sent = new AtomicReference<>();
		AtomicLong answered = new AtomicLong();
		AtomicReference<ServerState> configured = new AtomicReference<>();
		layout(helper, me, UUID.randomUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(srv.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(srv.get()), "addressed"))
				.thenExecute(() -> {
					on(helper, DESK);
					ServiceAccess access = ServiceAccess.EMPTY.ask(lab.get().uuid(), "lab", false, 1).access().approve(lab.get().uuid(), AccessLevel.VIEW)
							.orElseThrow();
					configured.set(server(helper, SERVER).state().withName("Plant").withAccess(access));
					check(helper, server(helper, SERVER).setState(configured.get()), "configured");
				})
				.thenWaitUntil(() -> check(helper, engine().route(desk.get(), srv.get()).reachable(), "routed"))
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> check(helper, code(helper, DESK, srv).equals(Optional.of(ServiceWire.Code.OK)), "serving"))
				// no power: offline, nothing answered, settings kept
				.thenExecute(() -> helper.setBlock(SERVER.below(), Blocks.AIR))
				.thenWaitUntil(() -> check(helper, !server(helper, SERVER).hasPower() && !engine().info(srv.get()).map(NetworkDeviceInfo::online).orElse(false),
						"offline without power"))
				.thenExecute(() -> {
					check(helper, !helper.getBlockState(SERVER).getValue(dev.nextech.mod.content.network.NetworkBlock.POWERED), "lights off");
					answered.set(server(helper, SERVER).answered());
				})
				.thenIdle(10)
				.thenExecute(fails(helper, DESK, srv, before, sent))
				.thenWaitUntil(failed(helper, DESK, srv, before, sent))
				.thenExecute(() -> check(helper, server(helper, SERVER).answered() == answered.get() && server(helper, SERVER).state().equals(configured.get()),
						"nothing answered, settings kept"))
				.thenExecute(() -> TestPower.generator(helper, SERVER.below()))
				.thenWaitUntil(() -> check(helper, addressed(srv.get()) && engine().route(desk.get(), srv.get()).reachable(), "back online"))
				.thenIdle(10)
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> {
					LaptopServices.Outcome o = outcome(helper, DESK, srv);
					check(helper, o.code().equals(Optional.of(ServiceWire.Code.OK)) && text(o.status().orElseThrow()).contains("Server: Plant"), "serving again: " + o);
				})
				// unloaded (dormant): no live host, no answer; nothing is loaded for it
				.thenExecute(() -> {
					devices().hostUnloaded(helper.getLevel(), server(helper, SERVER));
					check(helper, devices().find(srv.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "dormant");
					answered.set(server(helper, SERVER).answered());
				})
				.thenWaitUntil(() -> check(helper, !engine().info(srv.get()).map(NetworkDeviceInfo::online).orElse(false), "offline while unloaded"))
				.thenIdle(10)
				.thenExecute(fails(helper, DESK, srv, before, sent))
				.thenWaitUntil(failed(helper, DESK, srv, before, sent))
				.thenExecute(() -> {
					check(helper, server(helper, SERVER).answered() == answered.get(), "a dormant server answers nothing");
					check(helper, devices().states().get(srv.get(), ServerState.SPEC).equals(configured.get()), "its settings are kept while unloaded");
					devices().queueHost(server(helper, SERVER));
				})
				.thenWaitUntil(() -> check(helper, devices().find(srv.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE))
						&& addressed(srv.get()), "loaded again with the same id"))
				.thenIdle(10)
				.thenExecute(ask(helper, DESK, srv, ServiceWire.Operation.STATUS, 0, before))
				.thenWaitUntil(answered(helper, DESK, srv, before))
				.thenExecute(() -> {
					check(helper, code(helper, DESK, srv).equals(Optional.of(ServiceWire.Code.OK)), "serving after loading");
					check(helper, server(helper, SERVER).state().equals(configured.get()), "same settings and grants");
				})
				// broken: record and settings deleted, nothing answers
				.thenExecute(() -> helper.setBlock(SERVER, Blocks.AIR))
				.thenExecute(() -> {
					check(helper, devices().find(srv.get()).isEmpty(), "record deleted");
					check(helper, devices().states().get(srv.get(), ServerState.SPEC).equals(ServerState.DEFAULT), "settings deleted");
				})
				.thenIdle(10)
				.thenExecute(fails(helper, DESK, srv, before, sent))
				.thenWaitUntil(failed(helper, DESK, srv, before, sent))
				.thenExecute(() -> away(owner))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ copies

	private static void command(GameTestHelper helper, String command) {
		ServerLevel level = helper.getLevel();
		level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput(), command);
	}

	private static String coords(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		return p.getX() + " " + p.getY() + " " + p.getZ();
	}

	@GameTest(maxTicks = 1200, environment = "nextech-gametest:isolated_server_copies")
	public void aCopiedServerGetsAFreshIdentityAndServesNothing(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos original = LAB; // the server at the router's east cable; its copy goes to SERVER
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<DeviceId> copy = new AtomicReference<>();
		AtomicReference<Optional<LaptopServices.Outcome>> before = new AtomicReference<>();
		AtomicReference<ServerState> configured = new AtomicReference<>();
		owned(helper, DESK, NetworkContent.LAPTOP, me);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		TestPower.generator(helper, original.below());
		owned(helper, original, NetworkContent.SERVER, me);
		TestPower.generator(helper, SERVER.below());
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, original, srv))
				.thenExecute(() -> {
					UUID friend = UUID.randomUUID();
					ServiceAccess access = ServiceAccess.EMPTY.ask(friend, "friend", false, 1).access().approve(friend, AccessLevel.VIEW).orElseThrow()
							.ask(UUID.randomUUID(), "waiting", false, 2).access();
					// M11.4: with a CONTROL grant and an exposure too, neither of which a copy may inherit
					access = access.approve(access.requests().getFirst().laptop(), AccessLevel.CONTROL).orElseThrow();
					configured.set(server(helper, original).state().withName("Original").withAccess(access).withControls(List.of(
							new dev.nextech.core.service.ControlPoint(UUID.randomUUID(), UUID.randomUUID(), dev.nextech.core.service.ControlCapability.SWITCH, "x"))));
					server(helper, original).setState(configured.get());
				})
				.thenExecute(() -> command(helper, "clone " + coords(helper, original) + " " + coords(helper, original) + " " + coords(helper, SERVER)))
				.thenWaitUntil(() -> {
					bound(helper, SERVER, copy).run();
					check(helper, !copy.get().equals(srv.get()), "the copy still has the original id");
				})
				.thenExecute(() -> {
					check(helper, server(helper, SERVER).state().equals(ServerState.DEFAULT), "the copy inherits no name, grant, request or control point: "
							+ server(helper, SERVER).state());
					check(helper, devices().find(copy.get()).flatMap(DeviceInfo::owner).isEmpty() && server(helper, SERVER).owner().isEmpty(),
							"the copy has no owner");
					check(helper, server(helper, original).state().equals(configured.get()) && devices().find(srv.get()).map(DeviceInfo::status)
							.equals(Optional.of(DeviceStatus.ACTIVE)), "the original keeps its identity and settings");
					on(helper, DESK);
					CELLS.forEach(c -> cell(helper, c)); // after the copy exists: cables attach to the devices beside them when laid
				})
				.thenWaitUntil(() -> check(helper, addressed(copy.get()) && engine().route(desk.get(), copy.get()).reachable(), "the copy is online"))
				.thenExecute(ask(helper, DESK, copy, ServiceWire.Operation.STATUS, 0, before))
				.thenWaitUntil(answered(helper, DESK, copy, before))
				.thenExecute(() -> {
					LaptopServices.Outcome o = outcome(helper, DESK, copy);
					check(helper, o.code().equals(Optional.of(ServiceWire.Code.UNAVAILABLE)) && o.reason().equals("this server has no owner") && o.status().isEmpty(),
							"even the original owner's laptop gets nothing from a copy: " + o);
				})
				.thenIdle(10)
				.thenExecute(ask(helper, DESK, copy, ServiceWire.Operation.ACCESS, 0, before))
				.thenWaitUntil(answered(helper, DESK, copy, before))
				.thenExecute(() -> {
					check(helper, code(helper, DESK, copy).equals(Optional.of(ServiceWire.Code.UNAVAILABLE)) && server(helper, SERVER).state().requests().isEmpty(),
							"and records no request");
					away(owner);
				})
				.thenSucceed();
	}
}
