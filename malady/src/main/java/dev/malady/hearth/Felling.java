package dev.malady.hearth;

import dev.malady.Malady;
import dev.malady.needs.Needs;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Felling trees with an axe, hole by hole, and splitting the logs. */
public final class Felling {
	private static final ResourceKey<DamageType> FALLING_TREE = ResourceKey.create(Registries.DAMAGE_TYPE, Malady.id("falling_tree"));
	private static final int HITS_TO_SPLIT = 2;
	private static final float EXERTION = 0.35f;

	private record Drop(BlockPos pos, ItemStack stack) {
	}

	private static final class Falling {
		final TreeFall fall;
		final List<BlockPos> logs;
		final List<Drop> drops;
		final BlockState wood;
		int left;

		Falling(TreeFall fall, List<BlockPos> logs, List<Drop> drops, BlockState wood) {
			this.fall = fall;
			this.logs = logs;
			this.drops = drops;
			this.wood = wood;
			this.left = fall.ticks();
		}
	}

	private static final Map<ServerLevel, List<Falling>> FALLING = new WeakHashMap<>();

	private Felling() {
	}

	static void register() {
		PayloadTypeRegistry.playC2S().register(ChopPayload.TYPE, ChopPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(FallPayload.TYPE, FallPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ChopPayload.TYPE, (payload, context) -> swing(context.player(), payload.log(), payload.side(), payload.hit()));
		ServerTickEvents.END_WORLD_TICK.register(Felling::tick);
		// What has not landed yet would be lost
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> FALLING.forEach((level, trees) -> trees.forEach(tree -> drop(level, tree))));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> FALLING.clear());
	}

	/** Whether an axe chops here instead of breaking the block: at trees, and from above at a log that stands alone. Not while sneaking. On both sides. */
	public static boolean chops(Player player, BlockPos pos, Direction side) {
		if (!player.getMainHandItem().is(ItemTags.AXES) || player.isShiftKeyDown() || player.isSpectator() || !player.mayBuild() || Trees.log(player.level(), pos) == null) {
			return false;
		}
		return side == Direction.UP && Trees.stands(player.level(), pos) || Trees.grows(player.level(), pos);
	}

	/** Hits for a trunk of one block. */
	static int hitsNeeded(ItemStack axe, BlockState log) {
		float speed = axe.getDestroySpeed(log); // wood 2, stone 4, iron 6, diamond 8
		return Mth.clamp(Math.round(9 - 0.55f * speed), 3, 8);
	}

	public static void swing(ServerPlayer player, BlockPos pos, Direction side, Vec3 hit) {
		Level level = player.level();
		if (!level.isLoaded(pos) || !player.canInteractWithBlock(pos, 1) || !level.mayInteract(player, pos) || !chops(player, pos, side)) {
			return;
		}
		boolean split = side == Direction.UP && Trees.stands(level, pos);
		Work.start(player, split ? Work.Kind.SPLIT : Work.Kind.CHOP, pos, () -> {
			if (chops(player, pos, side)) {
				hit(player, pos, side, hit, split);
			}
		});
	}

	private static void hit(ServerPlayer player, BlockPos pos, Direction side, Vec3 hit, boolean split) {
		ServerLevel level = player.level();
		BlockState log = Trees.log(level, pos);
		ItemStack axe = player.getMainHandItem();
		int needed = hitsNeeded(axe, log);
		if (!level.getBlockState(pos).is(Hearths.NOTCHED_LOG)) {
			level.setBlock(pos, Hearths.NOTCHED_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
			if (level.getBlockEntity(pos) instanceof NotchedLog.Entity fresh) {
				fresh.set(log);
			}
		}
		if (!(level.getBlockEntity(pos) instanceof NotchedLog.Entity notched)) {
			return;
		}
		axe.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
		Needs.exert(player, EXERTION);
		Vec3 at = Vec3.atLowerCornerOf(pos).add(hit);
		level.playSound(null, pos, Hearths.CHOP, SoundSource.BLOCKS, 1, 0.92f + 0.16f * level.random.nextFloat());
		level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Woods.inside(log.getBlock()).defaultBlockState()), at.x + 0.1 * side.getStepX(), at.y + 0.1 * side.getStepY(), at.z + 0.1 * side.getStepZ(),
				14, 0.08, 0.08, 0.08, 0.1);
		if (split) {
			notched.crack();
			if (notched.hits() >= HITS_TO_SPLIT) {
				split(level, pos, log);
			}
			return;
		}
		notched.chop(side, hit);
		for (int i = 0; i < 40; i++) {
			BlockPos above = pos.offset(level.random.nextInt(7) - 3, 1 + level.random.nextInt(9), level.random.nextInt(7) - 3);
			if (level.getBlockState(above).getBlock() instanceof net.minecraft.world.level.block.LeavesBlock && level.getBlockState(above.below()).isAir()) {
				level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, level.getBlockState(above)), above.getX() + 0.5, above.getY() - 0.05, above.getZ() + 0.5, 2, 0.3, 0, 0.3, 0);
			}
		}
		List<BlockPos> section = Trees.section(level, pos);
		int hits = section.stream().mapToInt(each -> level.getBlockEntity(each) instanceof NotchedLog.Entity other ? other.hits() : 0).sum();
		if (hits >= Math.round(needed * Mth.sqrt(section.size()))) {
			fell(level, pos, section, player.getYRot());
		}
	}

	/** Four quarters fly apart. */
	private static void split(ServerLevel level, BlockPos pos, BlockState log) {
		level.removeBlock(pos, false);
		level.playSound(null, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1, 0.8f);
		for (int i = 0; i < 4; i++) {
			int x = i % 2 * 2 - 1;
			int z = i / 2 * 2 - 1;
			ItemEntity piece = new ItemEntity(level, pos.getX() + 0.5 + 0.25 * x, pos.getY() + 0.3, pos.getZ() + 0.5 + 0.25 * z, SplitLog.of(Woods.of(log)), 0.07 * x, 0.16, 0.07 * z);
			piece.setPickUpDelay(12);
			level.addFreshEntity(piece);
		}
	}

	// ------------------------------------------------------------------ falling

	/** @param yaw where it falls to, in degrees as players turn */
	static void fell(ServerLevel level, BlockPos cut, List<BlockPos> section, float yaw) {
		Trees.Tree tree = Trees.find(level, cut);
		BlockState wood = Trees.log(level, cut);
		int height = tree.logs().stream().mapToInt(BlockPos::getY).max().orElse(cut.getY()) - cut.getY() + 1;
		float way = (yaw + 90) * Mth.DEG_TO_RAD;
		Vec3 middle = section.stream().map(Vec3::atBottomCenterOf).reduce(Vec3.ZERO, Vec3::add).scale(1.0 / section.size());
		double edge = section.size() > 1 ? 1 : 0.5;
		Vec3 foot = middle.add(edge * Mth.cos(way), 0, edge * Mth.sin(way));

		List<FallPayload.Part> parts = new ArrayList<>();
		List<Drop> drops = new ArrayList<>();
		for (List<BlockPos> all : List.of(tree.logs(), tree.leaves())) {
			for (BlockPos pos : all) {
				BlockState state = all == tree.logs() ? Trees.log(level, pos) : level.getBlockState(pos);
				parts.add(new FallPayload.Part(pos, state));
				Block.getDrops(state, level, pos, null).forEach(stack -> drops.add(new Drop(pos, stack)));
			}
		}
		for (BlockPos pos : tree.logs()) {
			for (Direction side : Direction.Plane.HORIZONTAL) {
				if (level.getBlockState(pos.relative(side)).getBlock() instanceof BeehiveBlock) {
					level.destroyBlock(pos.relative(side), true);
				}
			}
		}
		// All at once and silently, then vines, snow and cocoa notice
		parts.forEach(part -> level.setBlock(part.pos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
		parts.forEach(part -> {
			level.updateNeighborsAt(part.pos(), Blocks.AIR);
			Blocks.AIR.defaultBlockState().updateNeighbourShapes(level, part.pos(), Block.UPDATE_ALL);
		});

		TreeFall fall = new TreeFall(foot, way, lands(level, foot, way, height), height);
		FALLING.computeIfAbsent(level, key -> new ArrayList<>()).add(new Falling(fall, tree.logs(), drops, wood));
		FallPayload payload = new FallPayload(fall, parts.size() > 4000 ? parts.subList(0, 4000) : parts);
		PlayerLookup.around(level, foot, 128).forEach(player -> ServerPlayNetworking.send(player, payload));
		level.playSound(null, cut, Hearths.TREE_CREAK, SoundSource.BLOCKS, 2, 1);
	}

	/** The angle at which the trunk meets something. */
	private static float lands(ServerLevel level, Vec3 foot, float way, int height) {
		for (int degrees = 8; degrees < 130; degrees += 2) {
			float angle = degrees * Mth.DEG_TO_RAD;
			for (float up = 2; up <= height; up += 0.5f) {
				Vec3 at = foot.add(up * Mth.sin(angle) * Mth.cos(way), up * Mth.cos(angle) + 0.02, up * Mth.sin(angle) * Mth.sin(way));
				BlockPos pos = BlockPos.containing(at);
				if (level.isLoaded(pos) && level.getBlockState(pos).getCollisionShape(level, pos).toAabbs().stream().anyMatch(box -> box.move(pos).contains(at))) {
					return Math.max(degrees - 1, 8) * Mth.DEG_TO_RAD;
				}
			}
		}
		return 130 * Mth.DEG_TO_RAD;
	}

	private static void tick(ServerLevel level) {
		List<Falling> trees = FALLING.get(level);
		if (trees == null) {
			return;
		}
		for (Iterator<Falling> each = trees.iterator(); each.hasNext(); ) {
			Falling tree = each.next();
			if (--tree.left <= 0) {
				each.remove();
				land(level, tree);
			}
		}
		if (trees.isEmpty()) {
			FALLING.remove(level);
		}
	}

	private static void land(ServerLevel level, Falling tree) {
		TreeFall fall = tree.fall;
		Vec3 half = fall.turned(fall.foot().add(0, fall.height() / 2f, 0), fall.end());
		level.playSound(null, half.x, half.y, half.z, Hearths.TREE_FALL, SoundSource.BLOCKS, 3, 1.15f - 0.02f * Math.min(15, fall.height()));
		List<LivingEntity> hurt = new ArrayList<>();
		for (BlockPos log : tree.logs) {
			Vec3 at = fall.turned(Vec3.atCenterOf(log), fall.end());
			for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(at, 1.4, 1.8, 1.4))) {
				if (!hurt.contains(entity)) {
					hurt.add(entity);
					entity.hurtServer(level, level.damageSources().source(FALLING_TREE), Math.min(16, 3 + (float) at.distanceTo(fall.foot())));
				}
			}
		}
		drop(level, tree);
	}

	private static void drop(ServerLevel level, Falling tree) {
		for (Drop drop : tree.drops) {
			Vec3 at = tree.fall.turned(Vec3.atCenterOf(drop.pos), tree.fall.end());
			BlockPos pos = BlockPos.containing(at);
			for (int i = 0; i < 6 && level.isLoaded(pos) && !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty(); i++) {
				pos = pos.above();
			}
			Block.popResource(level, level.isLoaded(pos) ? pos : BlockPos.containing(tree.fall.foot()), drop.stack);
		}
	}
}
