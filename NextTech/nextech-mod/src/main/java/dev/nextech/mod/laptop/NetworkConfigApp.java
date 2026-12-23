package dev.nextech.mod.laptop;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupInfo;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.network.AccessPointState;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.laptop.AppView.Button;
import dev.nextech.mod.laptop.AppView.Span;
import dev.nextech.mod.laptop.AppView.Tone;
import dev.nextech.mod.network.NetworkBlocks;
import dev.nextech.mod.network.NetworkWorld;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Network Config: the routers and access points around the laptop (the player's own, and any the
 * laptop can reach), and settings for the one selected: router face modes and subnets; access
 * point network name, key and range.
 *
 * <p>Every change is checked here on the server, whatever the client sent: the device must be one
 * this app lists for this laptop, loaded, reachable from the laptop over the network (so an
 * unpowered or cut-off device cannot be changed remotely), and the player must be its owner or an
 * operator (the same rule as Name Tag and Paper). Changes go straight to the network engine, which
 * saves them as before.
 */
public final class NetworkConfigApp implements LaptopApp {
	/** App id. */
	public static final String ID = "netconfig";
	private static final String[] FACES = {"down", "up", "north", "south", "west", "east"};

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String title() {
		return "Config";
	}

	@Override
	public String icon() {
		return AppIcons.CONFIG;
	}

	private static Optional<NetworkEngine> engine() {
		return NexTechRuntime.network().map(NetworkWorld::engine);
	}

	/** A listed device. */
	private record Target(DeviceInfo info, NetworkKind kind, Optional<NetworkBlockEntity> host, boolean reachable) {
		DeviceId id() {
			return info.id();
		}
	}

	/** The routers and access points this laptop lists: its owner's, and any it can reach. */
	private static List<Target> targets(AppSession session) {
		dev.nextech.mod.device.OwnerKey owner = Site.ownerKey(session.laptop());
		List<Target> out = new ArrayList<>();
		for (DeviceInfo info : Site.nearby(session.laptop(), i -> kindOf(i).isPresent())) {
			NetworkKind kind = kindOf(info).orElseThrow();
			Optional<NetworkBlockEntity> host = NexTechRuntime.devices().flatMap(d -> d.liveHost(info.id()))
					.filter(NetworkBlockEntity.class::isInstance).map(NetworkBlockEntity.class::cast);
			boolean reachable = host.isPresent() && reachable(session, info.id(), kind);
			if (reachable || owner.matches(info)) {
				out.add(new Target(info, kind, host, reachable));
			}
		}
		return out;
	}

	private static Optional<NetworkKind> kindOf(DeviceInfo info) {
		if (info.typeId().equals(NetworkKind.ROUTER.type().id())) {
			return Optional.of(NetworkKind.ROUTER);
		}
		return info.typeId().equals(NetworkKind.ACCESS_POINT.type().id()) ? Optional.of(NetworkKind.ACCESS_POINT) : Optional.empty();
	}

	/** Whether the laptop reaches the device over the network now (a router through any of its faces). */
	private static boolean reachable(AppSession session, DeviceId id, NetworkKind kind) {
		Optional<DeviceId> self = session.laptop().deviceId();
		Optional<NetworkEngine> engine = engine();
		if (self.isEmpty() || engine.isEmpty()) {
			return false;
		}
		if (kind == NetworkKind.ACCESS_POINT) {
			return engine.get().route(self.get(), id).reachable();
		}
		return engine.get().info(id).filter(NetworkDeviceInfo::online).map(info -> info.lanGroups().stream()
				.anyMatch(g -> g.address().map(a -> engine.get().route(self.get(), a).reachable()).orElse(false))).orElse(false);
	}

	private static Optional<Target> selected(AppSession session) {
		String sel = session.selection();
		if (sel == null) {
			return Optional.empty();
		}
		return targets(session).stream().filter(t -> t.id().uuid().toString().equals(sel)).findFirst();
	}

	// ------------------------------------------------------------------ view

	@Override
	public AppView view(AppSession session) {
		Optional<Target> target = selected(session);
		AppView.Builder view;
		if (target.isPresent() && target.get().kind() == NetworkKind.ROUTER) {
			view = router(session, target.get());
		} else if (target.isPresent()) {
			view = accessPoint(session, target.get());
		} else {
			view = list(session);
		}
		return view.feedback(session.feedback(), session.feedbackOk()).build();
	}

