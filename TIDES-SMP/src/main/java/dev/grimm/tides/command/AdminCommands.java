package dev.grimm.tides.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesComponents;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.frame.FrameEffect;
import dev.grimm.tides.mythic.FrameSlots;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.TotemStage;
import dev.grimm.tides.patron.Wounds;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.Map;

/**
 * {@code /tides}: the operator's toolbox. Where a command acts on a player, that player is the last,
 * optional argument and defaults to yourself; the exception is the commands that hand things out
 * ({@code class}, {@code frame}), where the player comes first.
 */
public final class AdminCommands {

	private static final SuggestionProvider<CommandSourceStack> EFFECTS =
			Cmd.words(() -> Arrays.stream(FrameEffect.values()).map(FrameEffect::id).toList());
	private static final SuggestionProvider<CommandSourceStack> SETTINGS =
			Cmd.words(() -> TidesConfig.settings().keySet());

	private AdminCommands() {}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		var root = Commands.literal("tides").requires(Cmd.operator());

		// /tides class <targets> <class> [stage]
		var classNode = Commands.argument("class", StringArgument.word()).suggests(Cmd.CLASS_NAMES)
				.executes(context -> setClass(context, TotemStage.PASSIVE))
				.then(Commands.argument("stage", IntegerArgument.integer(1, 3))
						.executes(context -> setClass(context, TotemStage.values()[IntegerArgument.getInteger(context, "stage") - 1])));
		root.then(Commands.literal("class").then(Commands.argument(Cmd.TARGETS, EntityArgument.players()).then(classNode)));

