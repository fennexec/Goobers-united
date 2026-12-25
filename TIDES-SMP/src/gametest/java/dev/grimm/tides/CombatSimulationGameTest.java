package dev.grimm.tides;

import dev.grimm.tides.content.TidesContent;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/** Every pairing of the classes, in each armor tier, written to build/run/gameTest/combat-sim.csv. */
public class CombatSimulationGameTest {

	@GameTest(maxTicks = 2400)
	public void arbiterVsArbiterInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsBulwarkInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsDrifterInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsMirageInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsArbiterInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsBulwarkInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsDrifterInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsMirageInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsArbiterInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsBulwarkInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsDrifterInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsMirageInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsArbiterInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsBulwarkInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsDrifterInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsMirageInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsNothingInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, null, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsNothingInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, null, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsNothingInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, null, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsNothingInIron(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, null, DuelSimulator.Kit.IRON);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsArbiterInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsBulwarkInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsDrifterInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsMirageInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsArbiterInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsBulwarkInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsDrifterInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsMirageInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsArbiterInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsBulwarkInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsDrifterInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsMirageInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsArbiterInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsBulwarkInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsDrifterInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsMirageInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsNothingInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, null, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsNothingInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, null, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsNothingInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, null, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsNothingInDiamond(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, null, DuelSimulator.Kit.DIAMOND);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsArbiterInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsBulwarkInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsDrifterInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsMirageInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsArbiterInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsBulwarkInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsDrifterInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsMirageInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsArbiterInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsBulwarkInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsDrifterInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsMirageInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsArbiterInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.ARBITER_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsBulwarkInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.BULWARK_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsDrifterInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.DRIFTER_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsMirageInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, TidesContent.MIRAGE_TOTEM, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void arbiterVsNothingInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.ARBITER_TOTEM, null, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void bulwarkVsNothingInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.BULWARK_TOTEM, null, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void drifterVsNothingInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.DRIFTER_TOTEM, null, DuelSimulator.Kit.NETHERITE);
	}

	@GameTest(maxTicks = 2400)
	public void mirageVsNothingInNetherite(GameTestHelper context) {
		DuelSimulator.run(context, TidesContent.MIRAGE_TOTEM, null, DuelSimulator.Kit.NETHERITE);
	}

}
