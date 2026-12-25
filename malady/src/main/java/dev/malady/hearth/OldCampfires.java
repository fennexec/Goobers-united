package dev.malady.hearth;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.storage.TagValueInput;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Minecraft's own campfires are gone: no recipe, nobody sells them, and wherever one appears, in a village or an older world, it becomes one of split logs. */
public final class OldCampfires {
	private static final ResourceLocation WOOD = ResourceLocation.withDefaultNamespace("oak_log");
	/** Exchanged at the end of the tick, not while the block or chunk is being set. */
	private static final Map<ServerLevel, Set<BlockPos>> FOUND = new HashMap<>();

	private OldCampfires() {
	}

	static void register() {
		ServerChunkEvents.CHUNK_LOAD.register(OldCampfires::search);
		ServerTickEvents.END_WORLD_TICK.register(level -> {
			Set<BlockPos> found = FOUND.remove(level);
			if (found != null) {
				found.forEach(pos -> exchange(level, pos));
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> FOUND.clear());
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(entries -> {
			entries.getDisplayStacks().removeIf(OldCampfires::is);
			entries.getSearchTabStacks().removeIf(OldCampfires::is);
		});
		for (var trades : List.of(VillagerTrades.TRADES, VillagerTrades.EXPERIMENTAL_TRADES)) {
			Int2ObjectMap<VillagerTrades.ItemListing[]> levels = trades.get(VillagerProfession.FISHERMAN);
			if (levels != null) {
				levels.values().forEach(OldCampfires::sellWood);
			}
		}
	}

	static boolean is(BlockState state) {
		return state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE);
	}

	private static boolean is(ItemStack stack) {
		return stack.is(Items.CAMPFIRE) || stack.is(Items.SOUL_CAMPFIRE);
	}

	/** The wood for a campfire instead of the campfire. */
	private static void sellWood(VillagerTrades.ItemListing[] listings) {
		for (int i = 0; i < listings.length; i++) {
			VillagerTrades.ItemListing listing = listings[i];
			listings[i] = (trader, random) -> {
				MerchantOffer offer = listing.getOffer(trader, random);
				return offer == null || !is(offer.getResult()) ? offer : new MerchantOffer(offer.getItemCostA(), offer.getItemCostB(), SplitLog.of(WOOD).copyWithCount(Fuel.MOST), offer.getMaxUses(),
						offer.getXp(), offer.getPriceMultiplier());
			};
		}
	}

	/** Called when one is set. */
	public static void found(ServerLevel level, BlockPos pos) {
		FOUND.computeIfAbsent(level, key -> new LinkedHashSet<>()).add(pos.immutable());
	}

	static void search(ServerLevel level, LevelChunk chunk) {
		LevelChunkSection[] sections = chunk.getSections();
		for (int i = 0; i < sections.length; i++) {
			if (sections[i].hasOnlyAir() || !sections[i].maybeHas(OldCampfires::is)) {
				continue;
			}
			BlockPos corner = new BlockPos(chunk.getPos().getMinBlockX(), SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i)), chunk.getPos().getMinBlockZ());
			for (BlockPos in : BlockPos.betweenClosed(0, 0, 0, 15, 15, 15)) {
				if (is(sections[i].getBlockState(in.getX(), in.getY(), in.getZ()))) {
					found(level, corner.offset(in));
				}
			}
		}
	}

	/** What cooks on it goes on cooking. */
	private static void exchange(ServerLevel level, BlockPos pos) {
		if (level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ())) == null) {
			return; // found again when it is loaded
		}
		BlockState old = level.getBlockState(pos);
		if (!is(old)) {
			return;
		}
		CompoundTag food = level.getBlockEntity(pos) instanceof CampfireBlockEntity entity ? entity.saveCustomOnly(level.registryAccess()) : new CompoundTag();
		// Neighbours are left alone, they may not be loaded
		level.setBlock(pos, Hearths.CAMPFIRE.withPropertiesOf(old), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS);
		if (level.getBlockEntity(pos) instanceof CampfireSite.Entity fire) {
			fire.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), food));
			fire.fill(WOOD);
		}
	}
}
