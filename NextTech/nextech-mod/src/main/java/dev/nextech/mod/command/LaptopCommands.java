package dev.nextech.mod.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.network.CarriedLaptop;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

/**
 * {@code /nextech laptop} (docs/COMPUTER_SYSTEM.md §2.13): laptops that are carried as items, or whose block is
 * proven missing. {@code recover} hands out a new item and voids every earlier one; {@code delete} needs
 * {@code --confirm}. Both are logged.
 */
final class LaptopCommands {
	private static final SimpleCommandExceptionType NOT_RUNNING =
			new SimpleCommandExceptionType(Component.literal("The NexTech device store is not running"));

	private LaptopCommands() {
	}

	static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("laptop")
				.then(Commands.literal("carried").executes(LaptopCommands::list))
				.then(Commands.literal("recover").then(Commands.argument("id", UuidArgument.uuid())
						.executes(ctx -> recover(ctx, ctx.getSource().getPlayerOrException()))
						.then(Commands.argument("player", EntityArgument.player()).executes(ctx -> recover(ctx, EntityArgument.getPlayer(ctx, "player"))))))
				.then(Commands.literal("delete").then(Commands.argument("id", UuidArgument.uuid())
						.executes(ctx -> delete(ctx, false))
						.then(Commands.literal("--confirm").executes(ctx -> delete(ctx, true)))));
	}

	private static DeviceManager manager() throws CommandSyntaxException {
		return NexTechRuntime.devices().orElseThrow(NOT_RUNNING::create);
	}

	private static void send(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
	}

	private static String describe(DeviceManager m, DeviceRecord r) {
		LaptopState state = m.states().get(r.id(), LaptopState.SPEC);
		return LaptopBlockEntity.nameOf(r.id(), state) + " " + r.id() + " " + (r.status() == DeviceStatus.STOWED ? "carried" : r.status().name().toLowerCase(java.util.Locale.ROOT))
				+ ", owner " + r.owner().map(o -> o.toString()).orElse("none") + ", last at " + r.location()
				+ ", " + state.files().size() + " files, " + state.conversations().size() + " conversations";
	}

	private static int list(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		DeviceManager m = manager();
		List<DeviceRecord> found = m.registry().snapshot().stream().filter(r -> r.typeId().equals(NetworkKind.LAPTOP.type().id())
				&& (r.status() == DeviceStatus.STOWED || r.status() == DeviceStatus.ORPHANED)).toList();
		send(ctx, found.size() + " laptop(s) carried or missing" + (found.size() > 20 ? " (the first 20)" : ""));
		found.stream().limit(20).forEach(r -> send(ctx, " " + describe(m, r)));
		return found.size();
	}

	private static int recover(CommandContext<CommandSourceStack> ctx, ServerPlayer player) throws CommandSyntaxException {
		DeviceManager m = manager();
		DeviceId id = new DeviceId(UuidArgument.getUuid(ctx, "id"));
		UUID ticket = UUID.randomUUID();
		if (m.registry().get(id).filter(r -> r.typeId().equals(NetworkKind.LAPTOP.type().id())).isEmpty() || m.registry().reissue(id, ticket).isEmpty()) {
			ctx.getSource().sendFailure(Component.literal("No carried or missing laptop has that id (see /nextech laptop carried). "
					+ "A laptop in an unloaded area becomes missing only once that area loads without it"));
			return 0;
		}
		ItemStack stack = CarriedLaptop.item(id, ticket, m.states().get(id, LaptopState.SPEC), "");
		if (!player.getInventory().add(stack)) {
			player.drop(stack, false);
		}
		NexTechLog.DEVICES.info("{} recovered laptop {} for {}; earlier items of it are void", ctx.getSource().getTextName(), id, player.getGameProfile().name());
		send(ctx, "Gave " + LaptopBlockEntity.nameOf(id, m.states().get(id, LaptopState.SPEC)) + " to " + player.getGameProfile().name() + "; any earlier item of it is blank now");
		return 1;
	}

	private static int delete(CommandContext<CommandSourceStack> ctx, boolean confirmed) throws CommandSyntaxException {
		DeviceManager m = manager();
		DeviceId id = new DeviceId(UuidArgument.getUuid(ctx, "id"));
		DeviceRecord record = m.registry().get(id).filter(r -> r.status() == DeviceStatus.STOWED && r.typeId().equals(NetworkKind.LAPTOP.type().id())).orElse(null);
		if (record == null) {
			ctx.getSource().sendFailure(Component.literal("No carried laptop has that id"));
			return 0;
		}
		String what = describe(m, record);
		if (!confirmed) {
			send(ctx, "Would delete for good: " + what + ". Add --confirm to do it");
			return 0;
		}
		m.registry().discardStowed(id);
		NexTechLog.DEVICES.warn("{} deleted the carried laptop {}", ctx.getSource().getTextName(), what);
		send(ctx, "Deleted: " + what);
		return 1;
	}
}