	private static AppView.Builder list(AppSession session) {
		AppView.Builder view = AppView.builder("Network Config");
		List<Target> targets = targets(session);
		view.text("Routers and access points within " + Site.RADIUS + " blocks: yours, and others this laptop reaches.", Tone.DIM);
		view.gap();
		if (targets.isEmpty()) {
			view.text("None found.", Tone.TEXT);
		}
		for (Target t : targets) {
			view.line(List.of(new Span(t.kind() == NetworkKind.ROUTER ? "Router" : "Access Point", Tone.TEXT),
					new Span(" " + Site.where(t.info().location()), Tone.DIM), new Span("  " + state(t), tone(t)),
					new Span(owned(session, t) ? "" : "  (not yours)", Tone.DIM)),
					List.of(new Button("Open", "open:" + t.id().uuid(), t.host().isPresent())));
		}
		return view;
	}

	private static boolean owned(AppSession session, Target t) {
		return t.info().owner().isPresent() && t.info().owner().equals(Site.owner(session.laptop()));
	}

	private static String state(Target t) {
		if (t.info().status() == DeviceStatus.DORMANT || t.host().isEmpty()) {
			return "unloaded";
		}
		if (!t.host().get().hasPower()) {
			return "NO POWER";
		}
		boolean online = engine().flatMap(e -> e.info(t.id())).map(NetworkDeviceInfo::online).orElse(false);
		return !online ? "offline" : t.reachable() ? "reachable" : "online, not reachable from here";
	}

	private static Tone tone(Target t) {
		String s = state(t);
		return s.equals("reachable") ? Tone.GOOD : s.equals("NO POWER") ? Tone.BAD : s.equals("unloaded") ? Tone.DIM : Tone.WARN;
	}

	private static AppView.Builder header(AppSession session, Target t, String title) {
		AppView.Builder view = AppView.builder(title);
		view.line(List.of(new Span("◀ All devices", Tone.DIM)), List.of(new Button("Back", "back", true)));
		view.line(List.of(new Span("At ", Tone.DIM), new Span(Site.where(t.info().location()), Tone.TEXT), new Span("   id ", Tone.DIM),
				new Span(t.id().uuid().toString().substring(0, 8), Tone.ACCENT), new Span("   " + state(t), tone(t))));
		boolean may = t.host().map(h -> h.mayConfigure(session.player())).orElse(false);
		view.text(may ? (t.reachable() ? "You can change its settings." : "Not reachable: changes need a working network path to it.")
				: "Read only: only its owner or an operator can change it.", may && t.reachable() ? Tone.DIM : Tone.WARN);
		return view;
	}

	private static AppView.Builder router(AppSession session, Target t) {
		AppView.Builder view = header(session, t, "Router");
		boolean can = canChange(session, t);
		Optional<NetworkDeviceInfo> info = engine().flatMap(e -> e.info(t.id()));
		view.gap();
		view.heading("Faces");
		for (int group = 0; group < FACES.length; group++) {
			int g = group;
			Optional<LanGroupInfo> lan = info.flatMap(i -> i.lanGroups().stream().filter(l -> l.ref().group() == g).findFirst());
			boolean cabled = info.map(i -> i.interfaces().stream().anyMatch(f -> f.lanGroup() == g && !f.links().isEmpty())).orElse(false);
			String mode = lan.map(l -> l.mode() == LanGroupMode.TRANSIT ? "transit" : l.subnet().map(s -> s + (l.automaticSubnet() ? " auto" : ""))
					.orElse("no subnet")).orElse("?");
			view.line(List.of(new Span(String.format(Locale.ROOT, "%-6s", FACES[g]), Tone.TEXT), new Span(mode, Tone.ACCENT),
					new Span(cabled ? "  cabled" : "", Tone.DIM)),
					List.of(new Button("Auto", "face:" + g + ":auto", can), new Button("Transit", "face:" + g + ":transit", can),
							new Button("Set", "face:" + g + ":subnet", can)));
		}
		view.field("subnet", "Subnet for Set", "10.0.0.0/24", 18);
		view.text("Auto: a free subnet of its own. Transit: for a cable to another router.", Tone.DIM);
		return view;
	}

