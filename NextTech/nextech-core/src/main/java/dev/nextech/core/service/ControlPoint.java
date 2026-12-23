package dev.nextech.core.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A control point a server's owner exposes (M11.3): one device, by its stable device id, and one
 * capability. Laptops name it by its own random {@link #id}, so a point removed and added again is
 * a new point, and a stale button refers to nothing. A copied or replaced device has another id, so
 * an exposure never follows a block position.
 *
 * @param id         the exposure's own id (random, made by the server)
 * @param target     the device's id
 * @param capability what may be done to it
 * @param name       the device's name when exposed (display only)
 */
public record ControlPoint(UUID id, UUID target, ControlCapability capability, String name) {
	/** Most control points per server. */
	public static final int MAX_POINTS = 16;
	/** Longest saved name, characters. */
	public static final int MAX_NAME = 24;

	public ControlPoint {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(target, "target");
		Objects.requireNonNull(capability, "capability");
		name = ServiceText.clean(name, MAX_NAME);
	}

	/**
	 * Saved points as loaded: one per id and one per device and capability (the first kept), at most
	 * {@link #MAX_POINTS}.
	 *
	 * @param saved the points
	 * @return the points kept
	 */
	public static List<ControlPoint> load(List<ControlPoint> saved) {
		Set<UUID> ids = new HashSet<>();
		Set<String> pairs = new HashSet<>();
		List<ControlPoint> out = new ArrayList<>();
		for (ControlPoint p : saved) {
			if (out.size() < MAX_POINTS && ids.add(p.id()) && pairs.add(p.target() + "/" + p.capability().wire())) {
				out.add(p);
			}
		}
		return List.copyOf(out);
	}

	/** @return how many saved points {@link #load} drops */
	public static int dropped(List<ControlPoint> saved) {
		return saved.size() - load(saved).size();
	}

	/**
	 * Adds a point.
	 *
	 * @param points the current points (valid)
	 * @param point  the new point
	 * @return the new points, or empty if that device and capability are exposed already or {@link #MAX_POINTS} are used
	 */
	public static Optional<List<ControlPoint>> add(List<ControlPoint> points, ControlPoint point) {
		if (points.size() >= MAX_POINTS || points.stream().anyMatch(p -> p.id().equals(point.id())
				|| p.target().equals(point.target()) && p.capability().equals(point.capability()))) {
			return Optional.empty();
		}
		List<ControlPoint> out = new ArrayList<>(points);
		out.add(point);
		return Optional.of(List.copyOf(out));
	}

	/**
	 * Removes a point: from then on no request names it.
	 *
	 * @param points the current points
	 * @param id     the point's id
	 * @return the new points, or empty if there is no such point
	 */
	public static Optional<List<ControlPoint>> remove(List<ControlPoint> points, UUID id) {
		if (points.stream().noneMatch(p -> p.id().equals(id))) {
			return Optional.empty();
		}
		return Optional.of(points.stream().filter(p -> !p.id().equals(id)).toList());
	}

	/**
	 * A point by its id.
	 *
	 * @param points the points
	 * @param id     the id
	 * @return the point, if exposed
	 */
	public static Optional<ControlPoint> find(List<ControlPoint> points, UUID id) {
		return points.stream().filter(p -> p.id().equals(id)).findFirst();
	}
}
