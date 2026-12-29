package dev.grimm.tides.equipment;

import com.mojang.serialization.Codec;
import dev.grimm.tides.TidesSMP;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/** Player data, saved with the player. */
public final class TidesAttachments {

	/** The Frames in the menu's Frame slots. */
	public static final AttachmentType<TidesEquipment> EQUIPMENT = AttachmentRegistry.create(
			TidesSMP.id("equipment"), builder -> builder
					.persistent(TidesEquipment.CODEC)
					.copyOnDeath()
					.syncWith(TidesEquipment.STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));
	/**
	 * The abilities learned and the ones chosen. Kept through death. Visible to everyone, because
	 * some show on others (the Arbiter's raised sword, the Farsight's quick bow).
	 */
	public static final AttachmentType<dev.grimm.tides.ability.Loadout> LOADOUT = AttachmentRegistry.create(
			TidesSMP.id("loadout"), builder -> builder
					.persistent(dev.grimm.tides.ability.Loadout.CODEC)
					.copyOnDeath()
					.syncWith(dev.grimm.tides.ability.Loadout.STREAM_CODEC, AttachmentSyncPredicate.all()));
	/** Game time until which the player is in combat. */
	public static final AttachmentType<Long> COMBAT_UNTIL = AttachmentRegistry.create(
			TidesSMP.id("combat_until"), builder -> builder
					.persistent(Codec.LONG)
					.syncWith(ByteBufCodecs.VAR_LONG, AttachmentSyncPredicate.targetOnly()));

	/** Lifesteal hearts. Absent for a player who has never gained or lost one. */
	public static final AttachmentType<Integer> HEARTS = AttachmentRegistry.create(
			TidesSMP.id("hearts"), builder -> builder
					.persistent(Codec.INT)
					.copyOnDeath()
					.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));

	/** Written by earlier versions; read once and removed. */
	public static final AttachmentType<Long> LAST_ATTACK = AttachmentRegistry.create(
			TidesSMP.id("last_attack"), builder -> builder
					.persistent(Codec.LONG)
					.copyOnDeath());

	/** Game time at which each ability, by ID, is ready again. */
	public static final AttachmentType<Map<ResourceLocation, Long>> COOLDOWNS = AttachmentRegistry.create(
			TidesSMP.id("cooldowns"), builder -> builder
					.persistent(Codec.unboundedMap(ResourceLocation.CODEC, Codec.LONG))
					.copyOnDeath()
					.syncWith(ByteBufCodecs.map(HashMap::new, ResourceLocation.STREAM_CODEC, ByteBufCodecs.VAR_LONG)
							.map(map -> (Map<ResourceLocation, Long>) map, HashMap::new), AttachmentSyncPredicate.targetOnly()));

	/** Resonance, 0 to the configured maximum. Not saved: it ends with logging out or dying. */
	public static final AttachmentType<Integer> RESONANCE = AttachmentRegistry.create(
			TidesSMP.id("resonance"), builder -> builder
					.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));

	/** Wounds taken by dying. Healed with Ash of Mending. */
	public static final AttachmentType<Integer> WOUNDS = AttachmentRegistry.create(
			TidesSMP.id("wounds"), builder -> builder
					.persistent(Codec.INT)
					.copyOnDeath()
					.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));

	private TidesAttachments() {}

	public static void init() {}
}
