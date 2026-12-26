package dev.nextech.mod.api.machine;

import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Where a machine's moving parts stand. */
class MovingTest {
	private static BuildPlan.Moving moving(float turns, float swing, float phase, Vec3 slide) {
		return new BuildPlan.Moving(ResourceLocation.parse("test:part"), Vec3.ZERO, Direction.Axis.Z, Vec3.ZERO, turns, swing, phase, slide);
	}

	@Test
	void aWheelGoesRound() {
		BuildPlan.Moving wheel = moving(0.5f, 0, 0, Vec3.ZERO);
		assertEquals(0, wheel.angle(0));
		assertEquals(90, wheel.angle(0.5), 1e-4);
		assertEquals(90, wheel.angle(1_000_000.5), 1e-2, "also after a long time");
		assertEquals(Vec3.ZERO, wheel.slid(0.5));
	}

	@Test
	void aBeamRocksAndARodSlidesInStep() {
		BuildPlan.Moving beam = moving(1, 15, 0, Vec3.ZERO);
		assertEquals(15, beam.angle(0.25), 1e-4);
		assertEquals(-15, beam.angle(0.75), 1e-4);
		assertEquals(15, moving(1, 15, 0.25f, Vec3.ZERO).angle(0), 1e-4, "a quarter of a stroke ahead");
		BuildPlan.Moving rod = moving(1, 0, 0, new Vec3(0, 8, 0));
		assertEquals(0, rod.angle(0.25), "it does not turn");
		assertEquals(8, rod.slid(0.25).y, 1e-6);
		assertEquals(0, rod.slid(0.5).y, 1e-6);
	}
}
