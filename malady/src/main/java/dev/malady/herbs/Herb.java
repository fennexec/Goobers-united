package dev.malady.herbs;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/** Plants that help, and what a mortar makes of them. Worlds are saved with the ids: never rename one. */
public enum Herb implements StringRepresentable {
	FEVERFEW("feverfew", () -> Herbs.FEVERFEW, () -> Herbs.FEVERFEW_PASTE),
	THYME("thyme", () -> Herbs.THYME, () -> Herbs.THYME_PASTE),
	YARROW("yarrow", () -> Herbs.YARROW, () -> Herbs.YARROW_POULTICE),
	CALENDULA("calendula", () -> Herbs.CALENDULA, () -> Herbs.CALENDULA_SALVE);

	public static final StringRepresentable.EnumCodec<Herb> CODEC = StringRepresentable.fromEnum(Herb::values);

	private final String id;
	private final Supplier<Block> plant;
	private final Supplier<Item> remedy;

	Herb(String id, Supplier<Block> plant, Supplier<Item> remedy) {
		this.id = id;
		this.plant = plant;
		this.remedy = remedy;
	}

	@Override
	public String getSerializedName() {
		return id;
	}

	public Block plant() {
		return plant.get();
	}

	public Item remedy() {
		return remedy.get();
	}

	@Nullable
	public static Herb of(ItemStack stack) {
		for (Herb herb : values()) {
			if (stack.is(herb.plant().asItem())) {
				return herb;
			}
		}
		return null;
	}
}
