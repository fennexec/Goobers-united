package dev.grimm.tides.gametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.grimm.tides.contract.Contract;
import dev.grimm.tides.contract.ContractBook;
import dev.grimm.tides.contract.ContractCommands;
import dev.grimm.tides.contract.ContractStatus;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import net.minecraft.gametest.framework.GameTest;

/** Drives a contract through its life with the real {@code /contract} commands. */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class ContractGameTest {

	@GameTest(template = "empty")
	public void contractCommands(GameTestHelper context) {
		ServerPlayer first = TestPlayers.join(context);
		ServerPlayer second = TestPlayers.join(context);
		ServerPlayer outsider = TestPlayers.join(context);
		var server = context.getLevel().getServer();
		var names = dev.grimm.tides.ally.AllyService.get(server);
		// Mock players share a name, so the second is addressed by a recorded one, as when offline.
		// Names are kept in the world between runs, so this one must be new each time.
		names.rememberPlayer(second.getUUID(), "P" + second.getUUID().toString().substring(0, 12).replace("-", ""));
		String partner = names.nameOf(second.getUUID());

		ContractBook book = ContractCommands.book(server);
		run(context, first, "contract create Iron for bread", 1);
		int id = book.all().getLast().id();
		run(context, first, "contract invite " + id + " " + partner, 1);
		run(context, second, "contract term " + id + " Only the creator may write", 0);
		run(context, first, "contract term " + id + " Give 10 iron, receive 20 bread", 1);
		run(context, first, "contract consequences " + id + " The bread debt doubles", 1);
		run(context, first, "contract accept " + id + " " + book.get(id).revision(), 0);
		run(context, first, "contract duration " + id + " 7d", 1);
		run(context, first, "contract accept " + id + " " + book.get(id).revision(), 1);
		check(context, book.get(id).status() == ContractStatus.PROPOSED, "Active with one acceptance");
		run(context, second, "contract accept " + id + " 1", 0);
		run(context, outsider, "contract accept " + id + " " + book.get(id).revision(), 0);
		run(context, second, "contract accept " + id + " " + book.get(id).revision(), 1);
		check(context, book.get(id).status() == ContractStatus.ACTIVE, "Not active");

		// Anyone can read it.
		run(context, outsider, "contract view " + id, 1);
		run(context, outsider, "contract list all", 1);

		run(context, first, "contract change addterm " + id + " Also some carrots", 1);
		check(context, book.get(id).terms().size() == 1, "Changed without the other side");
		run(context, second, "contract agree " + id + " " + book.get(id).revision(), 1);
		check(context, book.get(id).terms().size() == 2, "Acknowledged change not applied");

		run(context, second, "contract conclude " + id + " broken", 1);
		check(context, book.get(id).status() == ContractStatus.ACTIVE, "Broken on one word");
		run(context, first, "contract agree " + id + " " + book.get(id).revision(), 1);
		check(context, book.get(id).status() == ContractStatus.BROKEN, "Not recorded as broken");
		run(context, first, "contract withdraw " + id, 0);

		var saved = ContractBook.CODEC.encodeStart(NbtOps.INSTANCE, book).getOrThrow();
		Contract loaded = ContractBook.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow().get(id);
		check(context, loaded.status() == ContractStatus.BROKEN && loaded.terms().size() == 2
				&& loaded.history().equals(book.get(id).history()), "Contract changed when saved and loaded");

		TestPlayers.remove(context, first, second, outsider);
		context.succeed();
	}

	private static void run(GameTestHelper context, ServerPlayer player, String command, int expected) {
		CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
		ContractCommands.register(dispatcher);
		try {
			int result = dispatcher.execute(command, player.createCommandSourceStack());
			check(context, result == expected, "/" + command + " returned " + result);
		} catch (CommandSyntaxException e) {
			check(context, false, "/" + command + ": " + e.getMessage());
		}
	}

	private static void check(GameTestHelper context, boolean condition, String message) {
		context.assertTrue(condition, message);
	}
}
