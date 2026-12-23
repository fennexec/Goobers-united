package dev.nextech.mod.device;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.feature.FeatureResult;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.NexTechLog;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The declared {@link Feature}s of device types and the only way NexTech reads and sets them. A device's own
 * code runs behind it: what it throws is logged (once per feature) and what it answers is checked, so a faulty
 * addon cannot stop the automations or a server.
 */
public final class Features {
	private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

	private Features() {
	}

	/**
	 * The features a device type declares.
	 *
	 * @param type the type's id
	 * @return the features; none if the type is not registered (its mod was taken out)
	 */
	public static List<Feature> of(NamespacedId type) {
		return NexTechApi.get().deviceTypes().get(type).map(DeviceType::features).orElse(List.of());
	}

	/**
	 * A declared feature.
	 *
	 * @param type    the device type's id
	 * @param feature the feature's id
	 * @return the feature, if declared
	 */
	public static Optional<Feature> find(NamespacedId type, String feature) {
		return NexTechApi.get().deviceTypes().get(type).flatMap(t -> t.feature(feature));
	}

	/**
	 * The device types with a feature of some sort.
	 *
	 * @param which the features meant
	 * @return the type ids
	 */
	public static Set<NamespacedId> types(Predicate<Feature> which) {
		return NexTechApi.get().deviceTypes().entries().stream().filter(t -> t.features().stream().anyMatch(which)).map(DeviceType::id)
				.collect(Collectors.toUnmodifiableSet());
	}

	/** @return a STATE's value now, if known and declared */
	public static Optional<String> state(DeviceHostBlockEntity host, Feature feature) {
		return call(host, feature, d -> d.state(feature.id())).filter(feature.values()::contains);
	}

	/** @return a LEVEL's percentage now, if known */
	public static OptionalInt level(DeviceHostBlockEntity host, Feature feature) {
		int level = call(host, feature, d -> d.level(feature.id())).orElse(-1);
		return level < 0 ? OptionalInt.empty() : OptionalInt.of(Math.min(100, level));
	}

	/**
	 * Sets a state or carries out a command. The caller has checked who asks.
	 *
	 * @param host    the loaded device
	 * @param feature the feature
	 * @param value   the value
	 * @return what happened
	 */
	public static FeatureResult set(DeviceHostBlockEntity host, Feature feature, String value) {
		if (!feature.controllable() || !feature.values().contains(value)) {
			return FeatureResult.refused("not a value of " + feature.label());
		}
		FeatureResult r = call(host, feature, d -> d.set(feature.id(), value)).orElse(FeatureResult.refused("the device is not ready"));
		String text = r.text().replaceAll("[\\p{Cntrl}\u00a7]", "").strip();
		return new FeatureResult(r.done(), !text.isEmpty() ? text : r.done() ? feature.label() + ": " + Feature.label(value) : "not possible now");
	}

	/** @return a readable feature's value for players ("" if unknown or not readable) */
	public static String now(DeviceHostBlockEntity host, Feature feature) {
		return switch (feature.kind()) {
			case STATE -> state(host, feature).map(Feature::label).orElse("");
			case LEVEL -> {
				OptionalInt level = level(host, feature);
				yield level.isPresent() ? level.getAsInt() + "%" : "";
			}
			case COMMAND, EVENT -> "";
		};
	}

	private static <T> Optional<T> call(DeviceHostBlockEntity host, Feature feature, Function<DeviceFeatures, T> what) {
		try {
			return host.capabilities().get(NexTechCapabilities.FEATURES).map(what);
		} catch (RuntimeException | LinkageError e) {
			String name = host.deviceType().id() + "/" + feature.id();
			if (FAILED.add(name)) {
				NexTechLog.MAIN.error("Feature {} failed; it counts as unknown (logged once)", name, e);
			}
			return Optional.empty();
		}
	}
}
