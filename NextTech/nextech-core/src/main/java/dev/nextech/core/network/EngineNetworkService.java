package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.MessageLimits;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkInfo;
import dev.nextech.api.network.NetworkService;
import dev.nextech.api.network.RouteInfo;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * The read-only {@link NetworkService} over one engine (M5.2). Every call checks the thread, then
 * that the server's network is still running.
 */
public final class EngineNetworkService implements NetworkService {
	private final NetworkEngine engine;
	private final BooleanSupplier serverThread;
	private final BooleanSupplier closed;

	/**
	 * Creates the service.
	 *
	 * @param engine       the engine
	 * @param serverThread whether the caller is on the server thread
	 * @param closed       whether the server's network has stopped
	 */
	public EngineNetworkService(NetworkEngine engine, BooleanSupplier serverThread, BooleanSupplier closed) {
		this.engine = Objects.requireNonNull(engine, "engine");
		this.serverThread = Objects.requireNonNull(serverThread, "serverThread");
		this.closed = Objects.requireNonNull(closed, "closed");
	}

	private void check() {
		if (!serverThread.getAsBoolean()) {
			throw new IllegalStateException("the NexTech network service must be used on the server thread");
		}
		if (closed.getAsBoolean()) {
			throw new IllegalStateException("the server's network has stopped");
		}
	}

	@Override
	public Optional<NetworkDeviceInfo> device(DeviceId id) {
		check();
		return engine.info(Objects.requireNonNull(id, "id"));
	}

	@Override
	public boolean isOnline(DeviceId id) {
		check();
		return engine.info(Objects.requireNonNull(id, "id")).map(NetworkDeviceInfo::online).orElse(false);
	}

	@Override
	public Optional<NetworkInfo> networkOf(DeviceId id) {
		check();
		return engine.networkOf(Objects.requireNonNull(id, "id"));
	}

	@Override
	public RouteInfo route(DeviceId from, DeviceId to) {
		check();
		return engine.route(Objects.requireNonNull(from, "from"), Objects.requireNonNull(to, "to"));
	}

	@Override
	public RouteInfo route(DeviceId from, Ipv4Address to) {
		check();
		return engine.route(Objects.requireNonNull(from, "from"), Objects.requireNonNull(to, "to"));
	}

	@Override
	public MessageLimits messageLimits() {
		check();
		return engine.messageLimits();
	}
}
