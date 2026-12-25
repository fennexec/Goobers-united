package dev.grimm.tides.patron;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Locale;

/**
 * The permanent stage stored on a Totem. Avatar is deliberately not listed: it is a temporary
 * state of an {@link #ACTIVE} Totem while the Soul of the End is in the ascension slot.
 */
public enum TotemStage {
	PASSIVE, UTILITY, ACTIVE;

	/** Saved by name, so stages can be added without renumbering old saves. */
	public static final Codec<TotemStage> CODEC = Codec.STRING.comapFlatMap(name -> {
		for (TotemStage stage : values()) {
			if (stage.id().equals(name)) {
				return DataResult.success(stage);
			}
		}
		return DataResult.error(() -> "Unknown totem stage " + name);
	}, TotemStage::id);

	public static final StreamCodec<ByteBuf, TotemStage> STREAM_CODEC =
			ByteBufCodecs.VAR_INT.map(i -> values()[i], TotemStage::ordinal);

	public String id() {
		return name().toLowerCase(Locale.ROOT);
	}

	public boolean atLeast(TotemStage other) {
		return compareTo(other) >= 0;
	}

	public Component displayName() {
		return Component.translatable("stage.tides." + id());
	}
}
