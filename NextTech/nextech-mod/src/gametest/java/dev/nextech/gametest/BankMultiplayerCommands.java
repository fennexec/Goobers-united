package dev.nextech.gametest;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.automation.Condition;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.energy.EnergyWorld;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Server side of scripts/bank-multiplayer-test.sh (docs/BATTERY_BANKS.md §12 F4–F7). Test source set only,
 * operators only. Automations are made for online players exactly as the laptop stores them (owner id and
 * name). Nothing here loads a chunk.
 *
 * <pre>
 * /nextechmp cell x y z                     id, ownership, charge, mode, group status, bank size and total
 * /nextechmp charge x y z fe [mode]         a cell's charge (and mode), stored as the game does
 * /nextechmp owner x y z unknown|unowned|&lt;online player&gt;   a provenance change (repair, recovery, resolution)
 * /nextechmp rule &lt;player&gt; bank|battery x y z mode [sx sy sz percent]   a one-shot action (with a battery condition)
 * /nextechmp trigger &lt;player&gt; sx sy sz percent x y z     a falling battery trigger setting the target to normal
 * /nextechmp result &lt;rule&gt;                runs and last result
 * /nextechmp breakas &lt;player&gt; x y z        the online player breaks the block (survival rules, drops)
 * /nextechmp hold &lt;player&gt; [pickup]         one plain battery in the main hand, or the battery items lying around
 * </pre>
 */
final class BankMultiplayerCommands {
	private BankMultiplayerCommands() {
	}

	private static RequiredArgumentBuilder<CommandSourceStack, Integer> xyz(String p, com.mojang.brigadier.Command<CommandSourceStack> run) {
		return Commands.argument(p + "x", IntegerArgumentType.integer()).then(Commands.argument(p + "y", IntegerArgumentType.integer())
				.then(Commands.argument(p + "z", IntegerArgumentType.integer()).executes(run)));
	}

	private static BlockPos pos(CommandContext<CommandSourceStack> ctx, String p) {
		return new BlockPos(IntegerArgumentType.getInteger(ctx, p + "x"), IntegerArgumentType.getInteger(ctx, p + "y"),
				IntegerArgumentType.getInteger(ctx, p + "z"));
	}

	private static com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, ?> arg(String name) {
		return Commands.argument(name, IntegerArgumentType.integer());
	}

