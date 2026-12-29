package dev.grimm.tides.gametest;

import dev.grimm.tides.ally.AllyService;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;

import net.minecraft.gametest.framework.GameTest;

import java.util.UUID;

/** Checks the ally system against a real server's world data. */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class AllyGameTest {

	@GameTest(template = "empty")
	public void alliancesUseServerWorldData(GameTestHelper context) {
		UUID first = new UUID(0, 1);
		UUID second = new UUID(0, 2);
		AllyService service = AllyService.get(context.getLevel().getServer());
		// The test world is kept between runs, so reset what this test creates.
		service.removeAlly(first, second);
		service.denyRequest(first, new UUID(0, 3));

		service.sendRequest(first, second);
		service.acceptRequest(second, first);
		service.sendRequest(new UUID(0, 3), first);

		// A second lookup must see the same data.
		context.assertTrue(AllyService.get(context.getLevel().getServer()).areAllies(second, first), "Alliance not found in world data");
		context.succeed();
	}
}
