package dev.nextech.mod.content.energy;

import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.network.CableSupply;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.network.NetworkWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import org.jetbrains.annotations.Nullable;

/**
 * An energy cable (docs/POWER_SYSTEM.md §13.9). It never places a block: use on a block lays a hidden
 * cable cell in it (beside it, if it is a device or already holds one), linked to every energy cable and
 * device it touches; sneak-use takes a cable out, or lays one beside a device that has none there. The
 * cable tool lays whole routes with it. It stays the item form of the old cable block, so stacks from
 * older worlds keep working.
 */
public final class EnergyCableItem extends BlockItem {
	private final CableLayer layer;

	EnergyCableItem(CableBlock block, Properties properties) {
		super(block, properties);
		this.layer = block.tier() == CableTier.REINFORCED ? CableLayer.ENERGY_REINFORCED : CableLayer.ENERGY_COPPER;
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		return lay(context, layer);
	}

	/**
	 * Uses an energy cable item: lays a cell, or takes one out with a sneak-use.
	 *
	 * @param context the use
	 * @param layer   what the item lays; {@code null} if this world has no room for its kind
	 * @return the result
	 */
	public static InteractionResult lay(UseOnContext context, @Nullable CableLayer layer) {
		if (!(context.getLevel() instanceof ServerLevel level) || !(context.getPlayer() instanceof ServerPlayer player)) {
			return context.getPlayer() == null ? InteractionResult.PASS : InteractionResult.SUCCESS;
		}
		CableService service = NexTechRuntime.network().flatMap(NetworkWorld::cables).map(c -> c.service(level)).orElse(null);
		BlockPos clicked = context.getClickedPos();
		if (service == null || !player.mayBuild() || !level.mayInteract(player, clicked)) {
			return InteractionResult.FAIL;
		}
		CablePos at = pos(clicked);
		CablePos beside = pos(clicked.relative(context.getClickedFace()));
		boolean device = level.getBlockEntity(clicked) instanceof DeviceHostBlockEntity;
		CablePos taken = service.energyCell(at) != null ? at : service.energyCell(beside) != null ? beside : null;
		CableService.Result result;
		if (player.isShiftKeyDown() && (taken != null || !device)) {
			CableLayer old = taken == null ? null : service.energyCell(taken).layer();
			result = taken == null ? new CableService.Result(false, "There is no energy cable here") : service.removeEnergy(taken);
			if (result.done()) {
				CableSupply.giveBack(player, old);
			}
		} else if (layer == null) {
			result = new CableService.Result(false, "This world has no room for another kind of cable (" + EnergyCableType.MAX_PER_WORLD + " of other mods)");
		} else {
			CablePos target = device || taken != null && taken.equals(at) ? beside : at;
			result = service.placeEnergy(target, layer);
			if (result.done() && !result.message().equals(CableService.CONNECTED)) {
				context.getItemInHand().consume(1, player);
			}
		}
		player.displayClientMessage(Component.literal(result.message()), true);
		if (result.done()) {
			level.playSound(null, clicked, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.6f, 1.4f);
		}
		return result.done() ? InteractionResult.SUCCESS_SERVER : InteractionResult.FAIL;
	}

	private static CablePos pos(BlockPos p) {
		return new CablePos(p.getX(), p.getY(), p.getZ());
	}
}
