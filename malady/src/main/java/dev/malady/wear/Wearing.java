package dev.malady.wear;

import dev.malady.Malady;
import dev.malady.injury.Trauma;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** What players wear besides armor: for other mods to read, change and follow. Saved with the player and known to everyone near. */
public final class Wearing {
	/** Something that reads the vital signs of whoever wears it. Patient monitors and laptops need it, see {@link #measured}. */
	public static final TagKey<Item> MEASURES_VITALS = TagKey.create(Registries.ITEM, Malady.id("measures_vitals"));
	/** Keeps one's breath from others, and theirs from oneself. */
	public static final TagKey<Item> COVERS_BREATH = TagKey.create(Registries.ITEM, Malady.id("covers_breath"));

	/** Keeps the sun out of the eyes: no glare, and less of its heat. */
	public static final TagKey<Item> SHADES_EYES = TagKey.create(Registries.ITEM, Malady.id("shades_eyes"));

	@FunctionalInterface
	public interface Changed {
		/** On the server, when something was put on, taken off or changed. */
		void changed(ServerPlayer player, WearSlot slot, ItemStack before, ItemStack after);
	}

	public static final Event<Changed> CHANGED = EventFactory.createArrayBacked(Changed.class, listeners -> (player, slot, before, after) -> {
		for (Changed listener : listeners) {
			listener.changed(player, slot, before, after);
		}
	});

	// What falls on death is taken off before; the rest, with keepInventory, comes along
	private static final AttachmentType<Worn> WORN = AttachmentRegistry.create(Malady.id("worn"), builder -> builder
			.persistent(Worn.CODEC).copyOnDeath().syncWith(Worn.STREAM_CODEC, AttachmentSyncPredicate.all()));

	private Wearing() {
	}

	public static void register() {
		UseItemCallback.EVENT.register(Wearing::use);
		UseEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
			ItemStack stack = player.getItemInHand(hand);
			if (!(target instanceof Player patient) || !stack.has(Wearable.COMPONENT) || player.isSpectator() || Trauma.collapsed(player)
					|| !Trauma.collapsed(patient) && !patient.isSleeping() || free(patient, stack) == null) {
				return InteractionResult.PASS;
			}
			if (player instanceof ServerPlayer && patient instanceof ServerPlayer other) {
				Component name = stack.getHoverName();
				putOn(other, free(other, stack), stack.consumeAndReturn(1, player));
				player.displayClientMessage(Component.translatable("malady.wear.put_on", patient.getDisplayName(), name), true);
			}
			return InteractionResult.SUCCESS;
		});
	}

	// ------------------------------------------------------------------ reading, on both sides

	static Worn worn(Player player) {
		return player.getAttachedOrElse(WORN, Worn.NOTHING);
	}

	/** What is in a slot, or an empty stack. Do not change it, use {@link #set}. */
	public static ItemStack get(Player player, WearSlot slot) {
		return worn(player).get(slot);
	}

	/** Everything that is worn, in the order of the slots. */
	public static Map<WearSlot, ItemStack> all(Player player) {
		Worn worn = worn(player);
		if (worn.items().isEmpty()) {
			return Map.of();
		}
		Map<WearSlot, ItemStack> all = new LinkedHashMap<>();
		for (WearSlot slot : WearSlots.REGISTRY) {
			if (!worn.get(slot).isEmpty()) {
				all.put(slot, worn.get(slot));
			}
		}
		return all;
	}

	/** The first thing of a kind that is worn, or an empty stack. */
	public static ItemStack find(Player player, Predicate<ItemStack> which) {
		return worn(player).items().isEmpty() ? ItemStack.EMPTY : all(player).values().stream().filter(which).findFirst().orElse(ItemStack.EMPTY);
	}

	public static boolean wears(Player player, TagKey<Item> kind) {
		return !find(player, stack -> stack.is(kind)).isEmpty();
	}

	/** Whether something that works reads the vital signs of a player; an empty battery reads nothing. */
	public static boolean measured(Player player) {
		return !find(player, stack -> stack.is(MEASURES_VITALS) && SmartWatch.works(stack)).isEmpty();
	}

	public static boolean fits(ItemStack stack, WearSlot slot) {
		Wearable wearable = stack.get(Wearable.COMPONENT);
		return wearable != null && wearable.slots().contains(slot);
	}

	/** The first empty slot that something fits into, or null. */
	public static WearSlot free(Player player, ItemStack stack) {
		Wearable wearable = stack.get(Wearable.COMPONENT);
		return wearable == null ? null : wearable.slots().stream().filter(slot -> get(player, slot).isEmpty()).findFirst().orElse(null);
	}

	// ------------------------------------------------------------------ changing, on the server

	/** Puts one thing into a slot, whatever was there before; or empties it. */
	public static void set(ServerPlayer player, WearSlot slot, ItemStack stack) {
		Worn before = worn(player);
		ItemStack old = before.get(slot);
		if (ItemStack.matches(old, stack)) {
			return;
		}
		Worn after = before.with(slot, stack);
		player.setAttached(WORN, after);
		CHANGED.invoker().changed(player, slot, old, after.get(slot));
	}

	private static void putOn(ServerPlayer player, WearSlot slot, ItemStack stack) {
		set(player, slot, stack);
		sound(player, stack);
	}

	static void sound(Player player, ItemStack stack) {
		Wearable wearable = stack.get(Wearable.COMPONENT);
		if (wearable != null && !player.level().isClientSide() && !player.isSpectator()) {
			player.level().playSound(null, player.getX(), player.getY(), player.getZ(), wearable.sound(), SoundSource.PLAYERS, 0.8f, 1);
		}
	}

	/** Used from the hand it is put on, in a free slot or in place of what is in the first. */
	private static InteractionResult use(Player user, net.minecraft.world.level.Level level, InteractionHand hand) {
		ItemStack stack = user.getItemInHand(hand);
		Wearable wearable = stack.get(Wearable.COMPONENT);
		if (wearable == null || user.isSpectator() || Trauma.collapsed(user)) {
			return InteractionResult.PASS;
		}
		if (user instanceof ServerPlayer player) {
			WearSlot free = free(player, stack);
			WearSlot slot = free == null ? wearable.slots().getFirst() : free;
			ItemStack old = get(player, slot).copy();
			putOn(player, slot, stack.consumeAndReturn(1, player));
			if (old.isEmpty()) {
				return InteractionResult.SUCCESS;
			}
			if (player.getItemInHand(hand).isEmpty()) {
				player.setItemInHand(hand, old);
			} else if (!player.getInventory().add(old)) {
				player.drop(old, false);
			}
		}
		return InteractionResult.SUCCESS;
	}

	/** On death, unless the inventory is kept. */
	public static void dropAll(ServerPlayer player) {
		for (Map.Entry<WearSlot, ItemStack> each : List.copyOf(all(player).entrySet())) {
			ItemStack stack = each.getValue().copy();
			set(player, each.getKey(), ItemStack.EMPTY);
			if (!EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) {
				player.drop(stack, true, false);
			}
		}
	}
}
