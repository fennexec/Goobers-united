package dev.bellum.client.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.bellum.gun.BellumItems;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.Magazine;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperty;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Lets the picture in the inventory show how a gun stands, and whether a magazine has rounds in it. */
public record GunLooks(Is is) implements ConditionalItemModelProperty {
	public enum Is implements StringRepresentable {
		OPEN("open"), MAGAZINE("magazine"), ROUNDS("rounds");

		static final Codec<Is> CODEC = StringRepresentable.fromEnum(Is::values);
		private final String name;

		Is(String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return name;
		}
	}

	public static final MapCodec<GunLooks> CODEC = Is.CODEC.fieldOf("is").xmap(GunLooks::new, GunLooks::is);

	@Override
	public boolean get(ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity holder, int seed, ItemDisplayContext context) {
		return switch (is) {
			case OPEN -> GunItem.state(stack).open();
			case MAGAZINE -> GunItem.state(stack).magazine().isPresent();
			case ROUNDS -> stack.get(BellumItems.MAGAZINE_CONTENTS) instanceof Magazine magazine && !magazine.isEmpty();
		};
	}

	@Override
	public MapCodec<GunLooks> type() {
		return CODEC;
	}
}
