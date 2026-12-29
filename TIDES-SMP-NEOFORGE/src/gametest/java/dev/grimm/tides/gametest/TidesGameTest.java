package dev.grimm.tides.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

import net.minecraft.gametest.framework.GameTest;

/**
 * Minimal Fabric GameTest to verify the GameTest framework is working.
 * This test runs on the server side and performs basic level initialization checks.
 */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class TidesGameTest {

	/**
	 * Simple game test that verifies the server level can be accessed.
	 * This test will be registered automatically by the Gametest framework.
	 */
	@GameTest(template = "empty")
	public void testServerInitialization(GameTestHelper context) {
		// Verify basic block operations work. (The test's structure block sits at 0, 0, 0.)
		context.assertBlockPresent(Blocks.AIR, 1, 1, 1);
		
		// Test completed successfully
		context.succeed();
	}
}
