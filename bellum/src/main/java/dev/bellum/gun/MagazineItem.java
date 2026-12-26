package dev.bellum.gun;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/** Filled by hand, one round after another while it is used; whoever sneaks takes them out again. */
public final class MagazineItem extends Item {
	private static final int TICKS_PER_ROUND = 8;

	private final int capacity;

	public MagazineItem(int capacity, Properties properties) {
		super(properties);
		this.capacity = capacity;
	}

	public Magazine magazine(ItemStack stack) {
		return stack.getOrDefault(BellumItems.MAGAZINE_CONTENTS, Magazine.empty(capacity));
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		Magazine magazine = magazine(stack);
		if (player.isSecondaryUseActive() ? magazine.isEmpty() : magazine.isFull() || rounds(player).isEmpty()) {
			return InteractionResult.PASS;
		}
		player.startUsingItem(hand);
		return InteractionResult.CONSUME;
	}

	private static ItemStack rounds(Player player) {
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (stack.getItem() instanceof CartridgeItem) {
				return stack;
			}
		}
		return ItemStack.EMPTY;
	}

	@Override
	public int getUseDuration(ItemStack stack, LivingEntity entity) {
		return 72000;
	}

	@Override
	public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int left) {
		int used = getUseDuration(stack, entity) - left;
		if (used % TICKS_PER_ROUND != TICKS_PER_ROUND - 1 || !(entity instanceof ServerPlayer player)) {
			return;
		}
		Magazine magazine = magazine(stack);
		if (player.isSecondaryUseActive()) {
			if (magazine.isEmpty()) {
				player.stopUsingItem();
				return;
			}
			player.getInventory().placeItemBackInInventory(new ItemStack(BellumItems.cartridge(magazine.top())));
			stack.set(BellumItems.MAGAZINE_CONTENTS, magazine.withoutTop());
		} else {
			ItemStack rounds = rounds(player);
			if (magazine.isFull() || rounds.isEmpty()) {
				player.stopUsingItem();
				return;
			}
			stack.set(BellumItems.MAGAZINE_CONTENTS, magazine.with(((CartridgeItem) rounds.getItem()).cartridge()));
			rounds.consume(1, player);
		}
		level.playSound(null, player, BellumSounds.ROUND_IN, SoundSource.PLAYERS, 0.5f, 0.95f + 0.1f * level.getRandom().nextFloat());
	}

	@Override
	public boolean allowComponentsUpdateAnimation(Player player, InteractionHand hand, ItemStack before, ItemStack after) {
		return before.getItem() != after.getItem();
	}

	/** As one feels it in the hand, not counted. */
	@Override
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {
		lines.accept(Component.translatable("bellum.magazine." + fullness(magazine(stack))).withStyle(ChatFormatting.GRAY));
	}

	/** empty, low, half, most or full. */
	public static String fullness(Magazine magazine) {
		float full = (float) magazine.rounds().size() / magazine.capacity();
		return full == 0 ? "empty" : full <= 0.34f ? "low" : full <= 0.67f ? "half" : full < 1 ? "most" : "full";
	}
}
