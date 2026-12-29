package dev.grimm.tides.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.grimm.tides.ally.AllyCommands;
import dev.grimm.tides.ally.AllyService;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.gametest.framework.GameTest;

import java.util.UUID;

/**
 * Runs the registered {@code /ally} commands on a real server. The fake players are not in the
 * player list, so every target here is resolved the way an offline player would be.
 */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class AllyCommandGameTest {

	private static final UUID FIRST = new UUID(1, 1);
	private static final UUID SECOND = new UUID(1, 2);

	@GameTest(template = "empty")
	public void allyCommands(GameTestHelper context) {
		MinecraftServer server = context.getLevel().getServer();
		AllyService service = AllyService.get(server);
		service.rememberPlayer(FIRST, "CmdFirst");
		service.rememberPlayer(SECOND, "CmdSecond");
		// The test world is kept between runs.
		service.removeAlly(FIRST, SECOND);
		service.denyRequest(SECOND, FIRST);

		CommandSourceStack first = source(context, FIRST, "CmdFirst");
		CommandSourceStack second = source(context, SECOND, "CmdSecond");

		// Through the server itself, to prove the mod registered the commands.
		server.getCommands().performPrefixedCommand(first, "/ally request CmdSecond");
		context.assertTrue(service.getIncomingRequesters(SECOND).contains(FIRST), "/ally is not registered on the server");
		service.denyRequest(SECOND, FIRST);

		check(context, first, "ally request CmdFirst", 0);
		check(context, first, "ally request NobodyHere", 0);
		check(context, first, "ally accept CmdSecond", 0);
		check(context, first, "ally request cmdsecond", 1);
		check(context, first, "ally request CmdSecond", 0);
		check(context, second, "ally request CmdFirst", 0);
		check(context, second, "ally list", 1);
		check(context, second, "ally deny CmdFirst", 1);
		check(context, first, "ally request CmdSecond", 1);
		check(context, second, "ally accept CmdFirst", 1);
		context.assertTrue(service.areAllies(FIRST, SECOND), "Accept did not ally");
		check(context, first, "ally list", 1);
		check(context, first, "ally remove CmdSecond", 1);
		context.assertTrue(!service.areAllies(SECOND, FIRST), "Remove was one-sided");
		check(context, second, "ally remove CmdFirst", 0);

		// The server console is not a player.
		try {
			dispatcher().execute("ally list", server.createCommandSourceStack());
			context.assertTrue(false, "Console was accepted");
		} catch (CommandSyntaxException expected) {
			context.succeed();
		}
	}

	/** Minecraft exposes no dispatcher getter, so results are read from a separate one. */
	private static CommandDispatcher<CommandSourceStack> dispatcher() {
		CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
		AllyCommands.register(dispatcher);
		return dispatcher;
	}

	private static CommandSourceStack source(GameTestHelper context, UUID id, String name) {
		return net.neoforged.neoforge.common.util.FakePlayerFactory.get(context.getLevel(), new GameProfile(id, name)).createCommandSourceStack();
	}

	private static void check(GameTestHelper context, CommandSourceStack source, String command, int expected) {
		try {
			int result = dispatcher().execute(command, source);
			context.assertTrue(result == expected, "/" + command + " returned " + result);
		} catch (CommandSyntaxException e) {
			context.assertTrue(false, "/" + command + ": " + e.getMessage());
		}
	}
}
