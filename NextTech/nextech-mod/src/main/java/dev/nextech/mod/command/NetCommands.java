package dev.nextech.mod.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.network.AccessPointState;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.content.network.ServerState;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.network.NetworkWorld;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.Optional;

/**
 * {@code /nextech net ...}: network block status and wireless settings (operator level 2, like
 * every {@code /nextech} command).
 *
 * <pre>
 * /nextech net status &lt;pos&gt;                         a network block's status
 * /nextech net wifi &lt;pos&gt; open &lt;name&gt;              an access point's open network
 * /nextech net wifi &lt;pos&gt; secured &lt;name&gt; &lt;key&gt;     a secured network (clients need the key)
 * /nextech net wifi &lt;pos&gt; range &lt;8-256&gt;            an access point's range
 * /nextech net terminal &lt;pos&gt; key &lt;key&gt;|clear       the key a terminal presents
 * /nextech net router &lt;pos&gt; &lt;face&gt; auto|transit     a router face's LAN group: own subnet, or a link to another router
 * /nextech net server &lt;pos&gt; name &lt;name&gt;|show|hide    a server's name, and whether laptops may list it (M11)
 * </pre>
 */
final class NetCommands {
	private static final SimpleCommandExceptionType NOT_RUNNING =
			new SimpleCommandExceptionType(Component.literal("The NexTech network is not running"));
	private static final SimpleCommandExceptionType NOT_A_DEVICE =
			new SimpleCommandExceptionType(Component.literal("No loaded NexTech network block there"));

	private NetCommands() {
	}

