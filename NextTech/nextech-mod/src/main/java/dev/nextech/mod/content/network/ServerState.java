package dev.nextech.mod.content.network;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.core.data.Migration;
import dev.nextech.core.service.AccessLevel;
import dev.nextech.core.service.ControlCapability;
import dev.nextech.core.service.ControlPoint;
import dev.nextech.core.service.ServiceAccess;
import dev.nextech.core.service.ServiceText;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;

import java.util.List;
import java.util.UUID;

/**
 * A server's settings (M11), kept in its M1 device state, so keyed by its device id: a copied
 * server gets a fresh id and so starts with the defaults (no grants, no requests), and breaking it
 * deletes them with its record. Lists decode leniently: a malformed grant or request is dropped on
 * its own, never the whole state.
 *
 * @param name         its name, 0 to {@link #MAX_NAME} characters ("" shows a default)
 * @param discoverable whether laptops may list it (M11.2); a hidden server is reached by address
 * @param grants       the laptops allowed in
 * @param requests     the laptops waiting for the owner
 * @param controls     the control points the owner exposes (schema 2, M11.3), at most {@link ControlPoint#MAX_POINTS}
 */
public record ServerState(String name, boolean discoverable, List<ServiceAccess.Grant> grants, List<ServiceAccess.AccessRequest> requests,
		List<ControlPoint> controls) {
	/** Longest name, characters. */
	public static final int MAX_NAME = 24;

	private static final Codec<UUID> UUID_CODEC = Codec.STRING.comapFlatMap(s -> {
		try {
			UUID u = UUID.fromString(s);
			return u.toString().equals(s) ? DataResult.success(u) : DataResult.error(() -> "not a canonical UUID: " + s);
		} catch (IllegalArgumentException e) {
			return DataResult.error(() -> "not a UUID: " + s);
		}
	}, UUID::toString);

	private static final Codec<AccessLevel> LEVEL = Codec.STRING.comapFlatMap(s -> {
		try {
			AccessLevel level = AccessLevel.valueOf(s);
			return level == AccessLevel.NONE ? DataResult.error(() -> "a grant of NONE") : DataResult.success(level);
		} catch (IllegalArgumentException e) {
			return DataResult.error(() -> "unknown access level " + s);
		}
	}, AccessLevel::name);

	private static final Codec<ServiceAccess.Grant> GRANT = RecordCodecBuilder.create(i -> i.group(
			UUID_CODEC.fieldOf("laptop").forGetter(ServiceAccess.Grant::laptop),
			Codec.string(0, 4 * ServiceAccess.MAX_NAME).optionalFieldOf("name", "").forGetter(ServiceAccess.Grant::name),
			LEVEL.fieldOf("level").forGetter(ServiceAccess.Grant::level)
	).apply(i, ServiceAccess.Grant::new));

	private static final Codec<ServiceAccess.AccessRequest> REQUEST = RecordCodecBuilder.create(i -> i.group(
			UUID_CODEC.fieldOf("laptop").forGetter(ServiceAccess.AccessRequest::laptop),
			Codec.string(0, 4 * ServiceAccess.MAX_NAME).optionalFieldOf("name", "").forGetter(ServiceAccess.AccessRequest::name),
			Codec.LONG.fieldOf("asked").forGetter(ServiceAccess.AccessRequest::asked)
	).apply(i, ServiceAccess.AccessRequest::new));

	private static final Codec<ControlCapability> CAPABILITY = Codec.STRING.comapFlatMap(s -> ControlCapability.of(s).map(DataResult::success)
			.orElseGet(() -> DataResult.error(() -> "unknown control capability " + s)), ControlCapability::wire);

	private static final Codec<ControlPoint> CONTROL = RecordCodecBuilder.create(i -> i.group(
			UUID_CODEC.fieldOf("id").forGetter(ControlPoint::id),
			UUID_CODEC.fieldOf("target").forGetter(ControlPoint::target),
			CAPABILITY.fieldOf("capability").forGetter(ControlPoint::capability),
			Codec.string(0, 4 * ControlPoint.MAX_NAME).optionalFieldOf("name", "").forGetter(ControlPoint::name)
	).apply(i, ControlPoint::new));

	private static final Codec<ServerState> RAW = RecordCodecBuilder.create(i -> i.group(
			Codec.string(0, 4 * MAX_NAME).optionalFieldOf("name", "").forGetter(ServerState::name),
			Codec.BOOL.optionalFieldOf("discoverable", true).forGetter(ServerState::discoverable),
			LaptopState.lenientList(GRANT, 2 * ServiceAccess.MAX_GRANTS).optionalFieldOf("grants", List.of()).forGetter(ServerState::grants),
			LaptopState.lenientList(REQUEST, 2 * ServiceAccess.MAX_REQUESTS).optionalFieldOf("requests", List.of()).forGetter(ServerState::requests),
			LaptopState.lenientList(CONTROL, 2 * ControlPoint.MAX_POINTS).optionalFieldOf("controls", List.of()).forGetter(ServerState::controls)
	).apply(i, ServerState::new));

	/** Codec of the current schema; decoding drops what breaks the access table's rules (logged). */
	public static final Codec<ServerState> CODEC = RAW.xmap(ServerState::loaded, s -> s);

	/** The defaults: unnamed, discoverable, nobody granted. */
	public static final ServerState DEFAULT = new ServerState("", true, List.of(), List.of(), List.of());

	/** Persistence spec (schema 2). */
	public static final DeviceStateSpec<ServerState> SPEC = new DeviceStateSpec<>(NetworkKind.SERVER.type().id(), CODEC, () -> DEFAULT,
			MigrationChain.<Tag>builder("server_state", 2).add(new Migration<>(1, "control points (M11.3): none yet", tag -> tag)).build());

	public ServerState {
		name = cleanName(name);
		grants = List.copyOf(grants);
		requests = List.copyOf(requests);
		controls = List.copyOf(controls);
	}

	/** The state before M11.3 (no control points). */
	public ServerState(String name, boolean discoverable, List<ServiceAccess.Grant> grants, List<ServiceAccess.AccessRequest> requests) {
		this(name, discoverable, grants, requests, List.of());
	}

	private static ServerState loaded(ServerState raw) {
		int dropped = ServiceAccess.dropped(raw.grants(), raw.requests());
		if (dropped > 0) {
			dev.nextech.mod.NexTechLog.DATA.warn("A server's saved access table had {} repeated or excess entr{} (limits {} grants, {} requests); kept the first ones",
					dropped, dropped == 1 ? "y" : "ies", ServiceAccess.MAX_GRANTS, ServiceAccess.MAX_REQUESTS);
		}
		int droppedControls = ControlPoint.dropped(raw.controls());
		if (droppedControls > 0) {
			dev.nextech.mod.NexTechLog.DATA.warn("A server's saved control points had {} repeated or excess entr{} (limit {}); kept the first ones",
					droppedControls, droppedControls == 1 ? "y" : "ies", ControlPoint.MAX_POINTS);
		}
		return raw.withAccess(ServiceAccess.load(raw.grants(), raw.requests())).withControls(ControlPoint.load(raw.controls()));
	}

	/**
	 * Cleans a name as typed: one line, no control or formatting characters, trimmed, at most
	 * {@link #MAX_NAME} characters.
	 *
	 * @param raw the text
	 * @return the name ("" if nothing is left)
	 */
	public static String cleanName(String raw) {
		return ServiceText.clean(raw, MAX_NAME);
	}

	/** @return the access table */
	public ServiceAccess access() {
		return ServiceAccess.load(grants, requests);
	}

	/** @return the state with another access table */
	public ServerState withAccess(ServiceAccess access) {
		return new ServerState(name, discoverable, access.grants(), access.requests(), controls);
	}

	/** @return the state with another name */
	public ServerState withName(String name) {
		return new ServerState(name, discoverable, grants, requests, controls);
	}

	/** @return the state with these control points (M11.3) */
	public ServerState withControls(List<ControlPoint> list) {
		return new ServerState(name, discoverable, grants, requests, list);
	}

	/** @return the state with discovery on or off */
	public ServerState withDiscoverable(boolean discoverable) {
		return new ServerState(name, discoverable, grants, requests, controls);
	}
}
