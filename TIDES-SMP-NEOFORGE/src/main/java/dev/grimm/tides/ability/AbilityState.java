package dev.grimm.tides.ability;

import com.mojang.serialization.Codec;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.platform.AttachmentRegistry;
import dev.grimm.tides.platform.AttachmentSyncPredicate;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.player.Player;


/** The attachments abilities keep on players and on their targets. */
public final class AbilityState {

	public static final AttachmentType<Windows> WINDOWS = AttachmentRegistry.create(TidesSMP.id("windows"),
			builder -> builder.syncWith(Windows.STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	/** The Arbiter's sword-block charges, 0 to the maximum. Seen by the player for the HUD. */
	public static final AttachmentType<Integer> PARRIES = AttachmentRegistry.create(TidesSMP.id("parries"),
			builder -> builder.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));

	/** The Hermit's residue, 0 to 3, shown on the HUD. */
	public static final AttachmentType<Integer> RESIDUES = AttachmentRegistry.create(TidesSMP.id("residues"),
			builder -> builder.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.targetOnly()));

	/** The Wraith's last hostile kills, with what they carried, oldest first. Kept through death. */
	public static final AttachmentType<java.util.List<dev.grimm.tides.patron.abilities.Wraith.Fallen>> KILLS =
			AttachmentRegistry.create(TidesSMP.id("wraith_fallen"), builder -> builder
					.persistent(dev.grimm.tides.patron.abilities.Wraith.Fallen.CODEC.listOf()).copyOnDeath());

	/** Until when a Resonance in a Bottle shortens cooldowns, and an Attuned Soul quickens the Art gauge (game time). */
	public static final AttachmentType<Long> ELIXIR_COOLDOWN = AttachmentRegistry.create(TidesSMP.id("elixir_cooldown"),
			builder -> builder.persistent(Codec.LONG));
	public static final AttachmentType<Long> ELIXIR_CHARGE = AttachmentRegistry.create(TidesSMP.id("elixir_charge"),
			builder -> builder.persistent(Codec.LONG));

	private AbilityState() {}

	public static Windows windows(Player player) {
		return dev.grimm.tides.platform.Attach.get(player, WINDOWS, Windows.NONE);
	}

	public static void set(Player player, Windows windows) {
		dev.grimm.tides.platform.Attach.set(player, WINDOWS, windows);
	}

	public static void init() {}
}
