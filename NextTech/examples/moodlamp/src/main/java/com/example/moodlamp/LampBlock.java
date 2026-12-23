package com.example.moodlamp;

import com.mojang.serialization.MapCodec;
import dev.nextech.mod.device.DeviceHostBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** The lamp's block. What a player set is in the block state, so Minecraft saves it and shows it to everyone. */
public final class LampBlock extends DeviceHostBlock {
	/** Its colours; the names are the values of the "colour" feature. */
	public enum Colour implements StringRepresentable {
		WHITE, RED, GREEN, BLUE;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(java.util.Locale.ROOT);
		}
	}

	/** Switched on. */
	public static final BooleanProperty ON = BooleanProperty.create("on");
	/** On and supplied. */
	public static final BooleanProperty LIT = BooleanProperty.create("lit");
	public static final EnumProperty<Colour> COLOUR = EnumProperty.create("colour", Colour.class);

	private static final MapCodec<LampBlock> CODEC = simpleCodec(LampBlock::new);

	public LampBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(ON, true).setValue(LIT, false).setValue(COLOUR, Colour.WHITE));
	}

	@Override
	protected MapCodec<LampBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(ON, LIT, COLOUR);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new LampBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return level.isClientSide() ? null : createTickerHelper(type, MoodLamp.LAMP_ENTITY, (l, p, s, lamp) -> lamp.tick());
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.getBlockEntity(pos) instanceof LampBlockEntity lamp && !level.isClientSide()) {
			lamp.touch();
		}
		return InteractionResult.SUCCESS;
	}
}
