package dev.grimm.tides.contract;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.grimm.tides.ally.AllyService;
import dev.grimm.tides.data.SavedDataFiles;
import dev.grimm.tides.vfx.TidesMoments;
import dev.grimm.tides.platform.ServerLifecycleEvents;
import dev.grimm.tides.platform.ServerTickEvents;
import dev.grimm.tides.platform.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The {@code /contract} commands. Anyone may read any contract; rules live in {@link ContractBook}. */
public final class ContractCommands {

	private static final String ID = "id";
	private static final String VALUE = "value";

	private interface Action {
		void run(Context context) throws CommandSyntaxException;
	}

	/** Everything a command needs. */
	private record Context(CommandContext<CommandSourceStack> command, ContractBook book, ServerPlayer player) {
		UUID self() {
			return player.getUUID();
		}

		int id() {
			return IntegerArgumentType.getInteger(command, ID);
		}

		String value() {
			return StringArgumentType.getString(command, VALUE);
		}

		MinecraftServer server() {
			return command.getSource().getServer();
		}
	}

	private ContractCommands() {}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> SavedDataFiles.load(dev.grimm.tides.platform.DataStorage.of(server),
				dev.grimm.tides.platform.DataStorage.folder(server), ContractBook.TYPE.id(), ContractBook.TYPE, book -> {}));
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % 20 != 0) {
				return;
			}
			for (Contract contract : book(server).expire(System.currentTimeMillis())) {
				notify(server, contract, "Contract #" + contract.id() + " \"" + contract.title() + "\" has expired.");
				dev.grimm.tides.platform.DataStorage.of(server).scheduleSave();
			}
		});
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			UUID self = listener.player.getUUID();
			List<String> waiting = book(server).all().stream().filter(c -> c.awaits(self))
					.map(c -> "#" + c.id()).toList();
			if (!waiting.isEmpty()) {
				listener.player.sendSystemMessage(Component.literal("Contracts awaiting your answer: "
						+ String.join(", ", waiting) + ". See /contract view <id>."));
			}
		});
	}

	public static ContractBook book(MinecraftServer server) {
		return dev.grimm.tides.platform.DataStorage.of(server).computeIfAbsent(ContractBook.TYPE);
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		var root = Commands.literal("contract");
		root.then(Commands.literal("create").then(Commands.argument(VALUE, StringArgumentType.greedyString())
				.executes(c -> run(c, x -> {
					Contract contract = x.book().create(x.self(), x.value(), System.currentTimeMillis());
					say(x, "Created contract #" + contract.id() + ". Add participants, terms, consequences and a "
							+ "duration or condition, then every participant accepts it.");
				}))));

		root.then(withValue("invite", StringArgumentType.word(), x -> {
			x.book().invite(x.id(), x.self(), player(x), System.currentTimeMillis());
			changed(x, x.value() + " was added to");
		}));
		root.then(withValue("uninvite", StringArgumentType.word(), x -> {
			x.book().uninvite(x.id(), x.self(), player(x), System.currentTimeMillis());
			changed(x, x.value() + " was removed from");
		}));
		root.then(withValue("witness", StringArgumentType.word(), x -> {
			x.book().addWitness(x.id(), x.self(), player(x), System.currentTimeMillis());
			changed(x, x.value() + " now witnesses");
		}));
		root.then(edit("term", Contract.ChangeType.ADD_TERM));
		root.then(edit("removeterm", Contract.ChangeType.REMOVE_TERM));
		root.then(edit("consequences", Contract.ChangeType.CONSEQUENCES));
		root.then(edit("condition", Contract.ChangeType.CONDITION));
		root.then(edit("duration", Contract.ChangeType.DURATION));
		root.then(withId("withdraw", x -> {
			Contract contract = x.book().get(x.id());
			x.book().withdraw(x.id(), x.self());
			notify(x.server(), contract, "The proposed contract #" + contract.id() + " was withdrawn.");
			say(x, "Withdrawn.");
		}));

		root.then(withRevision("accept", (x, revision) -> {
			x.book().accept(x.id(), x.self(), revision, System.currentTimeMillis());
			Contract contract = x.book().get(x.id());
			if (contract.status() == ContractStatus.ACTIVE) {
				for (UUID party : contract.parties()) {
					ServerPlayer online = x.server().getPlayerList().getPlayer(party);
					if (online != null) {
						TidesMoments.witnessed(online);
					}
				}
			}
			changed(x, contract.status() == ContractStatus.ACTIVE
					? "The deities witness it: now active is" : x.player().getScoreboardName() + " accepted");
		}));
		root.then(withId("decline", x -> {
			x.book().decline(x.id(), x.self(), System.currentTimeMillis());
			changed(x, x.player().getScoreboardName() + " declined");
		}));

		var change = Commands.literal("change");
		change.then(proposal("addterm", Contract.ChangeType.ADD_TERM));
		change.then(proposal("removeterm", Contract.ChangeType.REMOVE_TERM));
		change.then(proposal("consequences", Contract.ChangeType.CONSEQUENCES));
		change.then(proposal("condition", Contract.ChangeType.CONDITION));
		change.then(proposal("duration", Contract.ChangeType.DURATION));
		root.then(change);

		var conclude = Commands.literal("conclude");
		var concludeId = Commands.argument(ID, IntegerArgumentType.integer(1));
		for (Contract.ChangeType type : List.of(Contract.ChangeType.FULFILLED, Contract.ChangeType.BROKEN,
				Contract.ChangeType.EXPIRED)) {
			concludeId.then(Commands.literal(type.name().toLowerCase(Locale.ROOT)).executes(c -> run(c, x -> {
				x.book().proposeChange(x.id(), x.self(), type, "", System.currentTimeMillis());
				afterChange(x);
			})));
		}
		root.then(conclude.then(concludeId));

		root.then(withRevision("agree", (x, revision) -> {
			x.book().agree(x.id(), x.self(), revision, System.currentTimeMillis());
			changed(x, x.player().getScoreboardName() + " agreed to a change of");
		}));
		root.then(withId("reject", x -> {
			x.book().reject(x.id(), x.self(), System.currentTimeMillis());
			changed(x, x.player().getScoreboardName() + " rejected a change of");
		}));

		root.then(withId("view", ContractCommands::view));
		root.then(Commands.literal("list").executes(c -> run(c, x -> list(x, false)))
				.then(Commands.literal("all").executes(c -> run(c, x -> list(x, true)))));
		dispatcher.register(root);
	}

	private static LiteralArgumentBuilder<CommandSourceStack> withId(String literal, Action action) {
		return Commands.literal(literal).then(Commands.argument(ID, IntegerArgumentType.integer(1))
				.executes(c -> run(c, action)));
	}

	private static LiteralArgumentBuilder<CommandSourceStack> withValue(String literal, ArgumentType<String> type,
			Action action) {
		return Commands.literal(literal).then(Commands.argument(ID, IntegerArgumentType.integer(1))
				.then(Commands.argument(VALUE, type).executes(c -> run(c, action))));
	}

	private interface RevisionAction {
		void run(Context context, int revision);
	}

	private static LiteralArgumentBuilder<CommandSourceStack> withRevision(String literal, RevisionAction action) {
		return Commands.literal(literal).then(Commands.argument(ID, IntegerArgumentType.integer(1))
				.then(Commands.argument("revision", IntegerArgumentType.integer(1))
						.executes(c -> run(c, x -> action.run(x, IntegerArgumentType.getInteger(c, "revision"))))));
	}

	private static LiteralArgumentBuilder<CommandSourceStack> edit(String literal, Contract.ChangeType type) {
		return withValue(literal, StringArgumentType.greedyString(), x -> {
			x.book().edit(x.id(), x.self(), type, stored(type, x.value()), System.currentTimeMillis());
			changed(x, "The wording changed (accept again) of");
		});
	}

	private static LiteralArgumentBuilder<CommandSourceStack> proposal(String literal, Contract.ChangeType type) {
		return withValue(literal, StringArgumentType.greedyString(), x -> {
			x.book().proposeChange(x.id(), x.self(), type, stored(type, x.value()), System.currentTimeMillis());
			afterChange(x);
		});
	}

	private static void afterChange(Context x) {
		Contract contract = x.book().get(x.id());
		changed(x, x.player().getScoreboardName() + " proposed a change (/contract agree " + contract.id() + " "
				+ contract.revision() + ") to");
	}

	/** Durations are typed as 7d but stored in milliseconds. */
	private static String stored(Contract.ChangeType type, String typed) {
		return type == Contract.ChangeType.DURATION ? Long.toString(Durations.parse(typed)) : typed;
	}

	private static int run(CommandContext<CommandSourceStack> command, Action action) throws CommandSyntaxException {
		CommandSourceStack source = command.getSource();
		ServerPlayer player = source.getPlayerOrException();
		try {
			action.run(new Context(command, book(source.getServer()), player));
		} catch (ContractException e) {
			source.sendFailure(Component.literal(e.getMessage()));
			return 0;
		}
		dev.grimm.tides.platform.DataStorage.of(source.getServer()).scheduleSave();
		return 1;
	}

	/** The player named by the value argument, who may be offline. */
	private static UUID player(Context x) {
		String name = x.value();
		ServerPlayer online = x.server().getPlayerList().getPlayerByName(name);
		if (online != null) {
			return online.getUUID();
		}
		AllyService names = AllyService.get(x.server());
		return names.findByName(name, names.knownPlayers())
				.orElseThrow(() -> new ContractException("No player named " + name + " has joined this world."));
	}

	/** Confirm to the actor and tell everyone else involved. */
	private static void changed(Context x, String what) {
		Contract contract = x.book().get(x.id());
		String message = what + " contract #" + contract.id() + " \"" + contract.title() + "\""
				+ " [" + contract.status().name().toLowerCase(Locale.ROOT) + ", revision " + contract.revision() + "]";
		say(x, message);
		notify(x.server(), contract, message, x.self());
	}

	private static void notify(MinecraftServer server, Contract contract, String message, UUID... except) {
		Set<UUID> involved = new LinkedHashSet<>(contract.parties());
		involved.addAll(contract.witnesses());
		for (UUID id : except) {
			involved.remove(id);
		}
		for (UUID id : involved) {
			ServerPlayer online = server.getPlayerList().getPlayer(id);
			if (online != null) {
				online.sendSystemMessage(Component.literal(message));
			}
		}
	}

	private static void view(Context x) {
		Contract c = x.book().get(x.id());
		AllyService names = AllyService.get(x.server());
		say(x, "Contract #" + c.id() + " \"" + c.title() + "\" ["
				+ c.status().name().toLowerCase(Locale.ROOT) + ", revision " + c.revision() + "]");
		say(x, "Creator: " + names.nameOf(c.creator()));
		say(x, "Participants: " + c.parties().stream()
				.map(id -> names.nameOf(id) + (c.accepted().contains(id) ? " (accepted)" : ""))
				.sorted().collect(Collectors.joining(", ")));
		if (!c.witnesses().isEmpty()) {
			say(x, "Witnesses: " + names(names, c.witnesses()));
		}
		for (int i = 0; i < c.terms().size(); i++) {
			say(x, "Term " + (i + 1) + ": " + c.terms().get(i));
		}
		say(x, "Consequences of breaking it: " + (c.consequences().isEmpty() ? "(not set)" : c.consequences()));
		if (c.durationMillis() > 0) {
			say(x, "Duration: " + Durations.format(c.durationMillis()) + (c.expiresAt() > 0
					&& c.status() == ContractStatus.ACTIVE
					? ", " + Durations.format(c.expiresAt() - System.currentTimeMillis()) + " left" : ""));
		} else {
			say(x, "Ends when: " + (c.condition().isEmpty() ? "(not set)" : c.condition()));
		}
		c.change().ifPresent(change -> say(x, "Waiting: " + ContractBook.describe(change.type(), change.value())
				+ ". Agreed: " + names(names, change.agreed())));
		say(x, "Record:");
		for (Contract.Event event : c.history()) {
			say(x, "- " + event.player().map(id -> names.nameOf(id) + ": ").orElse("") + event.text());
		}
	}

	private static void list(Context x, boolean all) {
		List<String> lines = x.book().all().stream()
				.filter(c -> all || c.parties().contains(x.self()) || c.witnesses().contains(x.self()))
				.map(c -> "#" + c.id() + " \"" + c.title() + "\" [" + c.status().name().toLowerCase(Locale.ROOT)
						+ "]" + (c.awaits(x.self()) ? " - awaiting you" : ""))
				.toList();
		if (lines.isEmpty()) {
			say(x, all ? "There are no contracts." : "You have no contracts. /contract list all shows everyone's.");
		}
		lines.forEach(line -> say(x, line));
	}

	private static String names(AllyService names, Collection<UUID> ids) {
		return ids.stream().map(names::nameOf).sorted().collect(Collectors.joining(", "));
	}

	private static void say(Context x, String message) {
		x.command().getSource().sendSuccess(() -> Component.literal(message), false);
	}
}