	private static AppView.Builder accessPoint(AppSession session, Target t) {
		AppView.Builder view = header(session, t, "Access Point");
		boolean can = canChange(session, t);
		Optional<InterfaceInfo> ap = engine().flatMap(e -> e.interfaceInfo(apRef(t.id())));
		Optional<WirelessNetworkConfig> wifi = ap.flatMap(InterfaceInfo::wireless);
		int range = NexTechRuntime.network().flatMap(NetworkWorld::blocks).map(b -> b.range(t.id())).orElse(AccessPointState.SPEC.defaults().get().range());
		view.gap();
		view.line(List.of(new Span("Network  ", Tone.DIM), new Span(wifi.map(w -> "\"" + w.name() + "\"").orElse("none yet"), Tone.ACCENT),
				new Span(wifi.map(w -> w.key().isPresent() ? "  secured" : "  open").orElse(""), wifi.map(w -> w.key().isPresent()).orElse(false)
						? Tone.GOOD : Tone.WARN)));
		view.line(List.of(new Span("Clients  ", Tone.DIM), new Span(ap.map(a -> a.activeLinks().size() + " connected").orElse("-"), Tone.TEXT),
				new Span("   Range ", Tone.DIM), new Span(range + " blocks", Tone.TEXT)));
		view.field("name", "Network name", wifi.map(WirelessNetworkConfig::name).orElse(""), WirelessNetworkConfig.MAX_NAME_LENGTH);
		view.field("key", "Key", "", WirelessNetworkConfig.MAX_KEY_LENGTH);
		view.field("range", "Range (" + AccessPointState.MIN_RANGE + "-" + AccessPointState.MAX_RANGE + ")", Integer.toString(range), 3);
		view.formButton("Rename", "ap:rename", can);
		view.formButton("Set key", "ap:key", can);
		view.formButton("Make open", "ap:open", can && wifi.map(w -> w.key().isPresent()).orElse(false));
		view.formButton("Set range", "ap:range", can);
		return view;
	}

	private static boolean canChange(AppSession session, Target t) {
		return t.reachable() && t.host().map(h -> h.mayConfigure(session.player())).orElse(false);
	}

	private static InterfaceRef apRef(DeviceId id) {
		return new InterfaceRef(id, NetworkKind.ACCESS_POINT.accessPointInterface());
	}

	// ------------------------------------------------------------------ actions

	@Override
	public void act(AppSession session, String action, Map<String, String> fields) {
		if (action.equals("back")) {
			session.select(null);
			session.clearFeedback();
			return;
		}
		if (action.startsWith("open:")) {
			String id = action.substring(5);
			boolean listed = targets(session).stream().anyMatch(t -> t.id().uuid().toString().equals(id) && t.host().isPresent());
			session.select(listed ? id : null);
			if (listed) {
				session.clearFeedback();
			} else {
				session.feedback("That device is not available from this laptop", false);
			}
			return;
		}
		Optional<Target> target = selected(session);
		if (target.isEmpty()) {
			session.select(null);
			session.feedback("That device is no longer available", false);
			return;
		}
		String refusal = refusal(session, target.get());
		if (refusal != null) {
			session.feedback(refusal, false);
			return;
		}
		if (action.startsWith("face:") && target.get().kind() == NetworkKind.ROUTER) {
			face(session, target.get(), action, fields);
		} else if (action.startsWith("ap:") && target.get().kind() == NetworkKind.ACCESS_POINT) {
			accessPoint(session, target.get(), action.substring(3), fields);
		} else {
			session.feedback("Unknown action", false);
		}
	}

	/** Why the player may not change the device now, or null. */
	private static String refusal(AppSession session, Target t) {
		ServerPlayer player = session.player();
		if (t.host().isEmpty()) {
			return "It is not loaded";
		}
		if (!t.host().get().mayConfigure(player)) {
			return "Only the owner or an operator can change this " + (t.kind() == NetworkKind.ROUTER ? "router" : "access point");
		}
		if (!t.host().get().hasPower()) {
			return "It has no power";
		}
		if (!t.reachable()) {
			return "Not reachable from this laptop";
		}
		return null;
	}

