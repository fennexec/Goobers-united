package dev.malady.hearth;

import dev.malady.Malady;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** A quarter of a log. Laid on the ground, four of them are a campfire. */
public final class SplitLog extends Item {
	private static final ResourceLocation OAK = ResourceLocation.withDefaultNamespace("oak_log");
	/** The log it is from, see {@link Woods}. */
	public static final DataComponentType<ResourceLocation> WOOD = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Malady.id("wood"),
			DataComponentType.<ResourceLocation>builder().persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC).build());

	public SplitLog(Properties properties) {
		super(properties.component(WOOD, OAK));
	}

	public static ResourceLocation wood(ItemStack stack) {
		return stack.getOrDefault(WOOD, OAK);
	}

	public static ItemStack of(ResourceLocation wood) {
		ItemStack stack = new ItemStack(Hearths.SPLIT_LOG);
		stack.set(WOOD, wood);
		return stack;
	}

	@Override
	public Component getName(ItemStack stack) {
		return Component.translatable("item.malady.split_log.of", Woods.log(wood(stack)).getName());
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Level level = context.getLevel();
		BlockPos clicked = context.getClickedPos();
		BlockPos place = level.getBlockState(clicked).canBeReplaced() ? clicked : clicked.relative(context.getClickedFace());
		if (context.getPlayer() == null || context.getHand() != InteractionHand.MAIN_HAND || !free(level, place) || !context.getPlayer().mayUseItemAt(place, Direction.UP, context.getItemInHand())
				|| !level.mayInteract(context.getPlayer(), place)) {
			return InteractionResult.PASS;
		}
		if (context.getPlayer() instanceof ServerPlayer player) {
			Direction facing = player.getDirection();
			Work.start(player, Work.Kind.LAY, place, () -> {
				ItemStack stack = player.getMainHandItem();
				if (free(level, place) && stack.getItem() instanceof SplitLog) {
					level.setBlockAndUpdate(place, Hearths.CAMPFIRE.defaultBlockState().setValue(CampfireSite.LIT, false).setValue(CampfireSite.FACING, facing));
					if (level.getBlockEntity(place) instanceof CampfireSite.Entity fire) {
						fire.lay(player, stack);
					}
				}
			});
		}
		return InteractionResult.SUCCESS;
	}

	private static boolean free(Level level, BlockPos place) {
		return level.getBlockState(place).canBeReplaced() && level.getFluidState(place).isEmpty() && level.getBlockState(place.below()).isFaceSturdy(level, place.below(), Direction.UP);
	}
}
