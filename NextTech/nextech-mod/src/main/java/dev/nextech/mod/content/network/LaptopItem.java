package dev.nextech.mod.content.network;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** The laptop's item: on a block it places the laptop, in the air it is used in the hand ({@link HeldLaptops}). */
final class LaptopItem extends BlockItem {
	LaptopItem(LaptopBlock block, Properties properties) {
		super(block, properties);
	}

	/** The mark of an open laptop goes with its use, also where a crash or a move in the inventory left it behind. */
	@Override
	public void inventoryTick(ItemStack stack, ServerLevel level, Entity holder, @Nullable EquipmentSlot slot) {
		if (holder instanceof Player && stack.has(NetworkContent.LAPTOP_OPEN) && !HeldLaptops.inUse(holder, stack)) {
			stack.remove(NetworkContent.LAPTOP_OPEN);
		}
	}

	/** Opening, closing and charge change the item, not what is in the hand. */
	@Override
	public boolean allowComponentsUpdateAnimation(Player player, InteractionHand hand, ItemStack oldStack, ItemStack newStack) {
		return false;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer serverPlayer && !(player instanceof net.fabricmc.fabric.api.entity.FakePlayer)) {
			HeldLaptops.use(serverPlayer, player.getItemInHand(hand));
		}
		return InteractionResult.CONSUME;
	}
}
