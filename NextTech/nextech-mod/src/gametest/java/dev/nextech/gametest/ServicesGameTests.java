package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.core.service.StatusReport;
import dev.nextech.core.storage.FileStore;
import dev.nextech.core.storage.StoredFile;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopServices;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.ServicesApp;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M11.2 Services: discovery lists only reachable, discoverable servers of the laptop's dimension
 * (a hidden one only by address), computed when asked and never loading anything; the access flow
 * runs through the Services app and the M11.1 protocol (owner's laptop views, another laptop asks,
 * is denied, asks again, is allowed, reads the status pages, is revoked; a replacement laptop and a
 * saved entry get nothing); the laptop ignores replies from other devices, malformed, repeated, late
 * or mismatched replies, times out, and marks old or unreachable data stale; reports go to the
 * laptop's own Files within M10's rules, refused cleanly on a taken name, a full disk or no data.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class ServicesGameTests {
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

	private static String address(DeviceId id) {
		return engine().info(id).flatMap(NetworkDeviceInfo::address).map(Object::toString).orElse("");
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
		view.formButtons().forEach(b -> out.append(" {").append(b.label()).append(b.enabled() ? "" : "-").append('}'));
		if (!view.feedback().isEmpty()) {
			out.append("\nfeedback: ").append(view.feedback());
		}
		return out.toString();
	}

	private static LaptopApp services() {
		return LaptopApps.find(ServicesApp.ID).orElseThrow();
	}

	/** Shows the session's view until it contains the text (each view may ask the server, within the limits). */
	private static Runnable shows(GameTestHelper helper, AtomicReference<AppSession> session, String expected) {
		return () -> {
			String t = text(services().view(session.get()));
			check(helper, t.contains(expected), "waiting for \"" + expected + "\" in:\n" + t);
		};
	}

	private static void away(ServerPlayer... players) {
		for (ServerPlayer p : players) {
			p.setPos(p.getX() + 5000, p.getY(), p.getZ()); // mock players outlive their test
		}
	}

	// ------------------------------------------------------------------ discovery

	@GameTest(maxTicks = 1500, environment = "nextech-gametest:isolated_services_discovery")
	public void discoveryListsOnlyReachableListedServersOfTheLaptopsDimension(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos hidden = LAB;
		BlockPos loose = new BlockPos(6, 1, 5); // powered, never cabled: unreachable
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> visible = new AtomicReference<>();
		AtomicReference<DeviceId> secret = new AtomicReference<>();
		AtomicReference<DeviceId> unreachable = new AtomicReference<>();
		AtomicReference<DeviceId> nether = new AtomicReference<>();
		AtomicReference<AppSession> session = new AtomicReference<>();
		ServerLevel netherLevel = helper.getLevel().getServer().getLevel(Level.NETHER);
		BlockPos netherPos = new BlockPos(helper.absolutePos(SERVER).getX(), 100, helper.absolutePos(SERVER).getZ());
		int forced = helper.getLevel().getChunkSource().getForceLoadedChunks().size();
		owned(helper, DESK, NetworkContent.LAPTOP, me);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		TestPower.generator(helper, SERVER.below());
		owned(helper, SERVER, NetworkContent.SERVER, me);
		TestPower.generator(helper, hidden.below());
		owned(helper, hidden, NetworkContent.SERVER, UUID.randomUUID());
		TestPower.generator(helper, loose.below());
		owned(helper, loose, NetworkContent.SERVER, me);
		// a server of the same owner in the Nether, powered (its chunk is loaded by the test, not by NexTech)
		netherLevel.getChunk(netherPos);
		netherLevel.setBlockAndUpdate(netherPos.below(), EnergyContent.GENERATOR.defaultBlockState());
		if (netherLevel.getBlockEntity(netherPos.below()) instanceof GeneratorBlockEntity g) {
			g.addFuel(GeneratorBlockEntity.MAX_FUEL);
		}
		netherLevel.setBlockAndUpdate(netherPos, NetworkContent.SERVER.defaultBlockState());
		if (netherLevel.getBlockEntity(netherPos) instanceof DeviceHostBlockEntity h) {
			h.setPendingOwner(me);
		}
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, SERVER, visible))
				.thenWaitUntil(bound(helper, hidden, secret))
				.thenWaitUntil(bound(helper, loose, unreachable))
				.thenWaitUntil(() -> {
					Optional<DeviceId> id = netherLevel.getBlockEntity(netherPos) instanceof DeviceHostBlockEntity h ? h.deviceId() : Optional.empty();
					check(helper, id.isPresent(), "nether server bound");
					nether.set(id.get());
				})
				.thenExecute(() -> {
					server(helper, hidden).setState(server(helper, hidden).state().withDiscoverable(false));
					CELLS.forEach(c -> cell(helper, c));
				})
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(visible.get()) && addressed(secret.get())
						&& engine().info(unreachable.get()).map(NetworkDeviceInfo::online).orElse(false)
						&& engine().info(nether.get()).map(NetworkDeviceInfo::online).orElse(false), "all online"))
				.thenExecute(() -> on(helper, DESK))
				.thenWaitUntil(() -> check(helper, engine().route(desk.get(), visible.get()).reachable() && engine().route(desk.get(), secret.get()).reachable(),
						"routes"))
				.thenExecute(() -> {
					LaptopServices s = laptop(helper, DESK).services();
					List<DeviceId> found = s.discover().stream().map(LaptopServices.Found::id).toList();
					check(helper, found.equals(List.of(visible.get())), "only the visible, reachable server of this dimension is listed: " + found
							+ " (hidden " + secret.get() + ", unreachable " + unreachable.get() + ", nether " + nether.get() + ")");
					check(helper, s.lookup(unreachable.get()).isEmpty() && s.lookup(nether.get()).isEmpty(), "unreachable and other-dimension servers are not usable");
					check(helper, s.availability(unreachable.get()) == LaptopServices.Availability.UNREACHABLE, "unreachable: " + s.availability(unreachable.get()));
					check(helper, s.availability(nether.get()) == LaptopServices.Availability.UNREACHABLE, "nether: " + s.availability(nether.get()));
					LaptopServices.Found byAddress = s.find(address(secret.get())).orElseThrow();
					check(helper, byAddress.id().equals(secret.get()) && !byAddress.listed(), "a hidden server is found by its address");
					check(helper, s.find("10.255.255.254").isEmpty() && s.find(address(unreachable.get())).isEmpty(), "no server at a made-up or unreachable address");
					// through the app: Browse lists it, a made-up or hidden id cannot be opened from a button
					session.set(new AppSession(owner, laptop(helper, DESK), ServicesApp.ID));
					String browse = text(services().view(session.get()));
					check(helper, browse.contains("Servers this laptop can reach: 1") && browse.contains("Server " + visible.get().uuid().toString().substring(0, 8))
							&& !browse.contains(secret.get().uuid().toString().substring(0, 8)), "browse:\n" + browse);
					services().act(session.get(), "open:" + secret.get().uuid(), Map.of());
					check(helper, !session.get().feedbackOk() && session.get().selection() == null, "a hidden server is not opened by id");
					services().act(session.get(), "open:" + UUID.randomUUID(), Map.of());
					check(helper, !session.get().feedbackOk(), "a made-up id is refused");
					services().act(session.get(), "find", Map.of());
					services().act(session.get(), "find:go", Map.of("address", address(secret.get())));
					check(helper, session.get().feedbackOk() && ("srv:" + secret.get().uuid()).equals(session.get().selection()), "found by address");
					// discovery is cached for 20 ticks: hiding the visible one shows only after that
					server(helper, SERVER).setState(server(helper, SERVER).state().withDiscoverable(false));
					check(helper, s.discover().size() == 1, "still the cached list");
				})
				.thenIdle(LaptopServices.DISCOVERY_TICKS)
				.thenExecute(() -> {
					check(helper, laptop(helper, DESK).services().discover().isEmpty(), "hidden now");
					server(helper, SERVER).setState(server(helper, SERVER).state().withDiscoverable(true));
					// unloaded: offline, not listed, and nothing loads it
					devices().hostUnloaded(helper.getLevel(), server(helper, SERVER));
				})
				.thenIdle(LaptopServices.DISCOVERY_TICKS + 2)
				.thenExecute(() -> {
					LaptopServices s = laptop(helper, DESK).services();
					check(helper, s.discover().isEmpty(), "an unloaded server is not listed");
					check(helper, s.availability(visible.get()) == LaptopServices.Availability.OFFLINE, "offline: " + s.availability(visible.get()));
					check(helper, devices().liveHost(visible.get()).isEmpty(), "discovery loaded nothing");
					check(helper, helper.getLevel().getChunkSource().getForceLoadedChunks().size() == forced, "no chunk forced");
					devices().queueHost(server(helper, SERVER));
					netherLevel.setBlockAndUpdate(netherPos, Blocks.AIR.defaultBlockState());
					netherLevel.setBlockAndUpdate(netherPos.below(), Blocks.AIR.defaultBlockState());
				})
				.thenWaitUntil(() -> check(helper, addressed(visible.get()), "loaded again"))
				.thenIdle(LaptopServices.DISCOVERY_TICKS + 2)
				.thenExecute(() -> {
					check(helper, laptop(helper, DESK).services().discover().stream().map(LaptopServices.Found::id).toList().equals(List.of(visible.get())),
							"listed again once loaded");
					// removed: gone
					helper.setBlock(SERVER, Blocks.AIR);
					check(helper, laptop(helper, DESK).services().availability(visible.get()) == LaptopServices.Availability.GONE, "gone once removed");
					away(owner);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ access through the app

	@GameTest(maxTicks = 3000, environment = "nextech-gametest:isolated_services_access")
	public void theServicesAppRunsTheAccessFlowOverTheNetwork(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer visitor = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<DeviceId> lab2 = new AtomicReference<>();
		AtomicReference<AppSession> mine = new AtomicReference<>();
		AtomicReference<AppSession> theirs = new AtomicReference<>();
		AtomicReference<AppSession> devicesApp = new AtomicReference<>();
		LaptopApp dm = LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
		owned(helper, DESK, NetworkContent.LAPTOP, me);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		owned(helper, LAB, NetworkContent.LAPTOP, visitor.getUUID());
		TestPower.generator(helper, SERVER.below());
		owned(helper, SERVER, NetworkContent.SERVER, me);
		owned(helper, new BlockPos(5, 1, 3), EnergyContent.BATTERY, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()) && addressed(srv.get()), "addressed"))
				.thenExecute(() -> on(helper, DESK, LAB))
				.thenWaitUntil(() -> check(helper, engine().route(lab.get(), srv.get()).reachable() && engine().route(desk.get(), srv.get()).reachable(), "routes"))
				// the owner's laptop: view without a grant
				.thenExecute(() -> {
					mine.set(new AppSession(owner, laptop(helper, DESK), ServicesApp.ID));
					services().view(mine.get());
					services().act(mine.get(), "open:" + srv.get().uuid(), Map.of());
				})
				.thenWaitUntil(shows(helper, mine, "Access view (allowed)"))
				.thenExecute(() -> {
					String page = text(services().view(mine.get()));
					check(helper, page.contains("State online") && page.contains("Services Status") && page.contains("Saved no") && page.contains("[Status]")
							&& page.contains("[Request access-]"), "owner's server page:\n" + page);
				})
				// the visitor: no access, asks, waits
				.thenExecute(() -> {
					theirs.set(new AppSession(visitor, laptop(helper, LAB), ServicesApp.ID));
					services().view(theirs.get());
					services().act(theirs.get(), "open:" + srv.get().uuid(), Map.of());
				})
				.thenWaitUntil(shows(helper, theirs, "Access no access"))
				.thenExecute(() -> {
					String page = text(services().view(theirs.get()));
					check(helper, page.contains("[Status-]") && page.contains("[Request access]"), "no access yet:\n" + page);
					services().act(theirs.get(), "status", Map.of());
					check(helper, !theirs.get().feedbackOk(), "Status is refused without access");
					services().act(theirs.get(), "save", Map.of());
					check(helper, laptop(helper, LAB).state().servers().size() == 1, "saved");
				})
				.thenIdle(12) // the page's own info request went out just now: 10 ticks between requests to one server
				.thenExecute(() -> {
					services().act(theirs.get(), "access", Map.of());
					check(helper, theirs.get().feedbackOk(), "requested: " + theirs.get().feedback());
				})
				.thenWaitUntil(shows(helper, theirs, "request pending"))
				.thenExecute(() -> {
					check(helper, server(helper, SERVER).state().access().request(lab.get().uuid()).isPresent(), "the server recorded the request");
					// the owner denies it in the Devices app
					devicesApp.set(new AppSession(owner, laptop(helper, DESK), DeviceManagerApp.ID));
					dm.act(devicesApp.get(), "open:" + srv.get().uuid(), Map.of());
					dm.act(devicesApp.get(), "srv:deny:" + lab.get().uuid(), Map.of());
					check(helper, devicesApp.get().feedbackOk(), "denied: " + devicesApp.get().feedback());
				})
				.thenIdle(12)
				.thenExecute(() -> services().act(theirs.get(), "info", Map.of()))
				.thenWaitUntil(shows(helper, theirs, "request denied or expired"))
				.thenIdle(12)
				.thenExecute(() -> services().act(theirs.get(), "access", Map.of()))
				.thenWaitUntil(shows(helper, theirs, "request pending"))
				.thenExecute(() -> {
					dm.act(devicesApp.get(), "srv:allow:" + lab.get().uuid(), Map.of());
					check(helper, devicesApp.get().feedbackOk(), "allowed: " + devicesApp.get().feedback());
				})
				.thenIdle(12)
				.thenExecute(() -> services().act(theirs.get(), "info", Map.of()))
				.thenWaitUntil(shows(helper, theirs, "Access view (allowed)"))
				.thenIdle(12)
				.thenExecute(() -> services().act(theirs.get(), "status", Map.of()))
				.thenWaitUntil(shows(helper, theirs, "Updated "))
				.thenExecute(() -> {
					String page = text(services().view(theirs.get()));
					check(helper, page.contains("page 1 of 2") && page.contains("Production ") && page.contains("Batteries 1 of 1 loaded")
							&& page.contains("Devices ") && page.contains("[Next]"), "summary:\n" + page);
					services().act(theirs.get(), "page:5", Map.of());
					check(helper, !theirs.get().feedbackOk(), "a page past the report is refused");
					services().act(theirs.get(), "page:1", Map.of());
				})
				.thenWaitUntil(shows(helper, theirs, "Battery"))
				.thenExecute(() -> {
					String page = text(services().view(theirs.get()));
					check(helper, page.contains("page 2 of 2") && page.contains("this server") && page.contains("[Next-]"), "devices:\n" + page);
					// the owner revokes it
					dm.act(devicesApp.get(), "srv:revoke:" + lab.get().uuid(), Map.of());
				})
				.thenIdle(ServicesApp.STATUS_REFRESH_TICKS)
				.thenWaitUntil(shows(helper, theirs, "No status: access revoked."))
				.thenExecute(() -> {
					check(helper, laptop(helper, LAB).services().status(srv.get()).isEmpty(), "no old status kept after a revoke");
					check(helper, laptop(helper, LAB).state().servers().size() == 1, "still saved: a saved entry is no grant");
					// a replacement laptop has a new id: nothing inherited
					helper.setBlock(LAB, Blocks.AIR);
					owned(helper, LAB, NetworkContent.LAPTOP, visitor.getUUID());
				})
				.thenWaitUntil(bound(helper, LAB, lab2))
				.thenWaitUntil(() -> check(helper, !lab2.get().equals(lab.get()) && addressed(lab2.get()), "replacement online"))
				.thenExecute(() -> {
					on(helper, LAB);
					check(helper, laptop(helper, LAB).state().servers().isEmpty(), "the replacement has no saved servers");
					theirs.set(new AppSession(visitor, laptop(helper, LAB), ServicesApp.ID));
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, LAB).services().discover().size() == 1, "listed for the replacement"))
				.thenExecute(() -> services().act(theirs.get(), "open:" + srv.get().uuid(), Map.of()))
				.thenWaitUntil(shows(helper, theirs, "Access no access"))
				.thenExecute(() -> {
					services().act(theirs.get(), "status", Map.of());
					check(helper, !theirs.get().feedbackOk(), "the replacement laptop has no access");
					away(owner, visitor);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ replies, timeouts, stale data

	private static Optional<UUID> lastRequestId(BlockPos abs) {
		List<Message> got = TestNetworkContent.received(abs).stream().filter(m -> m.channel().equals(ServerBlockEntity.SERVICE)).toList();
		return got.isEmpty() ? Optional.empty() : ServiceWire.parseRequest(got.getLast().payload().asUtf8()).id();
	}

	@GameTest(maxTicks = 2500, environment = "nextech-gametest:isolated_services_requests")
	public void repliesAreMatchedToTheirServerAndRequestAndOldDataIsStale(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos impostor = LAB;
		BlockPos abs = helper.absolutePos(impostor);
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> fake = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<AppSession> session = new AtomicReference<>();
		AtomicInteger requests = new AtomicInteger();
		StatusReport report = StatusReport.of(5, List.of(new StatusReport.Field("Server", "Impostor", StatusReport.Tone.ACCENT)), List.of(), List.of());
		TestNetworkContent.resetEndpoint(abs);
		TestNetworkContent.setServiceImpostor(abs, true);
		owned(helper, DESK, NetworkContent.LAPTOP, me);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(impostor, TestNetworkContent.TEST_ENDPOINT);
		TestPower.generator(helper, SERVER.below());
		owned(helper, SERVER, NetworkContent.SERVER, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, impostor, fake))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(fake.get()) && addressed(srv.get()) && !TestNetworkContent.endpoints(abs).isEmpty(),
						"addressed"))
				.thenExecute(() -> on(helper, DESK))
				.thenWaitUntil(() -> check(helper, engine().route(desk.get(), srv.get()).reachable() && engine().route(desk.get(), fake.get()).reachable(), "routes"))
				// two requests at once, to two devices: each reply is matched to its own sender
				.thenExecute(() -> {
					LaptopServices s = laptop(helper, DESK).services();
					check(helper, s.request(srv.get(), ServiceWire.Operation.STATUS, 0) == LaptopServices.SendResult.SENT, "to the server");
					check(helper, s.request(fake.get(), ServiceWire.Operation.STATUS, 0) == LaptopServices.SendResult.SENT, "to the impostor");
				})
				.thenWaitUntil(() -> check(helper, lastRequestId(abs).isPresent(), "the impostor got its request"))
				.thenExecute(() -> {
					NetworkEndpoint ep = TestNetworkContent.endpoints(abs).getLast();
					// a reply for another request id, then one with no valid page: neither is a status page
					ep.send(desk.get(), ServerBlockEntity.SERVICE_REPLY, MessagePayload.ofUtf8(ServiceWire.reply(UUID.randomUUID(), ServiceWire.Code.OK, "")));
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, DESK).services().last(srv.get()).flatMap(LaptopServices.Outcome::code)
						.equals(Optional.of(ServiceWire.Code.OK)) && laptop(helper, DESK).services().status(srv.get()).containsKey(0),
						"the real server's reply arrives on its own"))
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, laptop(helper, DESK).services().waiting(fake.get()), "a reply to another request id leaves it waiting");
					UUID id = lastRequestId(abs).orElseThrow();
					TestNetworkContent.endpoints(abs).getLast().send(desk.get(), ServerBlockEntity.SERVICE_REPLY,
							MessagePayload.ofUtf8("s1\n" + id + "\nok\nnot\ta\tpage"));
				})
				.thenWaitUntil(() -> check(helper, !laptop(helper, DESK).services().waiting(fake.get()), "answered"))
				.thenExecute(() -> {
					LaptopServices.Outcome o = laptop(helper, DESK).services().last(fake.get()).orElseThrow();
					check(helper, o.status().isEmpty() && o.reason().equals("the server's reply was malformed")
							&& laptop(helper, DESK).services().status(fake.get()).isEmpty(), "a malformed page is not kept: " + o);
				})
				.thenIdle(12)
				.thenExecute(() -> check(helper, laptop(helper, DESK).services().request(fake.get(), ServiceWire.Operation.STATUS, 0) == LaptopServices.SendResult.SENT,
						"asked again"))
				.thenWaitUntil(() -> check(helper, TestNetworkContent.received(abs).stream().filter(m -> m.channel().equals(ServerBlockEntity.SERVICE)).count() == 2,
						"second request"))
				.thenExecute(() -> {
					UUID id = lastRequestId(abs).orElseThrow();
					NetworkEndpoint ep = TestNetworkContent.endpoints(abs).getLast();
					String ok = ServiceWire.status(id, report.page(0).orElseThrow());
					ep.send(desk.get(), ServerBlockEntity.SERVICE_REPLY, MessagePayload.ofUtf8(ok));
					ep.send(desk.get(), ServerBlockEntity.SERVICE_REPLY, MessagePayload.ofUtf8(ok)); // repeated
				})
				.thenIdle(5)
				.thenExecute(() -> {
					LaptopServices s = laptop(helper, DESK).services();
					check(helper, s.status(fake.get()).size() == 1 && s.status(fake.get()).get(0).page().summary().getFirst().value().equals("Impostor"),
							"a valid reply is kept once");
					check(helper, s.status(srv.get()).get(0).page().summary().getFirst().value().startsWith("Server "), "the real server's page is its own");
				})
				// a late reply after a timeout changes nothing
				.thenIdle(12)
				.thenExecute(() -> {
					requests.set((int) TestNetworkContent.received(abs).stream().filter(m -> m.channel().equals(ServerBlockEntity.SERVICE)).count());
					laptop(helper, DESK).services().request(fake.get(), ServiceWire.Operation.STATUS, 0);
				})
				.thenIdle(LaptopServices.TIMEOUT_TICKS + 2)
				.thenExecute(() -> {
					LaptopServices.Outcome o = laptop(helper, DESK).services().last(fake.get()).orElseThrow();
					check(helper, o.kind() == LaptopServices.Kind.TIMED_OUT, "timed out: " + o);
					UUID id = lastRequestId(abs).orElseThrow();
					StatusReport late = StatusReport.of(9, List.of(new StatusReport.Field("Server", "Late", StatusReport.Tone.ACCENT)), List.of(), List.of());
					TestNetworkContent.endpoints(abs).getLast().send(desk.get(), ServerBlockEntity.SERVICE_REPLY,
							MessagePayload.ofUtf8(ServiceWire.status(id, late.page(0).orElseThrow())));
				})
				.thenIdle(5)
				.thenExecute(() -> {
					LaptopServices s = laptop(helper, DESK).services();
					check(helper, s.last(fake.get()).orElseThrow().kind() == LaptopServices.Kind.TIMED_OUT
							&& s.status(fake.get()).get(0).page().summary().getFirst().value().equals("Impostor"), "the late reply is ignored");
					// the app: the real server's status, then stale once it is old, then unavailable without power
					session.set(new AppSession(owner, laptop(helper, DESK), ServicesApp.ID));
					services().view(session.get());
					services().act(session.get(), "open:" + srv.get().uuid(), Map.of());
				})
				.thenWaitUntil(shows(helper, session, "Access view (allowed)"))
				.thenIdle(12)
				.thenExecute(() -> services().act(session.get(), "status", Map.of()))
				.thenWaitUntil(shows(helper, session, "Updated "))
				.thenIdle(ServicesApp.STALE_TICKS + 5)
				.thenExecute(() -> {
					String t = text(services().view(session.get())); // shows the old page, marked stale, and asks again
					check(helper, t.contains("STALE: updated 1") && t.contains("refreshing"), "old data is stale:\n" + t);
				})
				.thenWaitUntil(shows(helper, session, "Updated 0s ago"))
				.thenExecute(() -> helper.setBlock(SERVER.below(), Blocks.AIR))
				.thenWaitUntil(() -> check(helper, !engine().info(srv.get()).map(NetworkDeviceInfo::online).orElse(false), "server offline"))
				.thenExecute(() -> {
					String t = text(services().view(session.get()));
					check(helper, t.contains("STALE: updated") && t.contains("server offline (unloaded or no power)"), "unavailable:\n" + t);
					services().act(session.get(), "back", Map.of());
					String page = text(services().view(session.get()));
					check(helper, page.contains("State offline (unloaded or no power)") && page.contains("[Request access-]"), "server page:\n" + page);
					TestNetworkContent.resetEndpoint(abs);
					away(owner);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ reports

	@GameTest(maxTicks = 1500, environment = "nextech-gametest:isolated_services_reports")
	public void reportsAreSavedToTheLaptopsOwnFilesWithinTheRules(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<AppSession> session = new AtomicReference<>();
		AtomicReference<List<StoredFile>> before = new AtomicReference<>();
		owned(helper, DESK, NetworkContent.LAPTOP, me);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		TestPower.generator(helper, SERVER.below());
		owned(helper, SERVER, NetworkContent.SERVER, me);
		owned(helper, new BlockPos(5, 1, 3), EnergyContent.BATTERY, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(srv.get()), "addressed"))
				.thenExecute(() -> {
					on(helper, DESK);
					server(helper, SERVER).setState(server(helper, SERVER).state().withName("Plant"));
				})
				.thenWaitUntil(() -> check(helper, engine().route(desk.get(), srv.get()).reachable(), "route"))
				.thenExecute(() -> {
					session.set(new AppSession(owner, laptop(helper, DESK), ServicesApp.ID));
					services().view(session.get());
					services().act(session.get(), "open:" + srv.get().uuid(), Map.of());
				})
				.thenWaitUntil(shows(helper, session, "Access view (allowed)"))
				.thenExecute(() -> {
					services().act(session.get(), "save", Map.of());
					check(helper, laptop(helper, DESK).state().servers().getFirst().name().equals("Plant"), "saved under its name");
				})
				.thenIdle(12)
				.thenExecute(() -> services().act(session.get(), "status", Map.of()))
				.thenWaitUntil(shows(helper, session, "Updated "))
				.thenIdle(12)
				.thenExecute(() -> services().act(session.get(), "page:1", Map.of()))
				.thenWaitUntil(shows(helper, session, "Battery"))
				.thenExecute(() -> {
					services().act(session.get(), "report", Map.of());
					String form = text(services().view(session.get()));
					check(helper, form.contains("Saves the status received (2 pages)") && form.contains("{Save}"), "report form:\n" + form);
					services().act(session.get(), "report:save", Map.of("name", "Plant status"));
					check(helper, session.get().feedbackOk() && session.get().feedback().equals("Saved to Files as Plant status"), session.get().feedback());
					StoredFile f = laptop(helper, DESK).state().fileStore().byName("Plant status").orElseThrow();
					check(helper, f.fields().stream().anyMatch(x -> x.key().equals("server") && x.value().equals("Plant"))
							&& f.fields().stream().anyMatch(x -> x.key().equals("Batteries"))
							&& f.fields().stream().anyMatch(x -> x.key().equals("devices listed") && x.value().endsWith(" of 3"))
							&& f.fields().stream().anyMatch(x -> x.key().startsWith("device ") && x.value().startsWith("Battery")), "record: " + f.fields());
					before.set(laptop(helper, DESK).state().files());
					// the same name again: refused, nothing overwritten
					services().act(session.get(), "report", Map.of());
					services().act(session.get(), "report:save", Map.of("name", "plant STATUS"));
					check(helper, !session.get().feedbackOk() && session.get().feedback().startsWith("Not saved: "), "taken name: " + session.get().feedback());
					services().act(session.get(), "report:save", Map.of("name", "../escape"));
					check(helper, !session.get().feedbackOk(), "invalid name: " + session.get().feedback());
					check(helper, laptop(helper, DESK).state().files().equals(before.get()), "files unchanged after refusals");
					// a full disk: refused, nothing evicted
					for (int i = laptop(helper, DESK).state().fileStore().count(); i < FileStore.MAX_FILES; i++) {
						laptop(helper, DESK).createFile("filler " + i, "x");
					}
					before.set(laptop(helper, DESK).state().files());
					services().act(session.get(), "report:save", Map.of("name", "another report"));
					check(helper, !session.get().feedbackOk() && laptop(helper, DESK).state().files().equals(before.get()), "full: " + session.get().feedback());
					check(helper, server(helper, SERVER).state().name().equals("Plant"), "the server's state is untouched");
				})
				.thenExecute(() -> {
					// a server this laptop has no status of: nothing to save
					laptop(helper, DESK).switchOff("test");
					on(helper, DESK); // memory cleared: no status received
					session.set(new AppSession(owner, laptop(helper, DESK), ServicesApp.ID));
					services().act(session.get(), "open:" + srv.get().uuid(), Map.of());
					services().act(session.get(), "report:save", Map.of("name", "empty"));
					check(helper, !session.get().feedbackOk() && session.get().feedback().equals("No status received yet: nothing to save"),
							"no data: " + session.get().feedback());
					away(owner);
				})
				.thenSucceed();
	}
}
