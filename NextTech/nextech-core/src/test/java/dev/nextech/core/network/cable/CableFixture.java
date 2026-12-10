package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.network.NetworkEngine;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Shared world, engine and meter for cable tests. */
abstract class CableFixture {
	static final int Y = 64;

	final TestCableWorld world = new TestCableWorld();
	final NetworkEngine engine = new NetworkEngine();
	final WorkMeter meter = new WorkMeter();

	static CablePos at(int x, int z) {
		return new CablePos(x, Y, z);
	}

	static CablePos at(int x, int y, int z) {
		return new CablePos(x, y, z);
	}

	/** A live endpoint with one wired interface on every face, registered online. */
	DeviceId endpoint(int n, CablePos pos) {
		DeviceId id = world.device(n, pos);
		assertEquals(NetworkConfigResult.OK, engine.register(id, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired())));
		assertEquals(NetworkConfigResult.OK, engine.setOnline(id, true));
		return id;
	}

	/** A live bridge with {@code ports} wired interfaces and an explicit face table. */
	DeviceId bridge(int n, CablePos pos, int ports, int... table) {
		DeviceId id = world.device(TestCableWorld.id(n), pos, table);
		InterfaceSpec[] specs = new InterfaceSpec[ports];
		Arrays.fill(specs, InterfaceSpec.wired());
		assertEquals(NetworkConfigResult.OK, engine.register(id, NetworkRole.BRIDGE, List.of(specs)));
		assertEquals(NetworkConfigResult.OK, engine.setOnline(id, true));
		return id;
	}

	static int[] table(int down, int up, int north, int south, int west, int east) {
		return new int[] {down, up, north, south, west, east};
	}

	static InterfaceRef port(DeviceId id) {
		return new InterfaceRef(id, 0);
	}

	static InterfaceRef port(DeviceId id, int index) {
		return new InterfaceRef(id, index);
	}

	CableView view() {
		return new CableView(world, meter);
	}

	MeteredLinks links() {
		return new MeteredLinks(new EngineCableLinks(engine), meter);
	}

	CableObservation trace(InterfaceRef port) {
		meter.beginOperation();
		CableObservation result = new CableTracer(view(), links()).trace(port);
		meter.endOperation();
		return result;
	}

	CableEditor editor() {
		return new CableEditor(view());
	}
}
