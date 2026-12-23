package dev.nextech.mod.content.network;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageReceiver;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.core.service.AccessLevel;
import dev.nextech.core.service.RequestLimiter;
import dev.nextech.core.service.ServiceAccess;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.core.service.StatusReport;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.service.ServerStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * A server (M11): hosts the Status service for its owner's devices within {@link dev.nextech.mod.laptop.Site#RADIUS}
 * blocks, answering laptops over the network on {@link #SERVICE} / {@link #SERVICE_REPLY}
 * ({@link ServiceWire}). It works without a laptop, needs grid power, and keeps no world state in
 * the block entity: its settings and access table are its device state ({@link ServerState}), its
 * request limits and report cache are memory only.
 *
 * <p>Every request is checked here, in this order, and nothing earlier is trusted:
 * <ol>
 *   <li>the server is loaded, powered and is the message's destination (a dormant or unpowered server
 *       is offline on the network, and its handler finds no live host anyway);</li>
 *   <li>the sender's rate and the tick's answer budget ({@link RequestLimiter}), before decoding;</li>
 *   <li>the request decodes ({@link ServiceWire#parseRequest}, bounded);</li>
 *   <li>the server has an owner (an unowned one, such as a copy made by a command, serves nothing);</li>
 *   <li>the sender, as the network engine authenticates it, is a laptop in the device registry;</li>
 *   <li>its access now: its grant, or VIEW if the registry records it as the server owner's laptop.</li>
 * </ol>
 */
public final class ServerBlockEntity extends NetworkBlockEntity {
	/** Service request channel (laptop to server). */
	public static final NamespacedId SERVICE = NamespacedId.of("nextech", "service");
	/** Service reply channel (server to laptop). */
	public static final NamespacedId SERVICE_REPLY = NamespacedId.of("nextech", "service_reply");
	/** How long a Status report is reused, ticks: a report is taken at most this often, and only when asked. */
	public static final int SNAPSHOT_TICKS = 20;
	/** The services a server hosts (M11.2 info replies, discovery). */
	public static final String SERVICES = "Status, Control";

	private static final Map<NamespacedId, MessageHandler> HANDLERS = Map.of(SERVICE, message -> at(message).ifPresent(s -> s.onRequest(message)));
	private static final MessageReceiver RECEIVER = () -> HANDLERS;

	private @Nullable NetworkEndpoint endpoint;
	private final RequestLimiter limiter = new RequestLimiter();
	/** M11.3: control operation limits and the replies of recent control requests (memory only: a restart replays nothing). */
	private final dev.nextech.core.service.ControlLimiter controlLimiter = new dev.nextech.core.service.ControlLimiter();
	private long controlsDone;
	private @Nullable StatusReport report;
	private long reportTick;
	/** Counters since loading (memory only; tests and the status line). */
	private long answered;
	private long dropped;
	private long snapshots;

	public ServerBlockEntity(BlockPos pos, BlockState state) {
		super(NetworkContent.SERVER_BLOCK_ENTITY, pos, state);
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		super.buildCapabilities(builder);
		builder.add(NexTechCapabilities.MESSAGE_RECEIVER, RECEIVER);
		builder.add(NexTechCapabilities.NETWORK_SENDER, attached -> this.endpoint = attached);
	}

	private static Optional<ServerBlockEntity> at(Message message) {
		return NexTechRuntime.devices().flatMap(d -> d.liveHost(message.destination()))
				.filter(ServerBlockEntity.class::isInstance).map(ServerBlockEntity.class::cast);
	}

	private Optional<NetworkEndpoint> endpoint() {
		return Optional.ofNullable(endpoint).filter(NetworkEndpoint::isValid);
	}

	// ------------------------------------------------------------------ settings

	/** @return its settings (the defaults until it is bound) */
	public ServerState state() {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceId> id = deviceId();
		if (devices.isEmpty() || id.isEmpty()) {
			return ServerState.DEFAULT;
		}
		return devices.get().states().get(id.get(), ServerState.SPEC);
	}

	/**
	 * Replaces its settings.
	 *
	 * @param state the settings
	 * @return whether they were stored
	 */
	public boolean setState(ServerState state) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceId> id = deviceId();
		if (devices.isEmpty() || id.isEmpty()) {
			return false;
		}
		devices.get().states().put(id.get(), ServerState.SPEC, state);
		return true;
	}

	/** @return its name, or "Server" and the start of its id */
	public String displayName() {
		String name = state().name();
		if (!name.isEmpty()) {
			return name;
		}
		return "Server " + deviceId().map(id -> id.uuid().toString().substring(0, 8)).orElse("");
	}

	/** @return its owner by the device registry (empty: it serves nothing) */
	public Optional<UUID> owner() {
		Optional<DeviceId> id = deviceId();
		return id.isEmpty() ? Optional.empty() : NexTechRuntime.devices().flatMap(d -> d.find(id.get())).flatMap(DeviceInfo::owner);
	}

	// ------------------------------------------------------------------ requests

	/** Handles one request (NETWORK phase): checks it and sends at most one reply. */
	void onRequest(Message message) {
		Optional<NetworkEndpoint> ep = endpoint();
		if (level == null || isRemoved() || !hasPower() || ep.isEmpty() || deviceId().filter(message.destination()::equals).isEmpty()) {
			return; // not serving: no answer
		}
		long now = level.getGameTime();
		if (limiter.admit(message.source().uuid(), now) != RequestLimiter.Decision.ACCEPT) {
			dropped++;
			return;
		}
		ServiceWire.ParsedRequest parsed = ServiceWire.parseRequest(message.payload().asUtf8());
		String reply;
		if (parsed.request().isEmpty()) {
			if (parsed.id().isEmpty()) {
				dropped++;
				return; // nothing to answer to
			}
			reply = ServiceWire.reply(parsed.id().get(), ServiceWire.Code.BAD, parsed.problem());
		} else {
			reply = answer(message.source(), parsed.request().get(), now);
		}
		answered++;
		ep.get().send(message.source(), SERVICE_REPLY, MessagePayload.ofUtf8(reply));
	}

	/**
	 * The answer to a valid request from an authenticated sender.
	 *
	 * @param source  the sender, as the network engine authenticated it
	 * @param request the request
	 * @param now     game time
	 * @return the reply message
	 */
	private String answer(DeviceId source, ServiceWire.Request request, long now) {
		UUID id = request.id();
		Optional<UUID> owner = owner();
		if (owner.isEmpty()) {
			return ServiceWire.reply(id, ServiceWire.Code.UNAVAILABLE, "this server has no owner");
		}
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceInfo> sender = devices.flatMap(d -> d.find(source));
		if (sender.isEmpty() || !sender.get().typeId().equals(NetworkKind.LAPTOP.type().id())) {
			return ServiceWire.reply(id, ServiceWire.Code.DENIED, "only laptops can use services");
		}
		boolean ownersLaptop = sender.get().owner().equals(owner);
		ServerState state = state();
		ServiceAccess access = state.access();
		AccessLevel allowed = access.level(source.uuid(), ownersLaptop);
		return switch (request.operation()) {
			case ACCESS -> {
				String name = devices.flatMap(d -> d.liveHost(source)).filter(LaptopBlockEntity.class::isInstance)
						.map(h -> ((LaptopBlockEntity) h).hostname()).orElse("Laptop");
				ServiceAccess.Change<ServiceAccess.RequestResult> change = access.ask(source.uuid(), name, ownersLaptop, now);
				if (!change.access().equals(access)) {
					setState(state.withAccess(change.access()));
				}
				yield switch (change.result()) {
					case ALREADY_GRANTED -> ServiceWire.reply(id, ServiceWire.Code.GRANTED, "");
					case RECORDED, ALREADY_PENDING -> ServiceWire.reply(id, ServiceWire.Code.PENDING, "waiting for the owner");
					case FULL -> ServiceWire.reply(id, ServiceWire.Code.FULL, "too many requests are waiting");
				};
			}
			case INFO -> {
				// only the asker's own access: never who else is allowed or waiting
				ServiceWire.Access mine = allowed == AccessLevel.CONTROL ? ServiceWire.Access.CONTROL : allowed == AccessLevel.VIEW
						? ServiceWire.Access.VIEW : access.expire(now).request(source.uuid()).isPresent() ? ServiceWire.Access.PENDING : ServiceWire.Access.NONE;
				yield ServiceWire.info(id, new ServiceWire.Info(displayName(), SERVICES, mine));
			}
			case CONTROLS -> {
				if (!allowed.allows(AccessLevel.CONTROL)) {
					yield ServiceWire.reply(id, ServiceWire.Code.DENIED, "controls need control access");
				}
				yield ServiceWire.controls(id, dev.nextech.mod.service.ServerControls.list(this));
			}
			case CONTROL -> control(source, request, allowed, now);
			case STATUS -> {
				if (!allowed.allows(AccessLevel.VIEW)) {
					yield ServiceWire.reply(id, ServiceWire.Code.DENIED, "no access: ask the owner");
				}
				Optional<StatusReport.Page> page = report(now).page(request.page());
				yield page.isEmpty() ? ServiceWire.reply(id, ServiceWire.Code.BAD, "no such page") : ServiceWire.status(id, page.get());
			}
		};
	}

	/**
	 * One control operation (M11.3), checked in this order: a repeat of a request already answered
	 * gets that answer again (and nothing runs twice); the laptop's grant now is CONTROL; the point is
	 * exposed now; the value is one its capability accepts; the control limits; then the target and
	 * the operation ({@link dev.nextech.mod.service.ServerControls#execute}).
	 */
	private String control(DeviceId source, ServiceWire.Request request, AccessLevel allowed, long now) {
		UUID id = request.id();
		Optional<String> repeated = controlLimiter.repeated(source.uuid(), id);
		if (repeated.isPresent()) {
			return repeated.get();
		}
		String reply;
		Optional<dev.nextech.core.service.ControlPoint> point = request.point()
				.flatMap(p -> dev.nextech.core.service.ControlPoint.find(state().controls(), p));
		if (!allowed.allows(AccessLevel.CONTROL)) {
			reply = ServiceWire.reply(id, ServiceWire.Code.DENIED, allowed == AccessLevel.VIEW ? "this laptop has view access only" : "no access: ask the owner");
		} else if (point.isEmpty()) {
			reply = ServiceWire.reply(id, ServiceWire.Code.NOT_EXPOSED, "that control is not exposed");
		} else if (!point.get().capability().accepts(request.value())) {
			reply = ServiceWire.reply(id, ServiceWire.Code.UNSUPPORTED, "not a value of " + point.get().capability().label());
		} else if (!controlLimiter.admit(source.uuid(), now)) {
			reply = ServiceWire.reply(id, ServiceWire.Code.RATE_LIMITED, "too many control requests: try again shortly");
		} else {
			dev.nextech.mod.service.ServerControls.Result r = dev.nextech.mod.service.ServerControls.execute(this, point.get(), request.value());
			if (r.code() == ServiceWire.Code.OK) {
				controlsDone++;
				report = null; // the next status shows the change
			}
			reply = ServiceWire.reply(id, r.code(), r.text());
		}
		controlLimiter.answered(source.uuid(), id, reply);
		return reply;
	}

	/** @return control operations carried out since it was loaded (tests) */
	public long controlsDone() {
		return controlsDone;
	}

	/** The Status report, taken again when older than {@link #SNAPSHOT_TICKS}. */
	private StatusReport report(long now) {
		if (report == null || now < reportTick || now - reportTick >= SNAPSHOT_TICKS) {
			report = ServerStatus.build(this, now);
			reportTick = now;
			snapshots++;
		}
		return report;
	}

	/** @return requests answered since it was loaded */
	public long answered() {
		return answered;
	}

	/** @return requests dropped unanswered since it was loaded (limits, unreadable) */
	public long dropped() {
		return dropped;
	}

	/** @return Status reports taken since it was loaded */
	public long snapshots() {
		return snapshots;
	}

	@Override
	public void describe(BiConsumer<String, String> sink) {
		super.describe(sink);
		ServerState state = state();
		sink.accept("name", displayName());
		sink.accept("services", SERVICES);
		sink.accept("listed", state.discoverable() ? "yes" : "no (hidden)");
		sink.accept("controls", state.controls().size() + " exposed");
		sink.accept("access", state.grants().size() + " laptop(s) granted, " + state.requests().size() + " waiting"
				+ (owner().isEmpty() ? " (no owner: serves nothing)" : ""));
	}
}
