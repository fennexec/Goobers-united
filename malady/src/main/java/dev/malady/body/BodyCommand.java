package dev.malady.body;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.malady.injury.BodyPart;
import dev.malady.injury.ForeignBody;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Lodged;
import dev.malady.injury.Trauma;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** {@code /malady body get|set|reset} {@code /malady injure} and {@code /malady infect}, for operators. */
public final class BodyCommand {
	private BodyCommand() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		RequiredArgumentBuilder<CommandSourceStack, EntitySelector> set = argument("player", EntityArgument.player());
		for (BodyStat stat : BodyStat.values()) {
			if (stat == BodyStat.FEVER || stat == BodyStat.ACHE) {
				continue; // would be gone within a second
			}
			set.then(literal(stat.id()).then(argument("value", FloatArgumentType.floatArg(stat.min(), stat.max())).executes(context ->
					set(context.getSource(), EntityArgument.getPlayer(context, "player"), stat, FloatArgumentType.getFloat(context, "value")))));
		}
		LiteralArgumentBuilder<CommandSourceStack> body = literal("body")
				.then(literal("get").then(argument("player", EntityArgument.player())
						.executes(context -> get(context.getSource(), EntityArgument.getPlayer(context, "player")))))
				.then(literal("set").then(set))
				.then(literal("reset").then(argument("player", EntityArgument.player())
						.executes(context -> reset(context.getSource(), EntityArgument.getPlayer(context, "player")))));
		var injure = argument("player", EntityArgument.player());
		for (InjuryType type : InjuryType.values()) {
			var typed = literal(type.getSerializedName());
			for (BodyPart part : BodyPart.values()) {
				var severity = argument("severity", FloatArgumentType.floatArg(5, 100)).executes(context -> injure(context, type, part, Lodged.NOTHING));
				for (ForeignBody stuck : ForeignBody.values()) { // and with something still in it
					severity.then(literal(stuck.id().toString()).then(argument("count", IntegerArgumentType.integer(1, Lodged.MOST))
							.executes(context -> injure(context, type, part, Lodged.of(stuck, IntegerArgumentType.getInteger(context, "count"))))));
				}
				typed.then(literal(part.getSerializedName()).then(severity));
			}
			injure.then(typed);
		}
		dispatcher.register(literal("malady").requires(source -> source.hasPermission(2)).then(body).then(literal("injure").then(injure))
				.then(literal("infect").then(argument("player", EntityArgument.player()).then(argument("infection", FloatArgumentType.floatArg(0, 100))
						.executes(context -> infect(context.getSource(), EntityArgument.getPlayer(context, "player"), FloatArgumentType.getFloat(context, "infection")))))));
	}

	private static int injure(CommandContext<CommandSourceStack> context, InjuryType type, BodyPart part, Lodged stuck) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, "player");
		Injury injury = Injury.fresh(type, part, FloatArgumentType.getFloat(context, "severity"));
		Trauma.injure(player, injury.withCare(injury.care().withStuck(stuck)));
		context.getSource().sendSuccess(() -> Component.translatable("commands.malady.injure", player.getDisplayName()), true);
		return 1;
	}

	private static int get(CommandSourceStack source, ServerPlayer player) {
		Body body = Bodies.get(player);
		source.sendSuccess(() -> Component.translatable("commands.malady.body.title", player.getDisplayName()), false);
		for (BodyStat stat : BodyStat.values()) {
			source.sendSuccess(() -> Component.translatable("commands.malady.body.value", stat.id(), format(body.get(stat))), false);
		}
		for (Injury injury : Trauma.injuries(player).list()) {
			source.sendSuccess(() -> Component.translatable("commands.malady.body.injury", injury.type().title(),
					Component.translatable("malady.part." + injury.part().getSerializedName()), format(injury.severity()), format(injury.flow()), format(injury.care().infection())), false);
		}
		return 1;
	}

	private static int set(CommandSourceStack source, ServerPlayer player, BodyStat stat, float value) {
		Bodies.update(player, body -> body.with(stat, value));
		source.sendSuccess(() -> Component.translatable("commands.malady.body.set", stat.id(), player.getDisplayName(), format(value)), true);
		return 1;
	}

	/** Sets the infection of all wounds that can have one. */
	private static int infect(CommandSourceStack source, ServerPlayer player, float infection) {
		Trauma.change(player, injuries -> new Injuries(injuries.list().stream()
				.map(injury -> injury.open() ? injury.withCare(injury.care().withInfection(infection)) : injury).toList()));
		source.sendSuccess(() -> Component.translatable("commands.malady.infect", player.getDisplayName(), format(infection)), true);
		return 1;
	}

	private static int reset(CommandSourceStack source, ServerPlayer player) {
		Trauma.healFully(player);
		source.sendSuccess(() -> Component.translatable("commands.malady.body.reset", player.getDisplayName()), true);
		return 1;
	}

	private static String format(float value) {
		return String.format(Locale.ROOT, "%.1f", value);
	}
}
