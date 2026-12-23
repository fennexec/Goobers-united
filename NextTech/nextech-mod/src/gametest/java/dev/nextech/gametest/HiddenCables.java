package dev.nextech.gametest;

import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.network.NetworkWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;

/** Hidden energy cables for GameTests. A cable block a test sets becomes a hidden cable on the next tick. */
final class HiddenCables {
	private HiddenCables() {
	}

	static CableService service(GameTestHelper helper) {
		return NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
	}

	static CablePos pos(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		return new CablePos(p.getX(), p.getY(), p.getZ());
	}

	/** The energy cell at a position, or {@code null}. */
	static CableService.EnergyCell cell(GameTestHelper helper, BlockPos relative) {
		return service(helper).energyCell(pos(helper, relative));
	}

	/** Takes the hidden cable at a position out. */
	static void cut(GameTestHelper helper, BlockPos relative) {
		CableService.Result result = service(helper).removeEnergy(pos(helper, relative));
		helper.assertTrue(result.done(), Component.literal("cut the cable at " + relative + ": " + result.message()));
	}
}
