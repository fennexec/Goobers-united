package dev.grimm.tides.ability;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.TidesSMP;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/** The attachments abilities keep on players and on their targets. */
public final class AbilityState {

	/** Used Thunderstep charges and when the next one returns. */
	public record Steps(int spent, long nextAt) {
		public static final Steps NONE = new Steps(0, 0);
		static final Codec<Steps> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.INT.fieldOf("spent").forGetter(Steps::spent),
				Codec.LONG.fieldOf("next_at").forGetter(Steps::nextAt)
		).apply(i, Steps::new));
		static final StreamCodec<ByteBuf, Steps> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, Steps::spent, ByteBufCodecs.VAR_LONG, Steps::nextAt, Steps::new);
	}

	/**
	 * Fenrir's hold on a target until the game time {@code until}. While the target is logged out
	 * the time left is kept in {@code paused} instead.
	 */
	public record Seized(long until, int paused, UUID hunter) {
		static final Codec<Seized> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.LONG.fieldOf("until").forGetter(Seized::until),
				Codec.INT.fieldOf("paused").forGetter(Seized::paused),
				UUIDUtil.STRING_CODEC.fieldOf("hunter").forGetter(Seized::hunter)
		).apply(i, Seized::new));
		static final StreamCodec<ByteBuf, Seized> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_LONG, Seized::until, ByteBufCodecs.VAR_INT, Seized::paused,
				UUIDUtil.STREAM_CODEC, Seized::hunter, Seized::new);
	}

	public static final AttachmentType<Windows> WINDOWS = AttachmentRegistry.create(TidesSMP.id("windows"),
			builder -> builder.syncWith(Windows.STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	public static final AttachmentType<Steps> STEPS = AttachmentRegistry.create(TidesSMP.id("steps"),
			builder -> builder.persistent(Steps.CODEC).copyOnDeath()
					.syncWith(Steps.STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	/** Everyone sees who is chained. */
	public static final AttachmentType<Seized> SEIZED = AttachmentRegistry.create(TidesSMP.id("seized"),
			builder -> builder.persistent(Seized.CODEC)
					.syncWith(Seized.STREAM_CODEC, AttachmentSyncPredicate.all()));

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
		return player.getAttachedOrElse(WINDOWS, Windows.NONE);
	}

	public static void set(Player player, Windows windows) {
		player.setAttached(WINDOWS, windows);
	}

	public static void init() {}
}
