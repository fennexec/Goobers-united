package dev.nextech.mod.content.network;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.device.DeviceId;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipProvider;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The {@code nextech:carried_laptop} item component of a picked-up laptop (docs/COMPUTER_SYSTEM.md §2.13).
 * The laptop itself stays in the world's files; the item only names it and holds the ticket that places it
 * once. Name and charge are for the tooltip, the windows for its desktop: none is trusted.
 *
 * @param device  the laptop's device id
 * @param ticket  the ticket (void once used, or once the laptop was picked up again)
 * @param name    display only: its name
 * @param percent display only: its battery charge, percent
 * @param desk    the windows left open ({@code WindowManager.layout()})
 */
public record CarriedLaptop(UUID device, UUID ticket, String name, int percent, String desk) implements TooltipProvider {
	private static final int MAX_DESK = 2048;

	/** Persistent codec. */
	public static final Codec<CarriedLaptop> CODEC = RecordCodecBuilder.create(i -> i.group(
			UUIDUtil.STRING_CODEC.fieldOf("device").forGetter(CarriedLaptop::device),
			UUIDUtil.STRING_CODEC.fieldOf("ticket").forGetter(CarriedLaptop::ticket),
			Codec.STRING.optionalFieldOf("name", "").forGetter(CarriedLaptop::name),
			Codec.INT.optionalFieldOf("percent", 0).forGetter(CarriedLaptop::percent),
			Codec.STRING.optionalFieldOf("desk", "").forGetter(CarriedLaptop::desk)
	).apply(i, CarriedLaptop::new));

	/** Network codec. */
	public static final StreamCodec<ByteBuf, CarriedLaptop> STREAM_CODEC = StreamCodec.composite(
			UUIDUtil.STREAM_CODEC, CarriedLaptop::device,
			UUIDUtil.STREAM_CODEC, CarriedLaptop::ticket,
			ByteBufCodecs.STRING_UTF8, CarriedLaptop::name,
			ByteBufCodecs.VAR_INT, CarriedLaptop::percent,
			ByteBufCodecs.STRING_UTF8, CarriedLaptop::desk,
			CarriedLaptop::new);

	/** Validates; overlong display values are cut, never rejected (an item must not be lost over them). */
	public CarriedLaptop {
		Objects.requireNonNull(device, "device");
		Objects.requireNonNull(ticket, "ticket");
		name = LaptopBlockEntity.clean(name, LaptopState.MAX_HOSTNAME);
		percent = Math.clamp(percent, 0, 100);
		desk = desk.length() > MAX_DESK ? "" : desk;
	}

	/**
	 * The item of a stowed laptop.
	 *
	 * @param id     the laptop
	 * @param ticket its ticket
	 * @param state  its state
	 * @param desk   the windows left open
	 * @return the item
	 */
	public static ItemStack item(DeviceId id, UUID ticket, LaptopState state, String desk) {
		ItemStack stack = new ItemStack(NetworkContent.LAPTOP);
		stack.set(NetworkContent.CARRIED_LAPTOP, of(id, ticket, state, desk));
		return stack;
	}

	static CarriedLaptop of(DeviceId id, UUID ticket, LaptopState state, String desk) {
		return new CarriedLaptop(id.uuid(), ticket, LaptopBlockEntity.nameOf(id, state), (int) (state.stored() * 100 / LaptopBlockEntity.CAPACITY), desk);
	}

	@Override
	public void addToTooltip(Item.TooltipContext context, Consumer<Component> out, TooltipFlag flag, DataComponentGetter components) {
		out.accept(Component.literal(name).withStyle(ChatFormatting.AQUA));
		out.accept(Component.literal("Battery " + percent + "%").withStyle(ChatFormatting.GRAY));
		out.accept(Component.literal("In the air: open. On a block: place").withStyle(ChatFormatting.DARK_GRAY));
	}
}