	static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("net")
				.then(Commands.literal("status").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(NetCommands::status)))
				.then(Commands.literal("wifi").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.literal("open").then(Commands.argument("name", StringArgumentType.string())
								.executes(ctx -> wifi(ctx, WirelessNetworkConfig.open(StringArgumentType.getString(ctx, "name"))))))
						.then(Commands.literal("secured").then(Commands.argument("name", StringArgumentType.string())
								.then(Commands.argument("key", StringArgumentType.string()).executes(ctx -> wifi(ctx, WirelessNetworkConfig.secured(
										StringArgumentType.getString(ctx, "name"), StringArgumentType.getString(ctx, "key")))))))
						.then(Commands.literal("range").then(Commands.argument("blocks",
								IntegerArgumentType.integer(AccessPointState.MIN_RANGE, AccessPointState.MAX_RANGE)).executes(NetCommands::range)))))
				.then(Commands.literal("router").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.argument("face", StringArgumentType.word())
								.then(Commands.literal("auto").executes(ctx -> routerFace(ctx, false)))
								.then(Commands.literal("transit").executes(ctx -> routerFace(ctx, true))))))
				.then(Commands.literal("terminal").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.literal("key")
								.then(Commands.literal("clear").executes(ctx -> key(ctx, Optional.empty())))
								.then(Commands.argument("key", StringArgumentType.string())
										.executes(ctx -> key(ctx, Optional.of(StringArgumentType.getString(ctx, "key"))))))))
				.then(Commands.literal("server").then(Commands.argument("pos", BlockPosArgument.blockPos())
						.then(Commands.literal("name").then(Commands.argument("name", StringArgumentType.string()).executes(NetCommands::serverName)))
						.then(Commands.literal("show").executes(ctx -> serverListed(ctx, true)))
						.then(Commands.literal("hide").executes(ctx -> serverListed(ctx, false)))));
	}

	private static NetworkWorld network() throws CommandSyntaxException {
		return NexTechRuntime.network().orElseThrow(NOT_RUNNING::create);
	}

	private static NetworkBlockEntity block(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		if (ctx.getSource().getLevel().getBlockEntity(pos) instanceof NetworkBlockEntity host && host.deviceId().isPresent()) {
			return host;
		}
		throw NOT_A_DEVICE.create();
	}

	private static NetworkBlockEntity accessPoint(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		NetworkBlockEntity host = block(ctx);
		if (host.kind() != NetworkKind.ACCESS_POINT) {
			throw NOT_A_DEVICE.create();
		}
		return host;
	}

	private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		NetworkBlockEntity host = block(ctx);
		ctx.getSource().sendSuccess(() -> Component.translatable("block.nextech." + host.kind().id()), false);
		host.describe((label, value) -> ctx.getSource().sendSuccess(() -> Component.literal(" " + label + ": " + value), false));
		return 1;
	}

	private static int wifi(CommandContext<CommandSourceStack> ctx, WirelessNetworkConfig config) throws CommandSyntaxException {
		DeviceId id = accessPoint(ctx).deviceId().orElseThrow();
		NetworkConfigResult result = network().engine().setWirelessNetwork(new InterfaceRef(id, NetworkKind.ACCESS_POINT.accessPointInterface()), config);
		if (result != NetworkConfigResult.OK) {
			ctx.getSource().sendFailure(Component.literal("Not changed: " + result));
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Component.literal("Wireless network \"" + config.name() + "\" " + (config.key().isPresent() ? "(secured)" : "(open)")),
				true);
		return 1;
	}

	private static int range(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		DeviceId id = accessPoint(ctx).deviceId().orElseThrow();
		int blocks = IntegerArgumentType.getInteger(ctx, "blocks");
		network().blocks().orElseThrow(NOT_RUNNING::create).setRange(id, blocks);
		ctx.getSource().sendSuccess(() -> Component.literal("Access point range: " + blocks + " blocks"), true);
		return 1;
	}

	private static final java.util.List<String> FACES = java.util.List.of("down", "up", "north", "south", "west", "east");

	private static int routerFace(CommandContext<CommandSourceStack> ctx, boolean transit) throws CommandSyntaxException {
		NetworkBlockEntity host = block(ctx);
		int group = FACES.indexOf(StringArgumentType.getString(ctx, "face").toLowerCase(java.util.Locale.ROOT));
		if (host.kind() != NetworkKind.ROUTER || group < 0) {
			ctx.getSource().sendFailure(Component.literal("Give a router and a face: down, up, north, south, west or east"));
			return 0;
		}
		dev.nextech.api.network.LanGroupRef ref = new dev.nextech.api.network.LanGroupRef(host.deviceId().orElseThrow(), group);
		NetworkConfigResult result = transit ? network().engine().setLanGroupTransit(ref) : network().engine().setLanGroupAutomatic(ref);
		if (result != NetworkConfigResult.OK) {
			ctx.getSource().sendFailure(Component.literal("Not changed: " + result));
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Component.literal("Router " + FACES.get(group) + " face: " + (transit
				? "transit (for cables to other routers)" : "automatic subnet")), true);
		return 1;
	}

	private static ServerBlockEntity server(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		if (!(block(ctx) instanceof ServerBlockEntity server)) {
			throw NOT_A_DEVICE.create();
		}
		return server;
	}

	/** Names a server (M11; the operator's form of the Devices app's Rename). */
	private static int serverName(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerBlockEntity server = server(ctx);
		String name = ServerState.cleanName(StringArgumentType.getString(ctx, "name"));
		server.setState(server.state().withName(name));
		ctx.getSource().sendSuccess(() -> Component.literal(name.isEmpty() ? "Server name cleared" : "Server named " + name), true);
		return 1;
	}

	/** Lists or hides a server (M11). */
	private static int serverListed(CommandContext<CommandSourceStack> ctx, boolean listed) throws CommandSyntaxException {
		ServerBlockEntity server = server(ctx);
		server.setState(server.state().withDiscoverable(listed));
		ctx.getSource().sendSuccess(() -> Component.literal(listed ? "Server shown to laptops" : "Server hidden from laptop lists"), true);
		return 1;
	}

	private static int key(CommandContext<CommandSourceStack> ctx, Optional<String> key) throws CommandSyntaxException {
		if (!(block(ctx) instanceof TerminalBlockEntity terminal)) {
			throw NOT_A_DEVICE.create();
		}
		Optional<String> valid = key.flatMap(TerminalBlockEntity::validKey);
		if (key.isPresent() && valid.isEmpty()) {
			ctx.getSource().sendFailure(Component.literal("A key has 1-" + WirelessNetworkConfig.MAX_KEY_LENGTH + " characters"));
			return 0;
		}
		terminal.setKey(valid);
		ctx.getSource().sendSuccess(() -> Component.literal(key.isPresent() ? "Terminal wireless key set" : "Terminal wireless key cleared"), true);
		return 1;
	}
}
