package dev.nextech.mod.content.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.energy.StorageMode;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipProvider;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The {@code nextech:battery_claim} item component of a charged battery (docs/BATTERY_BANKS.md §3.1).
 * The server trusts only {@link #claim()}: the energy is held by the claim record in the device state
 * file, never by the item. {@code shownStored} and {@code shownMode} are a display snapshot for the
 * tooltip and are never read as energy or mode.
 *
 * @param claim       the claim id (a bearer reference to one redemption)
 * @param shownStored display only: the charge when the claim was issued, FE
 * @param shownMode   display only: the mode when the claim was issued
 */
public record BatteryClaim(UUID claim, long shownStored, StorageMode shownMode) implements TooltipProvider {
	private static final Codec<StorageMode> MODE = Codec.STRING.comapFlatMap(s -> {
		try {
			return DataResult.success(StorageMode.valueOf(s));
		} catch (IllegalArgumentException e) {
			return DataResult.error(() -> "unknown storage mode " + s);
		}
	}, StorageMode::name);

	/** Persistent codec. */
	public static final Codec<BatteryClaim> CODEC = RecordCodecBuilder.create(i -> i.group(
			UUIDUtil.STRING_CODEC.fieldOf("claim").forGetter(BatteryClaim::claim),
			Codec.LONG.optionalFieldOf("shown_stored", 0L).forGetter(BatteryClaim::shownStored),
			MODE.optionalFieldOf("shown_mode", StorageMode.BOTH).forGetter(BatteryClaim::shownMode)
	).apply(i, BatteryClaim::new));

	/** Network codec. */
	public static final StreamCodec<RegistryFriendlyByteBuf, BatteryClaim> STREAM_CODEC = StreamCodec.composite(
			UUIDUtil.STREAM_CODEC, BatteryClaim::claim,
			ByteBufCodecs.VAR_LONG, BatteryClaim::shownStored,
			ByteBufCodecs.STRING_UTF8.map(s -> {
				try {
					return StorageMode.valueOf(s);
				} catch (IllegalArgumentException e) {
					return StorageMode.BOTH;
				}
			}, StorageMode::name), BatteryClaim::shownMode,
			BatteryClaim::new);

	/** Validates. */
	public BatteryClaim {
		Objects.requireNonNull(claim, "claim");
		Objects.requireNonNull(shownMode, "shownMode");
	}

	@Override
	public void addToTooltip(Item.TooltipContext context, Consumer<Component> out, TooltipFlag flag, DataComponentGetter components) {
		// display only (§3.1): "71,000 FE · charge only — claimed on placement"
		out.accept(Component.literal(String.format(java.util.Locale.ROOT, "%,d FE", Math.max(0, shownStored))
				+ (shownMode == StorageMode.BOTH ? "" : " · " + BatteryBlockEntity.label(shownMode)) + " — claimed on placement")
				.withStyle(ChatFormatting.GRAY));
	}
}
