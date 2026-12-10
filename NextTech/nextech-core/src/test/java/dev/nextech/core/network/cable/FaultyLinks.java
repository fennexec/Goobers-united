package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkConfigResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntPredicate;

/** Wraps real engine operations and injects failures into chosen mutations (counted from 0). */
final class FaultyLinks implements CableLinkOps {
	private final CableLinkOps real;
	final List<String> mutations = new ArrayList<>();
	IntPredicate failAt = i -> false;
	IntPredicate throwAt = i -> false;
	int count;

	FaultyLinks(CableLinkOps real) {
		this.real = real;
	}

	private boolean fail(String what) {
		int i = count++;
		mutations.add(what);
		if (throwAt.test(i)) {
			throw new IllegalStateException("injected throw at mutation " + i);
		}
		return failAt.test(i);
	}

	@Override
	public boolean registered(DeviceId device) {
		return real.registered(device);
	}

	@Override
	public boolean isWired(InterfaceRef ref) {
		return real.isWired(ref);
	}

	@Override
	public Optional<InterfaceRef> linkOf(InterfaceRef ref) {
		return real.linkOf(ref);
	}

	@Override
	public boolean linkEnabled(InterfaceRef ref) {
		return real.linkEnabled(ref);
	}

	@Override
	public NetworkConfigResult connect(InterfaceRef a, InterfaceRef b) {
		return fail("connect " + a + " " + b) ? NetworkConfigResult.ALREADY_CONNECTED : real.connect(a, b);
	}

	@Override
	public NetworkConfigResult disconnect(InterfaceRef ref) {
		return fail("disconnect " + ref) ? NetworkConfigResult.NOT_CONNECTED : real.disconnect(ref);
	}

	@Override
	public NetworkConfigResult setConnectionEnabled(InterfaceRef ref, boolean enabled) {
		return fail("enable " + ref + " " + enabled) ? NetworkConfigResult.NOT_CONNECTED : real.setConnectionEnabled(ref, enabled);
	}
}
