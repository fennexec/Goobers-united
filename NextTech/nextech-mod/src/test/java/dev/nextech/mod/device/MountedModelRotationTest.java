package dev.nextech.mod.device;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.nextech.core.device.DeviceOrientation;
import dev.nextech.core.device.DeviceOrientation.Mount;
import dev.nextech.core.network.cable.CableFace;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The block states of the mounted devices (H3) turn their models exactly as {@link DeviceOrientation}
 * turns their ports: no visual rotation without the same functional rotation. Each variant's model
 * rotation (vanilla: x first, then y; x = 90 takes up to north, y = 90 takes north to east) is
 * applied to the six faces of the model's frame and compared with the orientation of that state.
 */
class MountedModelRotationTest {
	private static final Map<String, List<String>> MOUNTS = Map.of(
			"router", List.of("floor", "wall", "ceiling"),
			"network_switch", List.of("floor", "wall", "ceiling"),
			"access_point", List.of("floor", "wall", "ceiling"),
			"presence_sensor", List.of("floor", "wall", "ceiling"),
			"terminal", List.of("floor", "wall"),
			"circuit_breaker", List.of("floor", "wall"),
			"power_switch", List.of("floor", "wall"));
	private static final List<String> FACINGS = List.of("north", "east", "south", "west");

	private static JsonObject blockstate(String name) throws Exception {
		try (InputStream in = MountedModelRotationTest.class.getResourceAsStream("/assets/nextech/blockstates/" + name + ".json")) {
			assertNotNull(in, name);
			return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}

	private static CableFace rotateX(CableFace f, int degrees) {
		for (int i = 0; i < degrees / 90; i++) {
			f = switch (f) {
				case UP -> CableFace.NORTH;
				case NORTH -> CableFace.DOWN;
				case DOWN -> CableFace.SOUTH;
				case SOUTH -> CableFace.UP;
				default -> f;
			};
		}
		return f;
	}

	private static CableFace rotateY(CableFace f, int degrees) {
		for (int i = 0; i < degrees / 90; i++) {
			f = switch (f) {
				case NORTH -> CableFace.EAST;
				case EAST -> CableFace.SOUTH;
				case SOUTH -> CableFace.WEST;
				case WEST -> CableFace.NORTH;
				default -> f;
			};
		}
		return f;
	}

	@Test
	void everyVariantTurnsItsModelAsTheOrientationTurnsPorts() throws Exception {
		for (Map.Entry<String, List<String>> device : MOUNTS.entrySet()) {
			JsonObject variants = blockstate(device.getKey()).getAsJsonObject("variants");
			Set<String> seen = new HashSet<>();
			for (Map.Entry<String, JsonElement> v : variants.entrySet()) {
				Map<String, String> props = new HashMap<>();
				for (String kv : v.getKey().split(",")) {
					String[] p = kv.split("=");
					props.put(p[0], p[1]);
				}
				String mount = props.get("face");
				String facing = props.get("facing");
				assertTrue(device.getValue().contains(mount), device.getKey() + " has no " + mount + " mount: " + v.getKey());
				seen.add(mount + "/" + facing);
				JsonObject entry = v.getValue().getAsJsonObject();
				String model = entry.get("model").getAsString();
				int x = entry.has("x") ? entry.get("x").getAsInt() : 0;
				int y = entry.has("y") ? entry.get("y").getAsInt() : 0;
				assertEquals(mount.equals("wall"), model.endsWith("_wall"), "the wall uses the wall model: " + v.getKey());
				DeviceOrientation o = new DeviceOrientation(Mount.valueOf(mount.toUpperCase()), CableFace.valueOf(facing.toUpperCase()));
				for (CableFace f : CableFace.values()) {
					assertEquals(o.toWorld(f), rotateY(rotateX(f, x), y), device.getKey() + " " + v.getKey() + " face " + f);
				}
			}
			for (String mount : device.getValue()) {
				for (String facing : FACINGS) {
					assertTrue(seen.contains(mount + "/" + facing), device.getKey() + " misses " + mount + "/" + facing);
				}
			}
		}
	}

	@Test
	void devicesWithoutACeilingMountHaveNoCeilingVariant() throws Exception {
		for (String name : List.of("terminal", "circuit_breaker", "power_switch")) {
			for (String key : blockstate(name).getAsJsonObject("variants").keySet()) {
				assertFalse(key.contains("face=ceiling"), name + ": " + key);
			}
		}
	}
}
