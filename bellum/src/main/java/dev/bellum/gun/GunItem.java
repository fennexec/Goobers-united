package dev.bellum.gun;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

public final class GunItem extends Item {
	/** Ticks between two shots; nobody pulls a trigger faster. */
	public static final int FASTEST = 2;

	private final String model;

	public GunItem(String model, Properties properties) {
		super(properties);
		this.model = model;
	}

	/** Of the geometry, the texture and the animations. */
	public String model() {
		return model;
	}

	public static GunState state(ItemStack stack) {
		return stack.getOrDefault(BellumItems.GUN, GunState.EMPTY);
	}

	public static void state(ItemStack stack, GunState state) {
		stack.set(BellumItems.GUN, state);
	}

	@Override
	public void inventoryTick(ItemStack stack, ServerLevel level, Entity carrier, @Nullable EquipmentSlot slot) {
		Dirt.tick(stack, level, carrier, slot);
	}

	@Override
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {
		Made made = state(stack).made();
		lines.accept(Component.translatable("bellum.made.barrel", Component.translatable("bellum.made." + Made.grade(made.barrel()))).withStyle(ChatFormatting.GRAY));
		lines.accept(Component.translatable("bellum.made.fit", Component.translatable("bellum.made." + Made.grade(made.fit()))).withStyle(ChatFormatting.GRAY));
	}

	/** Nobody digs with a pistol. */
	@Override
	public boolean canDestroyBlock(ItemStack stack, BlockState state, Level level, BlockPos pos, LivingEntity entity) {
		return false;
	}

	/** Not a new gun after each shot. */
	@Override
	public boolean allowComponentsUpdateAnimation(Player player, InteractionHand hand, ItemStack before, ItemStack after) {
		return before.getItem() != after.getItem();
	}
}
