package dev.malady.hearth;

import dev.malady.Malady;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.util.List;

/** What fireplaces and chimneys have in common: they are made of a block that was there before, and look and break like it. */
abstract class Masonry extends BaseEntityBlock {
	static final TagKey<Block> MATERIALS = TagKey.create(Registries.BLOCK, Malady.id("fireplace_materials"));

	Masonry(Properties properties) {
		super(properties);
	}

	abstract static class Entity extends BlockEntity {
		private BlockState material = Blocks.STONE_BRICKS.defaultBlockState();

		Entity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
			super(type, pos, state);
		}

		public BlockState material() {
			return material;
		}

		void make(BlockState material) {
			this.material = material;
			changed();
		}

		void changed() {
			setChanged();
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), UPDATE_ALL);
		}

		@Override
		protected void saveAdditional(ValueOutput output) {
			super.saveAdditional(output);
			output.store("material", BlockState.CODEC, material);
		}

		@Override
		protected void loadAdditional(ValueInput input) {
			super.loadAdditional(input);
			material = input.read("material", BlockState.CODEC).orElse(Blocks.STONE_BRICKS.defaultBlockState());
			Hearths.redraw(this);
		}

		@Override
		public Packet<ClientGamePacketListener> getUpdatePacket() {
			return ClientboundBlockEntityDataPacket.create(this);
		}

		@Override
		public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
			return saveCustomOnly(registries);
		}
	}

	static BlockState material(BlockGetter level, BlockPos pos) {
		return level.getBlockEntity(pos) instanceof Entity made ? made.material : Blocks.STONE_BRICKS.defaultBlockState();
	}

	@Override
	protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
		return material(level, pos).getDestroyProgress(player, level, pos);
	}

	/** As the material breaks; it would need the right tool too. */
	@Override
	protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
		return builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof Entity made ? made.material.getDrops(builder) : List.of();
	}

	@Override
	protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean data) {
		return new ItemStack(material(level, pos).getBlock());
	}
}
