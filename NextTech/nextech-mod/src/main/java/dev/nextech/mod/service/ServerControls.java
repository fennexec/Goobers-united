package dev.nextech.mod.service;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.core.service.ControlCapability;
import dev.nextech.core.service.ControlPoint;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.CircuitBreakerBlock;
import dev.nextech.mod.content.energy.CircuitBreakerBlockEntity;
import dev.nextech.mod.content.energy.EnergyDeviceTypes;
import dev.nextech.mod.content.energy.GeneratorBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.energy.PowerSwitchBlockEntity;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.Features;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.PowerMonitorApp;
import dev.nextech.mod.laptop.Site;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * A server's control service (M11.3): which of its owner's devices can be exposed, the state of the
 * exposed points, and carrying out one operation. Every operation is the device's own, the one the
 * hand, the Devices app and the automations use ({@link PowerSwitchBlock#setClosed},
 * {@link GeneratorBlockEntity#setEnabled}, {@link BatteryBlockEntity#setMode}, the blocks'
 * {@code setRedstone}, {@link EnergyWorld#resetBreaker} / {@link EnergyWorld#tripBreaker}), so every
 * device rule still applies; like a change in the Devices app it is a manual change (switch and
 * breaker triggers see it).
 *
 * <p>The target is looked up again for every request and every listing, from the device registry
 * only (nothing is loaded): its record must exist and not be orphaned, be of a type with the
 * capability, belong to the server's owner, be in the server's dimension within
 * {@link Site#RADIUS} blocks, and be loaded with the matching block.
 */
public final class ServerControls {
	private ServerControls() {
	}

	/**
	 * Why a target cannot be used, or the live host if it can.
	 *
	 * @param host   the live host (usable)
	 * @param code   the refusal (target unavailable or invalid)
	 * @param reason why
	 */
	public record Target(Optional<DeviceHostBlockEntity> host, ServiceWire.Code code, String reason) {
		static Target ok(DeviceHostBlockEntity host) {
			return new Target(Optional.of(host), ServiceWire.Code.OK, "");
		}

		static Target no(ServiceWire.Code code, String reason) {
			return new Target(Optional.empty(), code, reason);
		}
	}

	/**
	 * The capabilities a device type has.
	 *
	 * @param type the device type
	 * @return its capabilities (empty: it cannot be exposed)
	 */
	public static List<ControlCapability> capabilities(NamespacedId type) {
		List<ControlCapability> out = new ArrayList<>();
		if (type.equals(EnergyDeviceTypes.POWER_SWITCH.id())) {
			out.addAll(List.of(ControlCapability.SWITCH, ControlCapability.REDSTONE));
		} else if (type.equals(EnergyDeviceTypes.GENERATOR.id())) {
			out.addAll(List.of(ControlCapability.GENERATOR, ControlCapability.REDSTONE));
		} else if (type.equals(EnergyDeviceTypes.BATTERY.id())) {
			out.add(ControlCapability.BATTERY_MODE);
		} else if (type.equals(EnergyDeviceTypes.CIRCUIT_BREAKER.id())) {
			out.add(ControlCapability.BREAKER);
		} else if (dev.nextech.mod.automation.Automations.machineTypes().contains(type)) {
			out.addAll(List.of(ControlCapability.MACHINE, ControlCapability.REDSTONE));
		}
		Features.of(type).stream().filter(Feature::controllable).map(f -> ControlCapability.feature(f.id(), f.values())).forEach(out::add);
		return out;
	}

	/** Whether a record is in the server's scope: its owner's, its dimension, within the site radius. */
	private static boolean inScope(ServerBlockEntity server, DeviceInfo info) {
		Optional<UUID> owner = server.owner();
		Level level = server.getLevel();
		if (owner.isEmpty() || level == null || !info.owner().equals(owner)) {
			return false;
		}
		DeviceLocation l = info.location();
		if (!l.dimension().toString().equals(level.dimension().location().toString())) {
			return false;
		}
		long dx = l.x() - server.getBlockPos().getX();
		long dy = l.y() - server.getBlockPos().getY();
		long dz = l.z() - server.getBlockPos().getZ();
		return dx * dx + dy * dy + dz * dz <= (long) Site.RADIUS * Site.RADIUS;
	}

	/**
	 * The devices the owner may expose now, with the capabilities not exposed yet: the server's site
	 * (its owner's devices around it, records only).
	 *
	 * @param server the server
	 * @return the devices and their free capabilities, nearest first
	 */
	public static List<Eligible> eligible(ServerBlockEntity server) {
		List<ControlPoint> exposed = server.state().controls();
		List<Eligible> out = new ArrayList<>();
		if (server.owner().isEmpty()) {
			return out;
		}
		for (DeviceInfo info : Site.devices(server)) {
			if (info.status() == DeviceStatus.ORPHANED || !inScope(server, info)) {
				continue;
			}
			List<ControlCapability> free = capabilities(info.typeId()).stream()
					.filter(c -> exposed.stream().noneMatch(p -> p.target().equals(info.id().uuid()) && p.capability().equals(c))).toList();
			if (!free.isEmpty()) {
				out.add(new Eligible(info, free));
			}
		}
		return out;
	}

	/**
	 * A device the owner may expose.
	 *
	 * @param info the device's record
	 * @param free its capabilities not exposed yet
	 */
	public record Eligible(DeviceInfo info, List<ControlCapability> free) {
	}

	/**
	 * Checks a device for a new exposure: in the server's scope now and with that capability.
	 *
	 * @param server the server
	 * @param target the device
	 * @param cap    the capability
	 * @return its record, if it may be exposed
	 */
	public static Optional<DeviceInfo> exposable(ServerBlockEntity server, UUID target, ControlCapability cap) {
		return NexTechRuntime.devices().flatMap(d -> d.find(new DeviceId(target)))
				.filter(info -> info.status() != DeviceStatus.ORPHANED && inScope(server, info) && capabilities(info.typeId()).contains(cap));
	}

	/**
	 * Looks an exposed point's target up again, now.
	 *
	 * @param server the server
	 * @param point  the point
	 * @return the live host, or why not
	 */
	public static Target target(ServerBlockEntity server, ControlPoint point) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceInfo> info = devices.flatMap(d -> d.find(new DeviceId(point.target())));
		if (info.isEmpty() || info.get().status() == DeviceStatus.ORPHANED) {
			return Target.no(ServiceWire.Code.TARGET_INVALID, "the device is gone or was replaced");
		}
		if (!capabilities(info.get().typeId()).contains(point.capability())) {
			return Target.no(ServiceWire.Code.TARGET_INVALID, "the device cannot do that");
		}
		if (!inScope(server, info.get())) {
			return Target.no(ServiceWire.Code.TARGET_INVALID, "the device is no longer in the server's scope");
		}
		if (info.get().status() != DeviceStatus.ACTIVE) {
			return Target.no(ServiceWire.Code.TARGET_UNAVAILABLE, "the device is not loaded");
		}
		Optional<DeviceHostBlockEntity> host = devices.get().liveHost(info.get().id());
		if (host.isEmpty() || host.get().getLevel() != server.getLevel()) {
			return Target.no(ServiceWire.Code.TARGET_UNAVAILABLE, "the device is not loaded");
		}
		ControlCapability cap = point.capability();
		boolean matches = cap.feature().isPresent() ? host.get().capabilities().get(NexTechCapabilities.FEATURES).isPresent()
				: cap.equals(ControlCapability.SWITCH) ? host.get() instanceof PowerSwitchBlockEntity
				: cap.equals(ControlCapability.GENERATOR) ? host.get() instanceof GeneratorBlockEntity
				: cap.equals(ControlCapability.BATTERY_MODE) ? host.get() instanceof BatteryBlockEntity
				: cap.equals(ControlCapability.BREAKER) ? host.get() instanceof CircuitBreakerBlockEntity
				: machine(host.get()).isPresent() || cap.equals(ControlCapability.REDSTONE)
						&& (host.get() instanceof PowerSwitchBlockEntity || host.get() instanceof GeneratorBlockEntity);
		return matches ? Target.ok(host.get()) : Target.no(ServiceWire.Code.TARGET_INVALID, "the device cannot do that");
	}

	/**
	 * The exposed points as a controls reply lists them.
	 *
	 * @param server the server
	 * @return one entry per point
	 */
	public static List<ServiceWire.ControlState> list(ServerBlockEntity server) {
		List<ServiceWire.ControlState> out = new ArrayList<>();
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		for (ControlPoint p : server.state().controls()) {
			Optional<DeviceInfo> info = devices.flatMap(d -> d.find(new DeviceId(p.target())));
			String name = info.map(PowerMonitorApp::name).orElse(p.name().isEmpty() ? "Device" : p.name());
			String where = info.map(i -> Site.where(i.location())).orElse("");
			Target t = target(server, p);
			ServiceWire.Availability av = t.host().isPresent() ? ServiceWire.Availability.AVAILABLE
					: t.code() == ServiceWire.Code.TARGET_UNAVAILABLE ? ServiceWire.Availability.UNAVAILABLE : ServiceWire.Availability.INVALID;
			String state = t.host().map(h -> state(h, p.capability())).orElse(t.reason());
			out.add(new ServiceWire.ControlState(p.id(), declared(info, p.capability()), name, where, state, av));
		}
		return out;
	}

	/** A device's state for a capability, in a few words. */
	static String state(DeviceHostBlockEntity host, ControlCapability cap) {
		if (cap.feature().isPresent()) {
			return Features.find(host.deviceType().id(), cap.feature().get()).map(f -> Features.now(host, f)).orElse("");
		}
		return switch (cap.wire()) {
			case "switch" -> host instanceof PowerSwitchBlockEntity sw ? (sw.switchClosed() ? "on" : "off") : "";
			case "generator" -> host instanceof GeneratorBlockEntity g ? (!g.isEnabled() ? "disabled" : g.started() ? "enabled" : "not started") + ", fuel " + PowerMonitorApp.fe(g.fuel()) : "";
			case "battery_mode" -> host instanceof BatteryBlockEntity b ? BatteryBlockEntity.label(b.mode()) + charge(b) : "";
			case "redstone" -> machine(host).map(m -> RedstoneControl.valueOf(m.redstone().name())).or(() -> redstone(host.getBlockState()))
					.map(RedstoneControl::label).orElse("");
			case "machine" -> machine(host).map(m -> m.isEnabled() ? "on, " + m.status() : "off").orElse("");
			case "breaker" -> host.getBlockState().hasProperty(CircuitBreakerBlock.TRIPPED) && host.getBlockState().getValue(CircuitBreakerBlock.TRIPPED)
					? "TRIPPED" : "closed";
			default -> "";
		};
	}

	/** A saved feature control with the values its device type declares now (none if it is gone). */
	private static ControlCapability declared(Optional<DeviceInfo> info, ControlCapability cap) {
		return cap.feature().isEmpty() ? cap
				: info.flatMap(i -> capabilities(i.typeId()).stream().filter(cap::equals).findFirst()).orElse(cap);
	}

	private static Optional<dev.nextech.api.machine.Machine> machine(DeviceHostBlockEntity host) {
		return host.capabilities().get(NexTechCapabilities.MACHINE);
	}

	private static String charge(BatteryBlockEntity b) {
		return b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
				.map(s -> String.format(Locale.ROOT, ", %d%%", s.stored() * 100 / Math.max(1, s.capacity()))).orElse("");
	}

	private static Optional<RedstoneControl> redstone(BlockState state) {
		return state.hasProperty(RedstoneControl.PROPERTY) ? Optional.of(state.getValue(RedstoneControl.PROPERTY)) : Optional.empty();
	}

	/**
	 * What an operation did.
	 *
	 * @param code OK, or why not
	 * @param text what it did, or why not
	 */
	public record Result(ServiceWire.Code code, String text) {
	}

	/**
	 * Carries out one operation on an exposed point. The caller has checked the laptop's access and
	 * the limits; this checks the value and the target again, then calls the device's own operation.
	 *
	 * @param server the server
	 * @param point  the point (exposed now)
	 * @param value  the value (untrusted)
	 * @return what happened
	 */
	public static Result execute(ServerBlockEntity server, ControlPoint point, String value) {
		ControlCapability cap = declared(NexTechRuntime.devices().flatMap(d -> d.find(new DeviceId(point.target()))), point.capability());
		if (cap.feature().isPresent() && cap.options().isEmpty()) {
			return new Result(ServiceWire.Code.TARGET_INVALID, "the device cannot do that");
		}
		if (!cap.accepts(value)) {
			return new Result(ServiceWire.Code.UNSUPPORTED, "not a value of " + point.capability().label());
		}
		Target t = target(server, point);
		if (t.host().isEmpty()) {
			return new Result(t.code(), t.reason());
		}
		DeviceHostBlockEntity host = t.host().get();
		Level level = host.getLevel();
		if (level == null) {
			return new Result(ServiceWire.Code.TARGET_UNAVAILABLE, "the device is not loaded");
		}
		if (cap.feature().isPresent()) {
			Optional<Feature> feature = Features.find(host.deviceType().id(), cap.feature().get());
			if (feature.isEmpty()) {
				return new Result(ServiceWire.Code.TARGET_INVALID, "the device cannot do that");
			}
			dev.nextech.api.feature.FeatureResult r = Features.set(host, feature.get(), value);
			return new Result(r.done() ? ServiceWire.Code.OK : ServiceWire.Code.TARGET_UNAVAILABLE, r.text());
		}
		return switch (cap.wire()) {
			case "switch" -> {
				boolean on = value.equals("on");
				boolean changed = PowerSwitchBlock.setClosed(level, host.getBlockPos(), on);
				yield new Result(ServiceWire.Code.OK, (changed ? "switch turned " : "switch already ") + (on ? "on" : "off"));
			}
			case "generator" -> {
				GeneratorBlockEntity g = (GeneratorBlockEntity) host;
				if (!g.ready()) {
					yield new Result(ServiceWire.Code.TARGET_UNAVAILABLE, "the generator is not ready");
				}
				boolean on = value.equals("enable");
				yield new Result(ServiceWire.Code.OK, (g.setEnabled(on) ? "generator " : "generator already ") + (on ? "enabled" : "disabled"));
			}
			case "battery_mode" -> {
				BatteryBlockEntity b = (BatteryBlockEntity) host;
				if (b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).isEmpty()) {
					yield new Result(ServiceWire.Code.TARGET_UNAVAILABLE, "the battery is not ready");
				}
				StorageMode mode = switch (value) {
					case "charge" -> StorageMode.INPUT_ONLY;
					case "discharge" -> StorageMode.OUTPUT_ONLY;
					case "off" -> StorageMode.DISABLED;
					default -> StorageMode.BOTH;
				};
				String label = BatteryBlockEntity.label(mode);
				yield new Result(ServiceWire.Code.OK, b.setMode(mode) ? "battery set to " + label : "battery already " + label);
			}
			case "redstone" -> {
				RedstoneControl mode = RedstoneControl.valueOf(value.toUpperCase(Locale.ROOT));
				boolean changed;
				if (host instanceof PowerSwitchBlockEntity) {
					changed = PowerSwitchBlock.setRedstone(level, host.getBlockPos(), mode);
				} else if (host instanceof GeneratorBlockEntity g && g.ready()) {
					changed = GeneratorBlock.setRedstone(level, host.getBlockPos(), mode);
				} else if (machine(host).isPresent()) {
					changed = machine(host).get().setRedstone(dev.nextech.api.machine.RedstoneMode.valueOf(mode.name()));
				} else {
					yield new Result(ServiceWire.Code.TARGET_UNAVAILABLE, "the device is not ready");
				}
				yield new Result(ServiceWire.Code.OK, (changed ? "redstone set to " : "redstone already ") + mode.label());
			}
			case "machine" -> {
				boolean on = value.equals("on");
				yield machine(host).map(m -> new Result(ServiceWire.Code.OK, (m.setEnabled(on) ? "machine switched " : "machine already ") + (on ? "on" : "off")))
						.orElse(new Result(ServiceWire.Code.TARGET_UNAVAILABLE, "the machine is not ready"));
			}
			case "breaker" -> {
				Optional<EnergyWorld> world = NexTechRuntime.energy();
				if (world.isEmpty()) {
					yield new Result(ServiceWire.Code.TARGET_UNAVAILABLE, "the energy grid is not running");
				}
				boolean reset = value.equals("reset");
				EnergyWorld.ActionResult r = reset ? world.get().resetBreaker(new DeviceId(point.target())) : world.get().tripBreaker(new DeviceId(point.target()));
				yield switch (r) {
					case DONE -> new Result(ServiceWire.Code.OK, reset ? "breaker reset" : "breaker tripped");
					case UNCHANGED -> new Result(ServiceWire.Code.OK, reset ? "breaker already closed" : "breaker already tripped");
					case NOT_A_BREAKER -> new Result(ServiceWire.Code.TARGET_UNAVAILABLE, "the breaker is not in the grid now");
				};
			}
			default -> new Result(ServiceWire.Code.UNSUPPORTED, "unknown control");
		};
	}
}
