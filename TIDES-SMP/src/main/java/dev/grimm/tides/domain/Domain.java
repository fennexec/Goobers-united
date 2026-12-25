package dev.grimm.tides.domain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.UUID;

/**
 * One structure's Domain: charging until {@code established}. It belongs to the Totem with
 * {@code totemId}, wherever that Totem is, and never to another.
 */
public final class Domain {

	final Identifier structure;
	final ResourceKey<Level> dimension;
	final BlockPos pos;
	final UUID totemId;
	final UUID placer;
	/** The Totem item while it is inside the structure, otherwise empty. */
	ItemStack held;
	boolean established;
	/** Whether the structure was complete when last seen. An incomplete one gives no bonuses. */
	boolean intact;

	Domain(Identifier structure, ResourceKey<Level> dimension, BlockPos pos, UUID totemId, UUID placer,
			ItemStack held, boolean established, boolean intact) {
		this.structure = structure;
		this.dimension = dimension;
		this.pos = pos;
		this.totemId = totemId;
		this.placer = placer;
		this.held = held;
		this.established = established;
		this.intact = intact;
	}

	public UUID totemId() { return totemId; }
	public UUID placer() { return placer; }
	public BlockPos pos() { return pos; }
	public ResourceKey<Level> dimension() { return dimension; }
	public ItemStack held() { return held.copy(); }
	public boolean established() { return established; }
	public boolean intact() { return intact; }

	static final Codec<Domain> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Identifier.CODEC.fieldOf("structure").forGetter(d -> d.structure),
			Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(d -> d.dimension),
			BlockPos.CODEC.fieldOf("pos").forGetter(d -> d.pos),
			UUIDUtil.STRING_CODEC.fieldOf("totem").forGetter(d -> d.totemId),
			UUIDUtil.STRING_CODEC.fieldOf("placer").forGetter(d -> d.placer),
			ItemStack.OPTIONAL_CODEC.fieldOf("held").forGetter(d -> d.held),
			Codec.BOOL.fieldOf("established").forGetter(d -> d.established),
			Codec.BOOL.fieldOf("intact").forGetter(d -> d.intact)
	).apply(instance, Domain::new));
}
