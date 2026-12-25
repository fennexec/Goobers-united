package dev.grimm.tides.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The outlines Blood Sight shows. Only this client knows about them. */
public final class BloodSight {

	/** The server resends every quarter second; silence means the sight has ended. */
	private static final int KEEP_TICKS = 15;

	private static final Set<Integer> SEEN = new HashSet<>();
	private static int left;

	private BloodSight() {}

	static void show(List<Integer> entities) {
		SEEN.clear();
		SEEN.addAll(entities);
		left = KEEP_TICKS;
	}

	static void tick(Minecraft client) {
		if (left > 0 && (--left == 0 || client.level == null)) {
			SEEN.clear();
		}
	}

	public static boolean sees(Entity entity) {
		return !SEEN.isEmpty() && SEEN.contains(entity.getId());
	}
}
