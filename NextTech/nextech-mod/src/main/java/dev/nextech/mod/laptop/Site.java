package dev.nextech.mod.laptop;

import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.OwnerKey;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The laptop's "site": the devices around it that belong to the same player. Apps use it to decide
 * what they show and what they may be asked about. A server (M11) has a site too, the same way:
 * every method takes any device host, the laptop being the usual one. It reads only the device registry (records,
 * not blocks), and only those of the chunks around it, so it loads nothing and does not cost more on a large server.
 */
public final class Site {
	/** How far the site reaches from the laptop, blocks. */
	public static final int RADIUS = 96;

	private Site() {
	}

	/**
	 * The devices of the laptop's owner (or, for a deliberately unowned laptop, unowned devices) in
	 * its dimension within {@link #RADIUS} blocks, nearest first. Includes unloaded ones (their
	 * records), and the laptop itself. Matching uses {@link OwnerKey}: a device (or laptop) whose
	 * ownership is unknown matches nothing but itself (docs/BATTERY_BANKS.md §8.8).
	 *
	 * @param laptop the laptop
	 * @return the records
	 */
	public static List<DeviceInfo> devices(DeviceHostBlockEntity laptop) {
		OwnerKey key = ownerKey(laptop);
		Optional<dev.nextech.api.device.DeviceId> self = laptop.deviceId();
		return nearby(laptop, info -> self.map(info.id()::equals).orElse(false) || key.matches(info));
	}

	/**
	 * The laptop's ownership as a matching key.
	 *
	 * @param laptop the laptop
	 * @return its key; {@link OwnerKey#UNKNOWN} if it is not bound
	 */
	public static OwnerKey ownerKey(DeviceHostBlockEntity laptop) {
		return laptop.deviceId().flatMap(id -> NexTechRuntime.devices().flatMap(d -> d.find(id))).map(OwnerKey::of).orElse(OwnerKey.UNKNOWN);
	}

	/**
	 * The laptop's owner.
	 *
	 * @param laptop the laptop
	 * @return its owner, empty if it has none (or is not bound)
	 */
	public static Optional<UUID> owner(DeviceHostBlockEntity laptop) {
		return laptop.deviceId().flatMap(id -> NexTechRuntime.devices().flatMap(d -> d.find(id))).flatMap(DeviceInfo::owner);
	}

	/**
	 * Every device record in the laptop's dimension within {@link #RADIUS} blocks that passes a
	 * filter, nearest first. A twin or quad generator is one device here: only its leading block is given.
	 *
	 * @param laptop the laptop
	 * @param filter which records
	 * @return the records
	 */
	public static List<DeviceInfo> nearby(DeviceHostBlockEntity laptop, java.util.function.Predicate<DeviceInfo> filter) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		if (devices.isEmpty() || laptop.deviceId().isEmpty() || laptop.getLevel() == null) {
			return List.of();
		}
		BlockPos here = laptop.getBlockPos();
		long r2 = (long) RADIUS * RADIUS;
		dev.nextech.api.id.NamespacedId dimension = dev.nextech.api.id.NamespacedId.parse(laptop.getLevel().dimension().location().toString());
		dev.nextech.core.device.DeviceRegistry registry = devices.get().registry();
		List<DeviceInfo> out = new ArrayList<>();
		for (int cx = (here.getX() - RADIUS) >> 4; cx <= (here.getX() + RADIUS) >> 4; cx++) {
			for (int cz = (here.getZ() - RADIUS) >> 4; cz <= (here.getZ() + RADIUS) >> 4; cz++) {
				for (DeviceInfo info : registry.recordsIn(new dev.nextech.core.device.ChunkKey(dimension, cx, cz))) {
					if (info.status() != dev.nextech.api.device.DeviceStatus.STOWED && !partOfAnother(devices.get(), info) && distanceSq(info.location(), here) <= r2 && filter.test(info)) {
						out.add(info);
					}
				}
			}
		}
		out.sort(Comparator.<DeviceInfo>comparingLong(i -> distanceSq(i.location(), here)).thenComparing(DeviceInfo::id));
		return out;
	}

	/** Whether a device is a block of a twin or quad generator that another one stands for (known for unloaded ones too). */
	private static boolean partOfAnother(DeviceManager devices, DeviceInfo info) {
		dev.nextech.api.id.NamespacedId generator = dev.nextech.mod.content.energy.EnergyDeviceTypes.GENERATOR.id();
		return info.typeId().equals(generator) && devices.states().get(info.id(), dev.nextech.mod.content.energy.GeneratorState.SPEC).lead()
				.flatMap(lead -> devices.find(new dev.nextech.api.device.DeviceId(lead))).isPresent();
	}

	private static long distanceSq(DeviceLocation l, BlockPos p) {
		long dx = (long) l.x() - p.getX();
		long dy = (long) l.y() - p.getY();
		long dz = (long) l.z() - p.getZ();
		return dx * dx + dy * dy + dz * dz;
	}

	/** @return "x y z" */
	public static String where(DeviceLocation l) {
		return l.x() + " " + l.y() + " " + l.z();
	}
}