	static void register() {
		var cell = Commands.literal("cell").then(xyz("", BankMultiplayerCommands::cell));
		var charge = Commands.literal("charge").then(arg("x").then(arg("y").then(arg("z")
				.then(Commands.argument("fe", LongArgumentType.longArg(0, 100_000)).executes(ctx -> charge(ctx, null))
						.then(Commands.argument("mode", StringArgumentType.word()).executes(ctx -> charge(ctx, StringArgumentType.getString(ctx, "mode"))))))));
		var owner = Commands.literal("owner").then(arg("x").then(arg("y").then(arg("z")
				.then(Commands.argument("who", StringArgumentType.word()).executes(BankMultiplayerCommands::owner)))));
		var condition = arg("sx").then(arg("sy").then(arg("sz").then(Commands.argument("percent", IntegerArgumentType.integer(1, 99))
				.executes(ctx -> rule(ctx, true)))));
		var rule = Commands.literal("rule").then(Commands.argument("player", StringArgumentType.word())
				.then(Commands.argument("kind", StringArgumentType.word()).then(arg("x").then(arg("y").then(arg("z")
						.then(Commands.argument("mode", StringArgumentType.word()).executes(ctx -> rule(ctx, false)).then(condition)))))));
		var trigger = Commands.literal("trigger").then(Commands.argument("player", StringArgumentType.word())
				.then(arg("sx").then(arg("sy").then(arg("sz").then(Commands.argument("percent", IntegerArgumentType.integer(1, 99))
						.then(xyz("", BankMultiplayerCommands::trigger)))))));
		var result = Commands.literal("result").then(Commands.argument("rule", StringArgumentType.word()).executes(BankMultiplayerCommands::result));
		var breakAs = Commands.literal("breakas").then(Commands.argument("player", StringArgumentType.word()).then(xyz("", BankMultiplayerCommands::breakAs)));
		var hold = Commands.literal("hold").then(Commands.argument("player", StringArgumentType.word()).executes(ctx -> hold(ctx, false))
				.then(Commands.literal("pickup").executes(ctx -> hold(ctx, true))));
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(Commands.literal("nextechmp")
				.requires(Commands.hasPermission(2))
				.then(cell).then(charge).then(owner).then(rule).then(trigger).then(result).then(breakAs).then(hold)));
	}

	private static int say(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal("mp: " + text), false);
		return 1;
	}

	private static ServerPlayer player(CommandContext<CommandSourceStack> ctx, String name) {
		ServerPlayer p = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
		if (p == null) {
			throw new IllegalArgumentException("no online player " + name);
		}
		return p;
	}

	private static BatteryBlockEntity battery(ServerLevel level, BlockPos pos) {
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		return chunk != null && chunk.getBlockEntity(pos) instanceof BatteryBlockEntity b && b.deviceId().isPresent() ? b : null;
	}

	private static StorageMode mode(String s) {
		return StorageMode.valueOf(s.toUpperCase(Locale.ROOT));
	}

	private static int cell(CommandContext<CommandSourceStack> ctx) {
		BlockPos pos = pos(ctx, "");
		String at = pos.getX() + "," + pos.getY() + "," + pos.getZ();
		BatteryBlockEntity b = battery(ctx.getSource().getServer().overworld(), pos);
		if (b == null) {
			return say(ctx, "cell " + at + " none");
		}
		DeviceId id = b.deviceId().get();
		EnergyWorld w = NexTechRuntime.energy().orElseThrow();
		String own = NexTechRuntime.devices().orElseThrow().registry().get(id).map(r -> r.ownership() + " " + (r.ownerId() == null ? "-"
				: Optional.ofNullable(ctx.getSource().getServer().getPlayerList().getPlayer(r.ownerId())).map(p -> p.getName().getString())
						.orElse(r.ownerId().toString()))).orElse("? -");
		SimpleEnergyStorage s = b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(SimpleEnergyStorage.class::cast).orElse(null);
		String bank = w.bank(id).map(v -> v.members().size() + " " + v.stored()).orElse("0 0");
		return say(ctx, "cell " + at + " own " + own + " stored " + (s == null ? -1 : s.stored()) + " mode " + b.mode() + " status "
				+ w.groupStatus(id) + " bank " + bank);
	}

	private static int charge(CommandContext<CommandSourceStack> ctx, String m) {
		BlockPos pos = pos(ctx, "");
		BatteryBlockEntity b = battery(ctx.getSource().getServer().overworld(), pos);
		if (b == null) {
			return say(ctx, "charge failed");
		}
		SimpleEnergyStorage s = b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(SimpleEnergyStorage.class::cast).orElseThrow();
		s.restore(LongArgumentType.getLong(ctx, "fe"), 0);
		if (m != null) {
			s.setMode(mode(m));
		}
		NexTechRuntime.devices().orElseThrow().states().put(b.deviceId().get(), BatteryBlockEntity.STATE, dev.nextech.mod.energy.EnergyStorageState.of(s));
		return say(ctx, "charged " + s.stored() + " " + s.mode());
	}

	private static int owner(CommandContext<CommandSourceStack> ctx) {
		BlockPos pos = pos(ctx, "");
		BatteryBlockEntity b = battery(ctx.getSource().getServer().overworld(), pos);
		if (b == null) {
			return say(ctx, "owner failed");
		}
		String who = StringArgumentType.getString(ctx, "who");
		var registry = NexTechRuntime.devices().orElseThrow().registry();
		switch (who) {
			case "unknown" -> registry.setOwnership(b.deviceId().get(), OwnershipState.OWNERSHIP_UNKNOWN, null);
			case "unowned" -> registry.setOwnership(b.deviceId().get(), OwnershipState.KNOWN_UNOWNED, null);
			default -> registry.setOwnership(b.deviceId().get(), OwnershipState.KNOWN_OWNER, player(ctx, who).getUUID());
		}
		return say(ctx, "owner set " + who);
	}

	private static int rule(CommandContext<CommandSourceStack> ctx, boolean withCondition) {
		ServerPlayer p = player(ctx, StringArgumentType.getString(ctx, "player"));
		BatteryBlockEntity target = battery(ctx.getSource().getServer().overworld(), pos(ctx, ""));
		if (target == null) {
			return say(ctx, "rule failed: no battery");
		}
		StorageMode m = mode(StringArgumentType.getString(ctx, "mode"));
		Automation.Action action = StringArgumentType.getString(ctx, "kind").equals("bank") ? Automation.Action.bank(m) : Automation.Action.battery(m);
		Optional<Condition> condition = Optional.empty();
		if (withCondition) {
			BatteryBlockEntity source = battery(ctx.getSource().getServer().overworld(), pos(ctx, "s"));
			condition = Optional.of(new Condition(Condition.Kind.BATTERY_AT_LEAST, source.deviceId().get(), IntegerArgumentType.getInteger(ctx, "percent")));
		}
		Automations a = Automations.get().orElseThrow();
		Automation rule = new Automation(UUID.randomUUID(), p.getUUID(), p.getName().getString(), target.deviceId().get(), 0, Automation.Mode.ONCE, 0, 10,
				true, Automation.State.SCHEDULED, a.now() + 2, 0, -1, "", Optional.empty(), Optional.of(action), 0, condition, Optional.empty());
		a.put(rule);
		return say(ctx, "rule " + rule.id());
	}

	private static int trigger(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx, StringArgumentType.getString(ctx, "player"));
		ServerLevel level = ctx.getSource().getServer().overworld();
		BlockPos s = new BlockPos(IntegerArgumentType.getInteger(ctx, "sx"), IntegerArgumentType.getInteger(ctx, "sy"), IntegerArgumentType.getInteger(ctx, "sz"));
		BatteryBlockEntity source = battery(level, s);
		BatteryBlockEntity target = battery(level, pos(ctx, ""));
		if (source == null || target == null) {
			return say(ctx, "trigger failed");
		}
		Automation rule = new Automation(UUID.randomUUID(), p.getUUID(), p.getName().getString(), target.deviceId().get(), 0, Automation.Mode.ON_BATTERY, 0,
				10, true, Automation.State.SCHEDULED, -1, 0, -1, "", Optional.of(new Automation.Trigger(source.deviceId().get(), 0,
				IntegerArgumentType.getInteger(ctx, "percent"), Automation.Direction.FALLING)), Optional.of(Automation.Action.battery(StorageMode.BOTH)), 0,
				Optional.empty(), Optional.empty());
		Automations.get().orElseThrow().put(rule);
		return say(ctx, "rule " + rule.id());
	}

	private static int result(CommandContext<CommandSourceStack> ctx) {
		UUID id = UUID.fromString(StringArgumentType.getString(ctx, "rule"));
		return Automations.get().orElseThrow().find(id).map(r -> say(ctx, "result " + id + " runs " + r.runs() + " last " + r.last()))
				.orElseGet(() -> say(ctx, "result " + id + " none"));
	}

	private static int breakAs(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer p = player(ctx, StringArgumentType.getString(ctx, "player"));
		return say(ctx, "broken " + p.gameMode.destroyBlock(pos(ctx, "")));
	}

	private static int hold(CommandContext<CommandSourceStack> ctx, boolean pickup) {
		ServerPlayer p = player(ctx, StringArgumentType.getString(ctx, "player"));
		ItemStack stack = new ItemStack(EnergyContent.BATTERY);
		if (pickup) {
			stack = ItemStack.EMPTY;
			for (ItemEntity e : p.level().getEntities(EntityType.ITEM, e -> e.getItem().is(EnergyContent.BATTERY.asItem()))) {
				stack = e.getItem().copy();
				e.discard();
			}
			if (stack.isEmpty()) {
				return say(ctx, "hold failed: nothing to pick up");
			}
		}
		p.getInventory().clearContent();
		p.getInventory().setSelectedSlot(0);
		p.setItemInHand(InteractionHand.MAIN_HAND, stack);
		p.containerMenu.broadcastChanges();
		return say(ctx, "holding " + stack.getCount() + (stack.has(EnergyContent.BATTERY_CLAIM) ? " claimed" : " plain"));
	}
}
