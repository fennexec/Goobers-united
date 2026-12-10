package dev.nextech.mod.content.network;

import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.network.NetworkWorld;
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
		return InteractionResult.SUCCESS_SERVER;
	}
}
