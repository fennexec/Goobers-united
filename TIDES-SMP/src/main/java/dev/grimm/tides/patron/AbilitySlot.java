package dev.grimm.tides.patron;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

import java.util.Locale;

/** The three loadout slots: a passive, a skill on R and an ultimate on V. Any ability fits only its own kind of slot. */
public enum AbilitySlot implements StringRepresentable {
	PASSIVE, UTILITY, ACTIVE;

	public static final Codec<AbilitySlot> CODEC = StringRepresentable.fromEnum(AbilitySlot::values);
	public static final StreamCodec<ByteBuf, AbilitySlot> STREAM_CODEC =
			ByteBufCodecs.VAR_INT.map(i -> values()[i], AbilitySlot::ordinal);

	@Override
	public String getSerializedName() {
		return name().toLowerCase(Locale.ROOT);
	}

	/** "Passive", "Skill (R)" or "Ultimate (V)". */
	public Component displayName() {
		return Component.translatable("slot.tides." + getSerializedName());
	}
}