		// /tides frame <targets> give <effect> | clear
		root.then(Commands.literal("frame").then(Commands.argument(Cmd.TARGETS, EntityArgument.players())
				.then(Commands.literal("give").then(Commands.argument("effect", StringArgument.word()).suggests(EFFECTS)
						.executes(AdminCommands::giveFrame)))
				.then(Commands.literal("clear").executes(context -> {
					int n = 0;
					for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
						for (var id : FrameSlots.ids()) {
							var stack = EquipmentService.equipment(player).frame(id);
							if (!stack.isEmpty()) {
								EquipmentService.set(player, EquipmentService.equipment(player).withFrame(id, ItemStack.EMPTY));
								give(player, stack);
								n++;
							}
						}
					}
					int cleared = n;
					context.getSource().sendSuccess(() -> Cmd.ok("Took " + cleared + " Frame(s) out of their slots."), true);
					return n;
				}))));

		root.then(Cmd.forTargets(Commands.literal("cooldown"), (context, player) -> {
			player.setAttached(TidesAttachments.COOLDOWNS, Map.of());
			return Cmd.ok("Cooldowns cleared.");
		}));
		root.then(Cmd.forTargets(Commands.literal("reset"), (context, player) -> {
			TestKit.reset(player);
			return Cmd.ok("Reset.");
		}));
		root.then(Cmd.forTargets(Commands.literal("kit"), (context, player) -> {
			TestKit.give(player);
			return Cmd.ok("Test kit given.");
		}));
		root.then(Commands.literal("resonance")
				.then(Cmd.forTargets(Commands.literal("fill"), (context, player) -> setResonance(player, Resonance.max())))
				.then(Cmd.forTargets(Commands.argument("value", IntegerArgument.integer(0, 1000)),
						(context, player) -> setResonance(player, IntegerArgument.getInteger(context, "value")))));
		root.then(Commands.literal("wounds").then(Cmd.forTargets(
				Commands.argument("count", IntegerArgument.integer(0, 3)), (context, player) -> {
					Wounds.set(player, IntegerArgument.getInteger(context, "count"));
					return Cmd.ok(Wounds.get(player) + " wound(s).");
				})));
		root.then(Commands.literal("course").executes(context -> {
			int stations = TestCourse.build(context.getSource().getPlayerOrException());
			context.getSource().sendSuccess(() -> Cmd.ok("Built the test course east of you: " + stations
					+ " stations, 13 blocks apart. Walk east."), true);
			return stations;
		}));

		// /tides config reload | get <path> | set <path> <value>
		root.then(Commands.literal("config")
				.then(Commands.literal("reload").executes(context -> {
					TidesConfig.reload();
					context.getSource().sendSuccess(() -> Cmd.ok("Reloaded config/tides.json."), true);
					return 1;
				}))
				.then(Commands.literal("get").then(Commands.argument("path", StringArgument.word()).suggests(SETTINGS)
						.executes(context -> {
							String path = StringArgument.getString(context, "path");
							String value = TidesConfig.settings().get(path);
							if (value == null) {
								context.getSource().sendFailure(Cmd.ok("No such setting: " + path));
								return 0;
							}
							context.getSource().sendSuccess(() -> Cmd.ok(path + " = " + value), false);
							return 1;
						})))
				.then(Commands.literal("set").then(Commands.argument("path", StringArgument.word()).suggests(SETTINGS)
						.then(Commands.argument("value", StringArgument.greedyString()).executes(context -> {
							String path = StringArgument.getString(context, "path");
							String error = TidesConfig.set(path, StringArgument.getString(context, "value").trim());
							if (error != null) {
								context.getSource().sendFailure(Cmd.ok(error));
								return 0;
							}
							context.getSource().sendSuccess(() -> Cmd.ok(path + " = " + TidesConfig.settings().get(path)
									+ " (saved)"), true);
							return 1;
						})))));
		dispatcher.register(root);
	}

	private static Component setResonance(ServerPlayer player, int value) {
		int set = Math.min(value, Resonance.max());
		player.setAttached(TidesAttachments.RESONANCE, set);
		return Cmd.ok("Resonance " + set + "/" + Resonance.max() + ".");
	}

	private static int setClass(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context, TotemStage stage)
			throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		String name = StringArgument.getString(context, "class");
		var totem = Cmd.classes().get(name);
		if (totem == null) {
			context.getSource().sendFailure(Cmd.ok("Unknown class '" + name + "'. Try: " + String.join(", ", Cmd.classes().keySet())));
			return 0;
		}
		int n = 0;
		for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
			ItemStack before = EquipmentService.equipment(player).totem();
			ItemStack stack = new ItemStack(totem);
			stack.set(TidesComponents.TOTEM_STAGE, stage);
			EquipmentService.setTotem(player, stack);
			if (!before.isEmpty()) {
				give(player, before);
			}
			n++;
		}
		int count = n;
		context.getSource().sendSuccess(() -> Cmd.ok(count + " player(s) are now " + name + ", stage " + (stage.ordinal() + 1) + "."), true);
		return n;
	}

	private static int giveFrame(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context)
			throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		String name = StringArgument.getString(context, "effect");
		FrameEffect effect = Arrays.stream(FrameEffect.values()).filter(e -> e.id().equals(name)).findFirst().orElse(null);
		if (effect == null) {
			context.getSource().sendFailure(Cmd.ok("Unknown Frame '" + name + "'."));
			return 0;
		}
		int n = 0;
		for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
			ItemStack stack = new ItemStack(TidesContent.FRAMES.get(effect));
			var equipment = EquipmentService.equipment(player);
			var free = FrameSlots.ids().stream().filter(id -> equipment.frame(id).isEmpty()).findFirst();
			if (free.isPresent()) {
				EquipmentService.set(player, equipment.withFrame(free.get(), stack));
			} else {
				give(player, stack);
			}
			n++;
		}
		int count = n;
		context.getSource().sendSuccess(() -> Cmd.ok("Gave " + name + " to " + count + " player(s)."), true);
		return n;
	}

	static void give(ServerPlayer player, ItemStack stack) {
		if (!player.getInventory().add(stack)) {
			net.minecraft.world.level.block.Block.popResource(player.level(), player.blockPosition(), stack);
		}
	}
}
