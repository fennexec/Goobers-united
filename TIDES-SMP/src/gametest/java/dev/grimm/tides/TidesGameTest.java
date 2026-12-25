package dev.grimm.tides;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

/**
 * Minimal Fabric GameTest to verify the GameTest framework is working.
 * This test runs on the server side and performs basic level initialization checks.
 */
public class TidesGameTest {

	/**
	 * Simple game test that verifies the server level can be accessed.
	 * This test will be registered automatically by the Gametest framework.
	 */
	@GameTest
	public void testServerInitialization(GameTestHelper context) {
		// Verify basic block operations work
		context.assertBlockPresent(Blocks.AIR, 0, 0, 0);
		
		// Test completed successfully
		context.succeed();
	}
}
