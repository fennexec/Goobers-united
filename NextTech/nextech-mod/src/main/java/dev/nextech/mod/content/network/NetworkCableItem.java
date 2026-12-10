package dev.nextech.mod.content.network;

import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.network.cable.CableWorld;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * A hidden network cable. Use on a block to lay a cable cell inside it (inside the block next to the
 * clicked face if the clicked block is a network device or already holds a cable); sneak-use to
 * take the cable out of the clicked block. Cables do not replace or change blocks, and they are
 * shown as particles to players holding a cable.
 */
public final class NetworkCableItem extends Item {
	private static final Map<UUID, CablePos> LAST_PLACED = new WeakHashMap<>();

	public NetworkCableItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		if (!(context.getLevel() instanceof ServerLevel level) || !(context.getPlayer() instanceof ServerPlayer player)) {
			return InteractionResult.SUCCESS;
		}
		CableService service = NexTechRuntime.network().flatMap(n -> n.cables()).map(c -> c.service(level)).orElse(null);
		if (service == null) {
			return InteractionResult.FAIL;
		}
		if (!level.mayInteract(player, context.getClickedPos())) {
			return InteractionResult.FAIL;
		}
		BlockPos clicked = context.getClickedPos();
		CableService.Result result;
		if (player.isShiftKeyDown()) {
			CablePos at = pos(clicked);
			if (service.world().cellAt(at) < 0) {
				at = pos(clicked.relative(context.getClickedFace()));
			}
			result = service.remove(at);
			if (result.done() && !player.getAbilities().instabuild) {
				player.getInventory().placeItemBackInInventory(new ItemStack(this));
			}
		} else {
			CablePos at = pos(clicked);
			boolean device = level.getBlockEntity(clicked) instanceof DeviceHostBlockEntity;
			if (device || service.world().cellAt(at) != CableWorld.NO_CELL) {
				at = pos(clicked.relative(context.getClickedFace()));
			}
			result = service.place(at, LAST_PLACED.get(player.getUUID()));
			if (result.done()) {
				LAST_PLACED.put(player.getUUID(), at);
				if (!player.getAbilities().instabuild) {
					context.getItemInHand().shrink(1);
				}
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
