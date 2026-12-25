package dev.grimm.tides.block;

import dev.grimm.tides.content.TidesBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * A copy of the Totem in the shrine, for clients to draw. The real item is in the Domain record;
 * nothing here can be taken out.
 */
public class ShrineBlockEntity extends BlockEntity {

	private ItemStack shown = ItemStack.EMPTY;

	public ShrineBlockEntity(BlockPos pos, BlockState state) {
		super(TidesBlocks.SHRINE_ENTITY, pos, state);
	}

	public ItemStack shown() {
		return shown;
	}

	public void show(ItemStack totem) {
		if (ItemStack.matches(shown, totem) || level == null) {
			return;
		}
		shown = totem.copy();
		setChanged();
		level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.store("shown", ItemStack.OPTIONAL_CODEC, shown);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		shown = input.read("shown", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}

	@Override
	public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
		return saveWithoutMetadata(registries);
	}
}
