package dev.nextech.mod.platform;

import dev.nextech.api.NexTechServices;
import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceDirectory;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.event.EventBus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessPolicy;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkService;
import dev.nextech.api.plugin.NexTechRegistrar;
import dev.nextech.api.registry.Registry;
import dev.nextech.core.event.SimpleEventBus;
import dev.nextech.core.registry.SimpleRegistry;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.network.NetworkWorld;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/** The {@link NexTechServices} implementation installed into {@code NexTechApi}. */
public final class NexTechServicesImpl implements NexTechServices {
	private final SimpleRegistry<DeviceType> deviceTypes = new SimpleRegistry<>("nextech:device_types");
	private final SimpleRegistry<CapabilityKey<?>> capabilities = new SimpleRegistry<>("nextech:capabilities");
	private final SimpleEventBus events = new SimpleEventBus(
			(event, error) -> NexTechLog.MAIN.error("Event listener failed while handling {}", event, error));
	private final TreeMap<NamespacedId, AccessPolicy> accessPolicies = new TreeMap<>();
	private boolean frozen;

	@Override
	public Registry<DeviceType> deviceTypes() {
		return deviceTypes;
	}

	@Override
	public Registry<CapabilityKey<?>> capabilities() {
		return capabilities;
	}

	@Override
	public EventBus events() {
		return events;
	}

	@Override
	public Optional<DeviceDirectory> devices() {
		return NexTechRuntime.devices().map(m -> m);
	}

	@Override
	public Optional<NetworkService> network() {
		return NexTechRuntime.network().map(NetworkWorld::service);
	}

	@Override
	public boolean announce(dev.nextech.api.device.DeviceId device, String feature) {
		return dev.nextech.mod.automation.Automations.get().map(a -> a.announced(device, feature)).orElse(false);
	}

	@Override
	public boolean notifyLaptop(dev.nextech.api.device.DeviceId laptop, NamespacedId app, String title, String text, boolean important) {
		if (dev.nextech.mod.laptop.LaptopApps.find(app.toString()).filter(a -> a instanceof dev.nextech.mod.laptop.AddonApp x
				&& !x.notifications().isEmpty()).isEmpty()) {
			return false;
		}
		return NexTechRuntime.devices().flatMap(d -> d.liveHost(laptop)).filter(h -> h instanceof dev.nextech.mod.content.network.LaptopBlockEntity l
				&& l.appNote(app.toString(), dev.nextech.mod.laptop.AddonApp.clean(title), dev.nextech.mod.laptop.AddonApp.clean(text), important)).isPresent();
	}

	/** Closes all registries. */
	public void freeze() {
		deviceTypes.freeze();
		capabilities.freeze();
		frozen = true;
	}

	/**
	 * Returns the access policies plugins registered, by id. Each server's network engine installs
	 * them when it starts.
	 *
	 * @return the policies (unmodifiable)
	 */
	public Map<NamespacedId, AccessPolicy> accessPolicies() {
		return Collections.unmodifiableMap(accessPolicies);
	}

	/**
	 * Returns a registrar for one plugin. It checks that every capability a device type declares
	 * is registered, and that a capability id is not reused with another interface.
	 *
	 * @param pluginId the providing mod id, for error messages
	 * @return the registrar
	 */
	public NexTechRegistrar registrar(String pluginId) {
		return new NexTechRegistrar() {
			@Override
			public <T> CapabilityKey<T> capability(CapabilityKey<T> key) {
				capabilities.get(key.id()).ifPresentOrElse(existing -> {
					if (existing.type() != key.type()) {
						throw new IllegalArgumentException(pluginId + ": capability " + key.id() + " is already registered with type "
								+ existing.type().getName());
					}
				}, () -> capabilities.register(key));
				return key;
			}

			@Override
			public DeviceType deviceType(DeviceType type) {
				for (CapabilityKey<?> key : type.declaredCapabilities()) {
					CapabilityKey<?> registered = capabilities.get(key.id()).orElseThrow(() -> new IllegalArgumentException(
							pluginId + ": device type " + type.id() + " declares unregistered capability " + key.id()));
					if (registered.type() != key.type()) {
						throw new IllegalArgumentException(pluginId + ": device type " + type.id() + " declares " + key.id()
								+ " with a different interface than registered");
					}
				}
				boolean network = type.declaredCapabilities().stream().anyMatch(k -> k.id().equals(NexTechCapabilities.NETWORK_DEVICE.id()));
				for (CapabilityKey<?> key : type.declaredCapabilities()) {
					if (!network && (key.id().equals(NexTechCapabilities.MESSAGE_RECEIVER.id()) || key.id().equals(NexTechCapabilities.NETWORK_SENDER.id()))) {
						throw new IllegalArgumentException(pluginId + ": device type " + type.id() + " declares " + key.id()
								+ " without " + NexTechCapabilities.NETWORK_DEVICE.id());
					}
				}
				return deviceTypes.register(type);
			}

			@Override
			public AccessPolicy accessPolicy(NamespacedId id, AccessPolicy policy) {
				Objects.requireNonNull(id, "id");
				Objects.requireNonNull(policy, "policy");
				if (frozen) {
					throw new IllegalStateException(pluginId + ": access policies can only be registered during plugin registration");
				}
				if (accessPolicies.containsKey(id)) {
					throw new IllegalArgumentException(pluginId + ": access policy " + id + " is already registered");
				}
				if (accessPolicies.size() >= NetworkLimits.MAX_ACCESS_POLICIES) {
					throw new IllegalArgumentException(pluginId + ": at most " + NetworkLimits.MAX_ACCESS_POLICIES + " access policies");
				}
				accessPolicies.put(id, policy);
				return policy;
			}

			@Override
			public dev.nextech.api.energy.EnergyCableType energyCable(dev.nextech.api.energy.EnergyCableType type) {
				if (frozen) {
					throw new IllegalStateException(pluginId + ": energy cables can only be registered during plugin registration");
				}
				try {
					dev.nextech.mod.cable.CableTypes.register(type);
				} catch (IllegalArgumentException e) {
					throw new IllegalArgumentException(pluginId + ": " + e.getMessage(), e);
				}
				return type;
			}

			@Override
			public dev.nextech.api.laptop.LaptopApp laptopApp(dev.nextech.api.laptop.LaptopApp app) {
				if (frozen) {
					throw new IllegalStateException(pluginId + ": laptop apps can only be registered during plugin registration");
				}
				try {
					dev.nextech.mod.laptop.LaptopApps.addon(new dev.nextech.mod.laptop.AddonApp(app));
				} catch (IllegalArgumentException e) {
					throw new IllegalArgumentException(pluginId + ": " + e.getMessage(), e);
				}
				return app;
			}
		};
	}
}
