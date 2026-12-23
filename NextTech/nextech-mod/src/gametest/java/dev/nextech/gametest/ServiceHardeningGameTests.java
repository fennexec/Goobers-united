package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.service.AccessLevel;
import dev.nextech.core.service.ControlCapability;
import dev.nextech.core.service.ControlPoint;
import dev.nextech.core.service.ServiceAccess;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.PowerSwitchBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopServices;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.content.network.ServerState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M11.4 hardening: the laptop's control path applies the player rule itself, whoever calls it (a
 * player who neither owns the laptop nor is an operator, no player, the generic request path are all
 * refused before anything is sent; the laptop's owner is not); and the integrated
 * services survive the server losing power or unloading, the target unloading, the laptop switching
 * off with a control waiting or unloading, and a route disappearing: nothing runs while unavailable,
 * nothing is loaded, grants and exposures are kept, everything works again once valid; a message for
 * another destination runs nothing.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class ServiceHardeningGameTests {
	private static final BlockPos DESK = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos LAB = new BlockPos(5, 1, 1);
	private static final BlockPos SERVER = new BlockPos(3, 1, 3);
	private static final BlockPos SWITCH = new BlockPos(1, 1, 3);
	private static final BlockPos SERVER_CELL = new BlockPos(3, 1, 2);
	private static final List<BlockPos> CELLS = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), SERVER_CELL);
	private static final UUID POINT = new UUID(0x11, 0x4);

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

	private static ServerBlockEntity server(GameTestHelper helper) {
		return helper.getBlockEntity(SERVER, ServerBlockEntity.class);
	}

	private static boolean closed(GameTestHelper helper) {
		return helper.getBlockEntity(SWITCH, PowerSwitchBlockEntity.class).switchClosed();
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static boolean online(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false);
	}

	private static boolean addressed(DeviceId id) {
		return online(id) && engine().info(id).flatMap(NetworkDeviceInfo::address).isPresent();
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static CableService cables(GameTestHelper helper) {
		return NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
	}

	private static void cell(GameTestHelper helper, BlockPos relative, boolean place) {
		BlockPos p = helper.absolutePos(relative);
		if (place) {
			check(helper, cables(helper).place(new CablePos(p.getX(), p.getY(), p.getZ()), null).done(), "cable at " + relative);
		} else {
			cables(helper).remove(new CablePos(p.getX(), p.getY(), p.getZ()));
		}
	}

	private static void on(GameTestHelper helper, BlockPos... laptops) {
		for (BlockPos p : laptops) {
			laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
			check(helper, laptop(helper, p).switchOn(), "laptop at " + p + " on");
		}
	}

	private static void away(ServerPlayer... players) {
		for (ServerPlayer p : players) {
			p.setPos(p.getX() + 5000, p.getY(), p.getZ());
		}
	}

	/** Desk (owner), router, lab (visitor) with a CONTROL grant, server with its switch exposed. */
	private static void layout(GameTestHelper helper, UUID me, UUID visitor) {
		owned(helper, DESK, NetworkContent.LAPTOP, me);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		owned(helper, LAB, NetworkContent.LAPTOP, visitor);
		TestPower.generator(helper, SERVER.below());
		owned(helper, SERVER, NetworkContent.SERVER, me);
		owned(helper, SWITCH, EnergyContent.POWER_SWITCH, me);
	}

	private static Runnable setup(GameTestHelper helper, AtomicReference<DeviceId> lab, AtomicReference<DeviceId> sw) {
		return () -> {
			CELLS.forEach(c -> cell(helper, c, true));
			ServiceAccess access = ServiceAccess.load(List.of(new ServiceAccess.Grant(lab.get().uuid(), "lab", AccessLevel.CONTROL)), List.of());
			server(helper).setState(server(helper).state().withAccess(access)
					.withControls(List.of(new ControlPoint(POINT, sw.get().uuid(), ControlCapability.SWITCH, "Power Switch"))));
		};
	}

	/** Sends a control from the lab laptop as its owner and remembers the outcome it replaces. */
	private static Runnable send(GameTestHelper helper, ServerPlayer player, AtomicReference<DeviceId> srv, String value,
			AtomicReference<Optional<LaptopServices.Outcome>> before, AtomicReference<LaptopServices.SendResult> sent) {
		return () -> {
			LaptopServices s = laptop(helper, LAB).services();
			before.set(s.last(srv.get()));
			sent.set(s.control(player, srv.get(), POINT, value, "test " + value));
		};
	}

	private static Runnable ended(GameTestHelper helper, AtomicReference<DeviceId> srv, AtomicReference<Optional<LaptopServices.Outcome>> before,
			AtomicReference<LaptopServices.SendResult> sent, Optional<ServiceWire.Code> code) {
		return () -> {
			if (sent.get() != LaptopServices.SendResult.SENT) {
				check(helper, code.isEmpty(), "not sent (" + sent.get() + ") but " + code + " expected");
				return; // refused by the network at once
			}
			Optional<LaptopServices.Outcome> o = laptop(helper, LAB).services().last(srv.get());
			check(helper, o.isPresent() && !o.equals(before.get()), "no outcome yet");
			check(helper, code.isPresent() ? o.get().code().equals(code) : o.get().kind() != LaptopServices.Kind.REPLY, "expected " + code + ": " + o.get());
		};
	}

	// ------------------------------------------------------------------ the player rule at the laptop's send path

	@GameTest(maxTicks = 1500, environment = "nextech-gametest:isolated_service_player_rule")
	public void theLaptopsControlPathAppliesThePlayerRuleWhoeverCallsIt(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer visitor = helper.makeMockServerPlayerInLevel();
		ServerPlayer guest = helper.makeMockServerPlayerInLevel();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<DeviceId> sw = new AtomicReference<>();
		AtomicReference<Optional<LaptopServices.Outcome>> before = new AtomicReference<>();
		AtomicReference<LaptopServices.SendResult> sent = new AtomicReference<>();
		AtomicLong done = new AtomicLong();
		layout(helper, owner.getUUID(), visitor.getUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenWaitUntil(bound(helper, SWITCH, sw))
				.thenExecute(setup(helper, lab, sw))
				.thenWaitUntil(() -> check(helper, addressed(lab.get()) && addressed(srv.get()) && engine().route(lab.get(), srv.get()).reachable(), "routed"))
				.thenExecute(() -> {
					on(helper, LAB);
					LaptopServices s = laptop(helper, LAB).services();
					done.set(server(helper).controlsDone());
					// whoever calls the laptop's control path: refused before anything is sent
					check(helper, s.control(guest, srv.get(), POINT, "on", "x") == LaptopServices.SendResult.NOT_ALLOWED, "a guest (not owner, not operator)");
					check(helper, s.control(owner, srv.get(), POINT, "on", "x") == LaptopServices.SendResult.NOT_ALLOWED,
							"the server's owner is not this laptop's owner");
					check(helper, s.control(null, srv.get(), POINT, "on", "x") == LaptopServices.SendResult.NOT_ALLOWED, "no player");
					check(helper, s.request(srv.get(), ServiceWire.Operation.CONTROL, 0) == LaptopServices.SendResult.NOT_ALLOWED,
							"the generic request path cannot send a control");
					check(helper, !s.waiting(srv.get()), "nothing was sent");
				})
				.thenIdle(5)
				.thenExecute(() -> check(helper, server(helper).controlsDone() == done.get() && !closed(helper), "nothing ran"))
				// the laptop's owner may
				.thenExecute(send(helper, visitor, srv, "on", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.OK)))
				.thenExecute(() -> {
					check(helper, sent.get() == LaptopServices.SendResult.SENT && closed(helper), "the owner of the laptop controls");
					// (an operator may too: a GameTest mock player cannot be made one, so the client GameTest's controlsApp scene shows it)
					check(helper, laptop(helper, LAB).services().control(guest, srv.get(), POINT, "off", "x") == LaptopServices.SendResult.NOT_ALLOWED,
							"checked again on the next request: still refused");
					away(owner, visitor, guest);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ lifecycle

	private static void deliver(GameTestHelper helper, DeviceId from, DeviceId to, String text) {
		Message m = new Message(1, from, engine().info(from).flatMap(NetworkDeviceInfo::address).orElseThrow(), to,
				engine().info(from).flatMap(NetworkDeviceInfo::address).orElseThrow(), ServerBlockEntity.SERVICE, MessagePayload.ofUtf8(text),
				helper.getLevel().getGameTime());
		server(helper).capabilities().get(NexTechCapabilities.MESSAGE_RECEIVER).orElseThrow().handlers().get(ServerBlockEntity.SERVICE).receive(m);
	}

	@GameTest(maxTicks = 4000, environment = "nextech-gametest:isolated_service_lifecycle")
	public void servicesSurvivePowerLossUnloadsRouteLossAndLaptopRestarts(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer visitor = helper.makeMockServerPlayerInLevel();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<DeviceId> sw = new AtomicReference<>();
		AtomicReference<Optional<LaptopServices.Outcome>> before = new AtomicReference<>();
		AtomicReference<LaptopServices.SendResult> sent = new AtomicReference<>();
		AtomicReference<ServerState> configured = new AtomicReference<>();
		AtomicLong done = new AtomicLong();
		int forced = helper.getLevel().getChunkSource().getForceLoadedChunks().size();
		layout(helper, owner.getUUID(), visitor.getUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenWaitUntil(bound(helper, SWITCH, sw))
				.thenExecute(setup(helper, lab, sw))
				.thenWaitUntil(() -> check(helper, addressed(lab.get()) && addressed(srv.get()) && engine().route(lab.get(), srv.get()).reachable(), "routed"))
				.thenExecute(() -> {
					on(helper, LAB);
					configured.set(server(helper).state());
				})
				.thenExecute(send(helper, visitor, srv, "on", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.OK)))
				// 1. the server loses power: offline at once in the laptop's view, nothing answered, settings kept; back with power
				.thenExecute(() -> helper.setBlock(SERVER.below(), Blocks.AIR))
				.thenWaitUntil(() -> check(helper, !online(srv.get()), "server offline"))
				.thenExecute(() -> check(helper, laptop(helper, LAB).services().availability(srv.get()) == LaptopServices.Availability.OFFLINE,
						"the laptop sees it offline at once (no stale reachability)"))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "off", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.empty()))
				.thenExecute(() -> {
					check(helper, closed(helper) && server(helper).state().equals(configured.get()), "nothing ran, grants and exposures kept");
					TestPower.generator(helper, SERVER.below());
				})
				.thenWaitUntil(() -> check(helper, addressed(srv.get()) && engine().route(lab.get(), srv.get()).reachable(), "server back"))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "off", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.OK)))
				.thenExecute(() -> check(helper, !closed(helper), "works again after power returns"))
				// 2. the server's chunk unloads (dormant) and loads again: nothing answered meanwhile, settings kept
				.thenExecute(() -> devices().hostUnloaded(helper.getLevel(), server(helper)))
				.thenWaitUntil(() -> check(helper, !online(srv.get()), "server dormant"))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "on", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.empty()))
				.thenExecute(() -> {
					check(helper, !closed(helper) && devices().states().get(srv.get(), ServerState.SPEC).equals(configured.get()), "nothing ran; state kept");
					check(helper, helper.getLevel().getChunkSource().getForceLoadedChunks().size() == forced, "nothing force-loaded");
					devices().queueHost(server(helper));
				})
				.thenWaitUntil(() -> check(helper, addressed(srv.get()) && engine().route(lab.get(), srv.get()).reachable(), "server loaded again"))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "on", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.OK)))
				.thenExecute(() -> check(helper, closed(helper) && server(helper).state().equals(configured.get()), "works again, same grants and exposures"))
				// 3. the exposed target unloads: refused as unavailable; loaded again: usable
				.thenExecute(() -> devices().hostUnloaded(helper.getLevel(), helper.getBlockEntity(SWITCH, DeviceHostBlockEntity.class)))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "off", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.TARGET_UNAVAILABLE)))
				.thenExecute(() -> devices().queueHost(helper.getBlockEntity(SWITCH, DeviceHostBlockEntity.class)))
				.thenWaitUntil(() -> check(helper, devices().liveHost(sw.get()).isPresent(), "switch loaded again"))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "off", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.OK)))
				.thenExecute(() -> check(helper, !closed(helper), "the reloaded target is usable again"))
				// 4. the laptop switches off with a control waiting: its memory is dropped, the late reply changes nothing
				.thenIdle(22)
				.thenExecute(() -> {
					done.set(server(helper).controlsDone());
					LaptopServices s = laptop(helper, LAB).services();
					check(helper, s.control(visitor, srv.get(), POINT, "on", "x") == LaptopServices.SendResult.SENT, "sent");
					laptop(helper, LAB).switchOff("test");
					check(helper, !s.waiting(srv.get()) && s.last(srv.get()).isEmpty() && s.lastControl(srv.get()).isEmpty(), "nothing remembered when off");
				})
				.thenIdle(10)
				.thenExecute(() -> {
					// the operation may have run (it was sent); the reply to a laptop that is off is dropped
					check(helper, laptop(helper, LAB).services().last(srv.get()).isEmpty(), "the reply to a laptop that is off is dropped");
					check(helper, server(helper).controlsDone() <= done.get() + 1, "it ran at most once");
					on(helper, LAB);
				})
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "off", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.OK)))
				// 5. the laptop unloads and loads again: same id, same grant
				.thenExecute(() -> devices().hostUnloaded(helper.getLevel(), laptop(helper, LAB)))
				.thenIdle(5)
				.thenExecute(() -> devices().queueHost(laptop(helper, LAB)))
				.thenWaitUntil(() -> check(helper, addressed(lab.get()) && engine().route(lab.get(), srv.get()).reachable(), "laptop back on the network"))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "on", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.OK)))
				.thenExecute(() -> check(helper, closed(helper) && laptop(helper, LAB).deviceId().equals(Optional.of(lab.get())), "the same laptop, its grant kept"))
				// 6. the route disappears and returns
				.thenExecute(() -> cell(helper, SERVER_CELL, false))
				.thenWaitUntil(() -> check(helper, !engine().route(lab.get(), srv.get()).reachable(), "route gone"))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "off", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.empty()))
				.thenExecute(() -> {
					check(helper, closed(helper), "nothing ran without a route");
					cell(helper, SERVER_CELL, true);
				})
				.thenWaitUntil(() -> check(helper, addressed(srv.get()) && engine().route(lab.get(), srv.get()).reachable(), "route back"))
				.thenIdle(22)
				.thenExecute(send(helper, visitor, srv, "off", before, sent))
				.thenWaitUntil(ended(helper, srv, before, sent, Optional.of(ServiceWire.Code.OK)))
				// 7. a message for another destination runs nothing at this server
				.thenIdle(22)
				.thenExecute(() -> {
					done.set(server(helper).controlsDone());
					deliver(helper, lab.get(), lab.get(), ServiceWire.control(UUID.randomUUID(), POINT, "on"));
					check(helper, server(helper).controlsDone() == done.get() && !closed(helper), "a message addressed elsewhere runs nothing");
					away(owner, visitor);
				})
				.thenSucceed();
	}
}
