package dev.grimm.tides.equipment;

import com.mojang.serialization.Codec;
import dev.grimm.tides.TidesSMP;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/** Player data, saved with the player. */
public final class TidesAttachments {

	/** Visible to everyone, because others render the Totem above the player's head. */
	public static final AttachmentType<TidesEquipment> EQUIPMENT = AttachmentRegistry.create(
			TidesSMP.id("equipment"), builder -> builder
					.persistent(TidesEquipment.CODEC)
					.copyOnDeath()
					.syncWith(TidesEquipment.STREAM_CODEC, AttachmentSyncPredicate.all()));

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
	public static final AttachmentType<Map<Identifier, Long>> COOLDOWNS = AttachmentRegistry.create(
			TidesSMP.id("cooldowns"), builder -> builder
					.persistent(Codec.unboundedMap(Identifier.CODEC, Codec.LONG))
					.copyOnDeath()
					.syncWith(ByteBufCodecs.map(HashMap::new, Identifier.STREAM_CODEC, ByteBufCodecs.VAR_LONG)
							.map(map -> (Map<Identifier, Long>) map, HashMap::new), AttachmentSyncPredicate.targetOnly()));

	/** Deaths suffered while a Totem was equipped. It is never reset. */
	public static final AttachmentType<Integer> TOTEM_DEATHS = AttachmentRegistry.create(
			TidesSMP.id("totem_deaths"), builder -> builder
					.persistent(Codec.INT)
					.copyOnDeath());

	/** Set once the player has been given their first Totem. */
	public static final AttachmentType<Boolean> RECEIVED_TOTEM = AttachmentRegistry.create(
			TidesSMP.id("received_totem"), builder -> builder
					.persistent(Codec.BOOL)
					.copyOnDeath());

	/** Resonance, 0 to the configured maximum. Not saved: it ends with logging out or dying. */
	public static final AttachmentType<Integer> RESONANCE = AttachmentRegistry.create(
			TidesSMP.id("resonance"), builder -> builder
					.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));

	/** Wounds taken by dying. Healed with Ash of Mending at a Totem Shrine. */
	public static final AttachmentType<Integer> WOUNDS = AttachmentRegistry.create(
			TidesSMP.id("wounds"), builder -> builder
					.persistent(Codec.INT)
					.copyOnDeath()
					.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));

	private TidesAttachments() {}

	public static void init() {}
}
