package dev.grimm.tides.mythic;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.data.SavedDataFiles;
import dev.grimm.tides.platform.ServerEntityEvents;
import dev.grimm.tides.platform.ServerLifecycleEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import dev.grimm.tides.platform.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Which unique Frames already exist in this world, saved to {@code <world>/data/tides/mythics.dat}.
 * Whatever eventually hands out Frames must get them from {@link #claim}.
 */
public class MythicLedger extends SavedData {

	private static final ResourceLocation ID = TidesSMP.id("mythics");

	private final Set<ResourceLocation> claimed = new HashSet<>();
	/** Set if the record was unreadable: then nothing more is handed out, to avoid duplicates. */
	private boolean closed;

	private static final Codec<MythicLedger> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ResourceLocation.CODEC.listOf().fieldOf("claimed").forGetter(ledger -> List.copyOf(ledger.claimed)),
			Codec.BOOL.fieldOf("closed").forGetter(ledger -> ledger.closed)
	).apply(instance, (claimed, closed) -> {
		MythicLedger ledger = new MythicLedger();
		ledger.claimed.addAll(claimed);
		ledger.closed = closed;
		return ledger;
	}));

	public static final SavedDataType<MythicLedger> TYPE = new SavedDataType<>(ID, MythicLedger::new, CODEC, null);

	@Override
	public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag,
			net.minecraft.core.HolderLookup.Provider registries) {
		return TYPE.save(this, tag, registries);
	}

	public static void init() {
		// A dropped Mythic waits to be picked up however long that takes.
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof ItemEntity item && Mythics.isMythic(item.getItem())) {
				item.setUnlimitedLifetime();
			}
		});
		ServerLifecycleEvents.SERVER_STARTED.register(server -> SavedDataFiles.load(dev.grimm.tides.platform.DataStorage.of(server),
				dev.grimm.tides.platform.DataStorage.folder(server), ID, TYPE, ledger -> {
					ledger.closed = true;
					ledger.setDirty();
				}));
	}

	public static boolean isClaimed(MinecraftServer server, FrameItem frame) {
		MythicLedger ledger = dev.grimm.tides.platform.DataStorage.of(server).computeIfAbsent(TYPE);
		return ledger.closed || ledger.claimed.contains(BuiltInRegistries.ITEM.getKey(frame));
	}

	/** Let this Frame be made again, for a world whose only one is gone for good. */
	public static void release(MinecraftServer server, FrameItem frame) {
		MythicLedger ledger = dev.grimm.tides.platform.DataStorage.of(server).computeIfAbsent(TYPE);
		if (ledger.claimed.remove(BuiltInRegistries.ITEM.getKey(frame))) {
			ledger.setDirty();
			dev.grimm.tides.platform.DataStorage.of(server).scheduleSave();
		}
	}

	/** The Frame these crafting ingredients would make, if any. */
	public static Optional<FrameItem> craftedFrame(ServerLevel level, CraftingInput input) {
		return level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level)
				.map(recipe -> recipe.value().assemble(input, level.registryAccess()).getItem())
				.filter(FrameItem.class::isInstance).map(FrameItem.class::cast);
	}

	/** The one stack of this Frame, or nothing if it already exists in this world. */
	public static Optional<ItemStack> claim(MinecraftServer server, FrameItem frame) {
		MythicLedger ledger = dev.grimm.tides.platform.DataStorage.of(server).computeIfAbsent(TYPE);
		if (ledger.closed || !ledger.claimed.add(BuiltInRegistries.ITEM.getKey(frame))) {
			return Optional.empty();
		}
		ledger.setDirty();
		dev.grimm.tides.platform.DataStorage.of(server).scheduleSave();
		return Optional.of(frame.getDefaultInstance());
	}
}
