package dev.grimm.tides.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * The small toolkit every Tides command is built from, so they all behave alike: one permission
 * check, an optional trailing {@code [targets]} that defaults to yourself, suggestions for patrons and abilities,
 * and one way to answer.
 */
final class Cmd {

	static final String TARGETS = "targets";

	private Cmd() {}

	static Predicate<CommandSourceStack> operator() {
		return Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS);
	}

	/** A command that does its work for each player, and tells the caller what it did. */
	interface PerPlayer {
		/** Returns a short description of the result, or null to say nothing. */
		Component run(CommandContext<CommandSourceStack> context, ServerPlayer player) throws CommandSyntaxException;
	}

	/**
	 * Finish this node so that it runs {@code action} for yourself, and also accepts an operator-only
	 * {@code [targets]} after it for anyone else. Returns the same node.
	 */
	static <T extends ArgumentBuilder<CommandSourceStack, T>> T forTargets(T node, PerPlayer action) {
		Command<CommandSourceStack> run = context -> {
			Collection<ServerPlayer> players = targets(context);
			int done = 0;
			for (ServerPlayer player : players) {
				Component result = action.run(context, player);
				if (result != null) {
					Component message = players.size() > 1 || player != context.getSource().getEntity()
							? Component.literal(player.getGameProfile().name() + ": ").append(result) : result;
					context.getSource().sendSuccess(() -> message, false);
				}
				done++;
			}
			return done;
		};
		node.executes(run);
		node.then(Commands.argument(TARGETS, EntityArgument.players()).requires(operator()).executes(run));
		return node;
	}

	/** The players a command acts on: the {@code targets} argument if given, otherwise the caller. */
	static Collection<ServerPlayer> targets(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		try {
			return EntityArgument.getPlayers(context, TARGETS);
		} catch (IllegalArgumentException noTargets) {
			return List.of(context.getSource().getPlayerOrException());
		}
	}

	/** Every patron with abilities, by name (so other modules' patrons appear too). */
	static Map<String, dev.grimm.tides.patron.Patron> classes() {
		Map<String, dev.grimm.tides.patron.Patron> out = new TreeMap<>();
		dev.grimm.tides.ability.AbilityRegistry.patrons().forEach(patron -> out.put(patron.id().getPath(), patron));
		return out;
	}

	/**
	 * An ability by its ID, or by the path alone ({@code bulwark/windburst}), which the argument reads
	 * as {@code minecraft:bulwark/windburst}.
	 */
	static dev.grimm.tides.ability.AbilityRegistry.Entry ability(net.minecraft.resources.Identifier id) {
		var exact = dev.grimm.tides.ability.AbilityRegistry.get(id);
		if (exact != null) {
			return exact;
		}
		return dev.grimm.tides.ability.AbilityRegistry.all().stream().filter(entry -> entry.id().getPath().equals(id.getPath()))
				.findFirst().orElse(null);
	}

	/** Tab-completion from a list of words that is read each time, so it is always current. */
	static SuggestionProvider<CommandSourceStack> words(java.util.function.Supplier<Iterable<String>> source) {
		ServerOnlyCustomSuggestion suggestion = (server, context, builder) -> {
			String typed = builder.getRemainingLowerCase();
			for (String word : source.get()) {
				if (word.toLowerCase(java.util.Locale.ROOT).startsWith(typed)) {
					builder.suggest(word);
				}
			}
			return builder.buildFuture();
		};
		return suggestion.toBrigadier();
	}

	static final SuggestionProvider<CommandSourceStack> CLASS_NAMES = words(() -> classes().keySet());

	static Component ok(String text) {
		return Component.literal(text);
	}

	static final SuggestionProvider<CommandSourceStack> ABILITY_IDS = words(() -> dev.grimm.tides.ability.AbilityRegistry.all()
			.stream().map(entry -> entry.id().toString()).toList());
}
