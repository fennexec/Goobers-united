package dev.grimm.tides.ally;

import com.mojang.brigadier.CommandDispatcher;
import dev.grimm.tides.lifesteal.LifestealService;
import dev.grimm.tides.vfx.TidesMoments;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * The {@code /ally} commands. They always act for the player who runs them, and all rules are
 * enforced by {@link AllyService}. Text is sent literally, so clients need no translations.
 */
public final class AllyCommands {

	private static final String PLAYER = "player";

	private AllyCommands() {}

	private interface Action {
		int run(CommandSourceStack source, AllyService service, ServerPlayer player, UUID target, String name);
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("ally")
				.then(withPlayer("request", (service, self) -> service.knownPlayers().stream()
						.filter(id -> !id.equals(self)).toList(), AllyCommands::request))
				.then(withPlayer("accept", AllyService::getIncomingRequesters, AllyCommands::accept))
				.then(withPlayer("deny", AllyService::getIncomingRequesters, AllyCommands::deny))
				.then(withPlayer("remove", AllyService::getAllies, AllyCommands::remove))
				.then(Commands.literal("list").executes(context -> list(context.getSource()))));
	}

	/** Record the player's name and remind them of requests that arrived while they were away. */
	public static void onJoin(MinecraftServer server, ServerPlayer player) {
		AllyService service = AllyService.get(server);
		service.rememberPlayer(player.getUUID(), player.getScoreboardName());
		List<UUID> requesters = service.getIncomingRequesters(player.getUUID());
		if (!requesters.isEmpty()) {
			player.sendSystemMessage(Component.literal("Pending ally requests from " + names(service, requesters)
					+ ". Use /ally accept <player> or /ally deny <player>."));
		}
	}

	/**
	 * A subcommand taking a player name. {@code candidates} are the players the name may refer to,
	 * and are offered as suggestions.
	 */
	private static LiteralArgumentBuilder<CommandSourceStack> withPlayer(String literal,
			BiFunction<AllyService, UUID, Collection<UUID>> candidates, Action action) {
		// Minecraft only accepts its own suggestion types; this one is computed on the server.
		SuggestionProvider<CommandSourceStack> suggestions = SuggestionProviders.serverOnly((server, context, builder) -> {
			Entity entity = context.getSource().entity();
			if (entity != null) {
				AllyService service = AllyService.get(server);
				for (UUID id : candidates.apply(service, entity.getUUID())) {
					String name = service.nameOf(id);
					if (name.toLowerCase().startsWith(builder.getRemainingLowerCase())) {
						builder.suggest(name);
					}
				}
			}
			return builder.buildFuture();
		});
		return Commands.literal(literal).then(Commands.argument(PLAYER, StringArgument.word())
				.suggests(suggestions)
				.executes(context -> {
					CommandSourceStack source = context.getSource();
					ServerPlayer player = source.getPlayerOrException();
					AllyService service = AllyService.get(source.getServer());
					String typed = StringArgument.getString(context, PLAYER);

					// Prefer whoever currently holds the name, then the recorded names.
					Collection<UUID> allowed = candidates.apply(service, player.getUUID());
					ServerPlayer online = source.getServer().getPlayerList().getPlayerByName(typed);
					Optional<UUID> target = online != null ? Optional.of(online.getUUID())
							: service.findByName(typed, allowed)
									.or(() -> service.findByName(typed, service.knownPlayers()));
					if (target.isEmpty()) {
						return fail(source, "No player named " + typed + " has joined this world.");
					}
					return action.run(source, service, player, target.get(), service.nameOf(target.get()));
				}));
	}

	private static int request(CommandSourceStack source, AllyService service, ServerPlayer player, UUID target,
			String name) {
		return switch (service.sendRequest(player.getUUID(), target)) {
			case SUCCESS -> {
				String sender = player.getScoreboardName();
				notify(source, target, sender + " wants to be your ally. Use /ally accept " + sender
						+ " or /ally deny " + sender + ".");
				yield succeed(source, "Ally request sent to " + name + ".");
			}
			case SELF -> fail(source, "You cannot ally with yourself.");
			case ALREADY_ALLIES -> fail(source, "You are already allies with " + name + ".");
			case ALREADY_SENT -> fail(source, "You already sent " + name + " a request.");
			case ALREADY_RECEIVED -> fail(source, name + " already sent you a request. Use /ally accept " + name + ".");
			case NO_REQUEST, NOT_ALLIES -> throw new IllegalStateException("Unexpected result for a request");
		};
	}

	private static int accept(CommandSourceStack source, AllyService service, ServerPlayer player, UUID target,
			String name) {
		if (service.acceptRequest(player.getUUID(), target) != AllyService.Result.SUCCESS) {
			return fail(source, "You have no pending request from " + name + ".");
		}
		notify(source, target, player.getScoreboardName() + " accepted your ally request. You are now allies.");
		ServerPlayer other = source.getServer().getPlayerList().getPlayer(target);
		if (other != null) {
			TidesMoments.allied(player, other);
		}
		return succeed(source, "You are now allies with " + name + ".");
	}

	private static int deny(CommandSourceStack source, AllyService service, ServerPlayer player, UUID target,
			String name) {
		if (service.denyRequest(player.getUUID(), target) != AllyService.Result.SUCCESS) {
			return fail(source, "You have no pending request from " + name + ".");
		}
		notify(source, target, player.getScoreboardName() + " denied your ally request.");
		return succeed(source, "Denied the ally request from " + name + ".");
	}

	private static int remove(CommandSourceStack source, AllyService service, ServerPlayer player, UUID target,
			String name) {
		if (service.removeAlly(player.getUUID(), target) != AllyService.Result.SUCCESS) {
			return fail(source, "You are not allies with " + name + ".");
		}
		// Lifesteal treats recent allies as allies, so parting cannot be used to farm.
		LifestealService.ledger(source.getServer()).recordParting(player.getUUID(), target, System.currentTimeMillis());
		notify(source, target, player.getScoreboardName() + " ended your alliance.");
		return succeed(source, "You are no longer allies with " + name + ".");
	}

	private static int list(CommandSourceStack source) throws CommandSyntaxException {
		UUID self = source.getPlayerOrException().getUUID();
		MinecraftServer server = source.getServer();
		AllyService service = AllyService.get(server);

		List<UUID> allies = service.getAllies(self);
		succeed(source, allies.isEmpty() ? "You have no allies."
				: "Allies (" + allies.size() + "): " + allies.stream()
						.map(id -> service.nameOf(id) + (server.getPlayerList().getPlayer(id) != null ? " (online)" : " (offline)"))
						.sorted().collect(Collectors.joining(", ")));

		List<UUID> incoming = service.getIncomingRequesters(self);
		if (!incoming.isEmpty()) {
			succeed(source, "Requests received: " + names(service, incoming));
		}
		List<UUID> outgoing = service.getRequestedPlayers(self);
		if (!outgoing.isEmpty()) {
			succeed(source, "Requests sent: " + names(service, outgoing));
		}
		return 1;
	}

	private static String names(AllyService service, List<UUID> players) {
		return players.stream().map(service::nameOf).sorted().collect(Collectors.joining(", "));
	}

	/** Tell the other player, if they are online. */
	private static void notify(CommandSourceStack source, UUID player, String message) {
		ServerPlayer online = source.getServer().getPlayerList().getPlayer(player);
		if (online != null) {
			online.sendSystemMessage(Component.literal(message));
		}
	}

	private static int succeed(CommandSourceStack source, String message) {
		source.sendSuccess(() -> Component.literal(message), false);
		return 1;
	}

	private static int fail(CommandSourceStack source, String message) {
		source.sendFailure(Component.literal(message));
		return 0;
	}
}
