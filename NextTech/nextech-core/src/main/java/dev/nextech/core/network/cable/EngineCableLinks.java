package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.NetworkSnapshot;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link CableLinkOps} over the M4 engine's public methods, unchanged.
 *
 * <p>Reads use {@link NetworkEngine#interfaceInfo}, which for a wired interface copies at most one
 * link. The engine has no read of one cable's enabled flag, so {@link #linkEnabled} derives it: a
 * cable listed among the active links is enabled; otherwise (an end is offline or down) the flag is
 * read from one {@link NetworkEngine#snapshot()}, cached until the next mutation made through this
 * object. That costs O(configuration) and happens only when a replacement removes a cable that is not
 * active (TESTING.md §7.6 measures it).
 */
public final class EngineCableLinks implements CableLinkOps {
	private final NetworkEngine engine;
	private Map<InterfaceRef, Boolean> flags;
	private int snapshots;

	/**
	 * Creates the adapter.
	 *
	 * @param engine the engine
	 */
	public EngineCableLinks(NetworkEngine engine) {
		this.engine = Objects.requireNonNull(engine, "engine");
	}

	@Override
	public boolean registered(DeviceId device) {
		return engine.isRegistered(device);
	}

	@Override
	public boolean isWired(InterfaceRef ref) {
		return engine.interfaceInfo(ref).map(i -> i.kind() == InterfaceKind.WIRED).orElse(false);
	}

	@Override
	public Optional<InterfaceRef> linkOf(InterfaceRef ref) {
		Optional<InterfaceInfo> info = engine.interfaceInfo(ref);
		if (info.isEmpty() || info.get().kind() != InterfaceKind.WIRED) {
			return Optional.empty();
		}
		List<InterfaceRef> links = info.get().links();
		return links.isEmpty() ? Optional.empty() : Optional.of(links.get(0));
	}

	@Override
	public boolean linkEnabled(InterfaceRef ref) {
		Optional<InterfaceInfo> info = engine.interfaceInfo(ref);
		if (info.isPresent() && !info.get().activeLinks().isEmpty()) {
			return true; // an active wired link is an enabled one
		}
		if (flags == null) {
			snapshots++;
			flags = new HashMap<>();
			for (NetworkSnapshot.WiredEntry entry : engine.snapshot().wired()) {
				flags.put(entry.a(), entry.enabled());
				flags.put(entry.b(), entry.enabled());
			}
		}
		Boolean flag = flags.get(ref);
		if (flag == null) {
			throw new IllegalStateException("no cable on " + ref);
		}
		return flag;
	}

	@Override
	public NetworkConfigResult connect(InterfaceRef a, InterfaceRef b) {
		flags = null;
		return engine.connect(a, b);
	}

	@Override
	public NetworkConfigResult disconnect(InterfaceRef ref) {
		flags = null;
		return engine.disconnect(ref);
	}

	@Override
	public NetworkConfigResult setConnectionEnabled(InterfaceRef ref, boolean enabled) {
		flags = null;
		return engine.setConnectionEnabled(ref, enabled);
	}

	/** @return how many snapshots {@link #linkEnabled} has taken */
	public int snapshotsTaken() {
		return snapshots;
	}
}
