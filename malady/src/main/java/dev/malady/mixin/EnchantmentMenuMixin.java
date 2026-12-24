package dev.malady.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.malady.enchanting.EnchantingCost;
import dev.malady.enchanting.EnchantingProgress;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Enchanting costs materials and time instead of levels: a click starts the table, and it pays and enchants when the time is over. */
@Mixin(EnchantmentMenu.class)
abstract class EnchantmentMenuMixin extends AbstractContainerMenu implements EnchantingProgress {
	@Shadow
	@Final
	private Container enchantSlots;
	@Shadow
	@Final
	public int[] costs;

	@Unique
	private Player malady$player;
	/** The offer being worked on plus one; 0 for none, so that a client starts with "none". */
	@Unique
	private final DataSlot malady$working = DataSlot.standalone();
	@Unique
	private final DataSlot malady$progress = DataSlot.standalone();
	/** What is being enchanted, to notice when it is taken out or changed. */
	@Unique
	private ItemStack malady$item = ItemStack.EMPTY;
	@Unique
	private long malady$startedAt;
	/** Vanilla's own enchanting may run now. */
	@Unique
	private boolean malady$finishing;

	private EnchantmentMenuMixin(MenuType<?> type, int id) {
		super(type, id);
	}

	@Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/inventory/ContainerLevelAccess;)V", at = @At("TAIL"))
	private void malady$init(int id, Inventory inventory, ContainerLevelAccess access, CallbackInfo info) {
		malady$player = inventory.player;
		addDataSlot(malady$working);
		addDataSlot(malady$progress);
	}

	@Override
	public int malady$offer() {
		return malady$working.get() - 1;
	}

	@Override
	public int malady$percent() {
		return malady$progress.get();
	}

	@Inject(method = "clickMenuButton", at = @At("HEAD"), cancellable = true)
	private void malady$start(Player player, int offer, CallbackInfoReturnable<Boolean> info) {
		if (malady$finishing || offer < 0 || offer >= costs.length || player.hasInfiniteMaterials()) {
			return; // creative mode enchants at once
		}
		ItemStack item = enchantSlots.getItem(0);
		if (malady$offer() >= 0 || costs[offer] <= 0 || item.isEmpty() || !malady$canPay(offer)) {
			info.setReturnValue(false);
			return;
		}
		if (!player.level().isClientSide()) {
			malady$item = item.copy();
			malady$startedAt = player.level().getGameTime();
			malady$progress.set(0);
			malady$working.set(offer + 1);
		}
		info.setReturnValue(true);
	}

	/** The server calls this every tick while the menu is open, and sometimes in between. */
	@Override
	public void broadcastChanges() {
		if (malady$offer() >= 0 && !malady$finishing && !malady$player.level().isClientSide()) {
			malady$work();
		}
		super.broadcastChanges();
	}

	@Unique
	private void malady$work() {
		int offer = malady$offer();
		if (!ItemStack.matches(malady$item, enchantSlots.getItem(0)) || !malady$canPay(offer)) {
			malady$stop();
			return;
		}
		EnchantingCost cost = EnchantingCost.of(offer);
		long worked = malady$player.level().getGameTime() - malady$startedAt;
		if (worked < cost.ticks()) {
			malady$progress.set((int) (100 * worked / cost.ticks()));
			return;
		}
		malady$stop();
		int lapis = enchantSlots.getItem(1).getCount();
		malady$finishing = true;
		try {
			clickMenuButton(malady$player, offer);
		} finally {
			malady$finishing = false;
		}
		if (enchantSlots.getItem(1).getCount() < lapis) { // it did enchant
			cost.takeFromInventory(malady$player);
		}
	}

	@Unique
	private void malady$stop() {
		malady$working.set(0);
		malady$progress.set(0);
		malady$item = ItemStack.EMPTY;
	}

	@Unique
	private boolean malady$canPay(int offer) {
		return EnchantingCost.of(offer).canPay(malady$player, enchantSlots.getItem(1).getCount());
	}

	/** The lapis vanilla asks for and takes. */
	@ModifyVariable(method = "clickMenuButton", at = @At("STORE"), ordinal = 1)
	private int malady$lapis(int lapis) {
		return EnchantingCost.of(lapis - 1).lapis();
	}

	@ModifyExpressionValue(method = "clickMenuButton", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/player/Player;experienceLevel:I"))
	private int malady$noLevelsNeeded(int level) {
		return Integer.MAX_VALUE;
	}
}
