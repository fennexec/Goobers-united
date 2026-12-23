package dev.nextech.mod.content.network;

import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.network.NetworkWorld;
import dev.nextech.core.energy.NodeKind;
import dev.nextech.mod.content.energy.EnergyDiagnostics;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * Network Analyzer: use it on any block to see the cable inside it and, on a network device, its
 * status and where each port's cable leads. Read-only; anyone may use it.
 */
public final class NetworkAnalyzerItem extends Item {
	public NetworkAnalyzerItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		if (!(context.getLevel() instanceof ServerLevel level) || !(context.getPlayer() instanceof ServerPlayer player)) {
			return InteractionResult.SUCCESS;
		}
		BlockPos pos = context.getClickedPos();
		CableService service = NexTechRuntime.network().flatMap(NetworkWorld::cables).map(c -> c.service(level)).orElse(null);
		if (service == null) {
			return InteractionResult.FAIL;
		}
		player.sendSystemMessage(Component.literal("Analyzer @ " + pos.toShortString()).withStyle(ChatFormatting.AQUA));
		if (level.getBlockEntity(pos) instanceof NetworkBlockEntity host) {
			host.showStatus(player);
		}
		service.describe(new CablePos(pos.getX(), pos.getY(), pos.getZ()), (label, value) -> {
			if (!label.equals("index") && !label.equals("chunk")) {
				player.sendSystemMessage(Component.literal(" " + label + ": ").withStyle(ChatFormatting.GRAY)
						.append(Component.literal(value).withStyle(ChatFormatting.WHITE)));
			}
		});
		NexTechRuntime.energy().flatMap(w -> w.nodeAt(level, pos)).ifPresent(node -> player.sendSystemMessage(Component.literal(" energy: ")
				.withStyle(ChatFormatting.GRAY).append(Component.literal(energyLine(NexTechRuntime.energy().orElseThrow(), node, player))
						.withStyle(ChatFormatting.WHITE))));
		return InteractionResult.SUCCESS_SERVER;
	}

	/**
	 * How the energy node here is connected, in one line ({@link EnergyDiagnostics}): the player's own
	 * devices (or ones without owner) are named and placed, others are only described.
	 *
	 * @param world  the energy world
	 * @param node   the node used on
	 * @param player who asks
	 * @return the line
	 */
	public static String energyLine(dev.nextech.mod.energy.EnergyWorld world, dev.nextech.mod.energy.EnergyWorld.Node node, ServerPlayer player) {
		EnergyDiagnostics.Trace t = EnergyDiagnostics.trace(world, node);
		java.util.function.Function<dev.nextech.mod.energy.EnergyWorld.Node, String> label = n -> NexTechRuntime.devices().flatMap(d -> d.find(n.id()))
				.map(i -> TraceLabels.label(i, player.getUUID())).orElse("a device");
		if (EnergyDiagnostics.interrupts(world, node)) {
			return (node.kind() == NodeKind.BREAKER ? "tripped" : "open") + ": it separates " + EnergyDiagnostics.sides(world, node).stream()
					.map(i -> i < 0 ? "another interruption" : "grid #" + i).collect(java.util.stream.Collectors.joining(" and "));
		}
		if (t.links() == 0 && node.kind() == NodeKind.DEVICE && t.edge().isEmpty()) {
			return "not connected: no cable or device touches it";
		}
		String grid = "grid #" + t.network() + " (" + t.members().stream().filter(n -> n.kind() == NodeKind.DEVICE).count() + " devices, " + t.cables()
				+ " cables" + (t.truncated() ? " at least" : "") + ")";
		if (node.kind() == NodeKind.CONNECTOR && !t.hasDevices()) {
			return "isolated cable run: " + grid + ", connects no device" + (t.edge().isPresent() ? " in the loaded area" : "");
		}
		if (EnergyDiagnostics.isSource(node)) {
			return grid + ", a power source";
		}
		if (t.supplied()) {
			return grid + ", source " + label.apply(t.supply().get()) + ", " + t.cablesToSupply() + " cables away";
		}
		if (t.cutBy().isPresent()) {
			return grid + ", cut off from " + label.apply(t.beyond().orElseThrow()) + " by the " + (t.cutBy().get().kind() == NodeKind.BREAKER
					? "tripped " : "open ") + label.apply(t.cutBy().get());
		}
		return grid + ", no power source connected" + (t.edge().isPresent() ? " in the loaded area (its cables reach an unloaded chunk)" : "");
	}
}