	private static void face(AppSession session, Target t, String action, Map<String, String> fields) {
		String[] parts = action.split(":");
		int group;
		try {
			group = Integer.parseInt(parts[1]);
		} catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
			group = -1;
		}
		if (group < 0 || group >= FACES.length || parts.length != 3) {
			session.feedback("Unknown face", false);
			return;
		}
		NetworkEngine engine = engine().orElseThrow();
		LanGroupRef ref = new LanGroupRef(t.id(), group);
		NetworkConfigResult result;
		String done;
		switch (parts[2]) {
			case "auto" -> {
				result = engine.setLanGroupAutomatic(ref);
				done = "automatic subnet";
			}
			case "transit" -> {
				result = engine.setLanGroupTransit(ref);
				done = "transit (for a cable to another router)";
			}
			case "subnet" -> {
				Ipv4Subnet subnet;
				try {
					subnet = Ipv4Subnet.parse(fields.getOrDefault("subnet", "").strip());
				} catch (IllegalArgumentException e) {
					session.feedback("Not a subnet: write it like 10.1.2.0/24", false);
					return;
				}
				if (!NetworkEngine.isValidRouterSubnet(subnet)) {
					session.feedback("A router subnet needs a prefix from /" + dev.nextech.api.network.NetworkLimits.MIN_ROUTER_PREFIX + " to /"
							+ dev.nextech.api.network.NetworkLimits.MAX_ROUTER_PREFIX + " outside reserved ranges", false);
					return;
				}
				result = engine.setLanGroupSubnet(ref, subnet);
				done = "subnet " + subnet;
			}
			default -> {
				session.feedback("Unknown face setting", false);
				return;
			}
		}
		session.feedback(result == NetworkConfigResult.OK ? "Router " + FACES[group] + " face: " + done
				: "Not changed: " + result.name().toLowerCase(Locale.ROOT).replace('_', ' '), result == NetworkConfigResult.OK);
	}

	private static void accessPoint(AppSession session, Target t, String what, Map<String, String> fields) {
		NetworkEngine engine = engine().orElseThrow();
		Optional<WirelessNetworkConfig> current = engine.interfaceInfo(apRef(t.id())).flatMap(InterfaceInfo::wireless);
		String name = current.map(WirelessNetworkConfig::name).orElse("NexTech");
		Optional<String> key = current.flatMap(WirelessNetworkConfig::key);
		if (what.equals("range")) {
			int range;
			try {
				range = Integer.parseInt(fields.getOrDefault("range", "").strip());
			} catch (NumberFormatException e) {
				range = -1;
			}
			if (range < AccessPointState.MIN_RANGE || range > AccessPointState.MAX_RANGE) {
				session.feedback("Range is " + AccessPointState.MIN_RANGE + " to " + AccessPointState.MAX_RANGE + " blocks", false);
				return;
			}
			Optional<NetworkBlocks> blocks = NexTechRuntime.network().flatMap(NetworkWorld::blocks);
			if (blocks.isEmpty()) {
				session.feedback("The network is not running", false);
				return;
			}
			blocks.get().setRange(t.id(), range);
			session.feedback("Range: " + range + " blocks", true);
			return;
		}
		WirelessNetworkConfig config;
		try {
			config = switch (what) {
				case "rename" -> {
					String newName = LaptopText.clean(fields.getOrDefault("name", ""), WirelessNetworkConfig.MAX_NAME_LENGTH);
					yield key.isPresent() ? WirelessNetworkConfig.secured(newName, key.get()) : WirelessNetworkConfig.open(newName);
				}
				case "key" -> WirelessNetworkConfig.secured(name, LaptopText.clean(fields.getOrDefault("key", ""), WirelessNetworkConfig.MAX_KEY_LENGTH));
				case "open" -> WirelessNetworkConfig.open(name);
				default -> null;
			};
		} catch (IllegalArgumentException e) {
			session.feedback(e.getMessage(), false);
			return;
		}
		if (config == null) {
			session.feedback("Unknown access point setting", false);
			return;
		}
		NetworkConfigResult result = engine.setWirelessNetwork(apRef(t.id()), config);
		session.feedback(result == NetworkConfigResult.OK ? "Wireless network \"" + config.name() + "\" " + (config.key().isPresent() ? "(secured)" : "(open)")
				: "Not changed: " + result.name().toLowerCase(Locale.ROOT).replace('_', ' '), result == NetworkConfigResult.OK);
	}
}
