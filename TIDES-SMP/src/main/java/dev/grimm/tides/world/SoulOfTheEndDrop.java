package dev.grimm.tides.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.data.SavedDataFiles;
import dev.grimm.tides.vfx.TidesMoments;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/** The first Ender Dragon killed in a world drops the only Soul of the End. */
public final class SoulOfTheEndDrop {

	/** Saved in {@code <world>/data/tides/soul.dat}. */
	public static final class State extends SavedData {
		private boolean dropped;

		private static final Codec<State> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.BOOL.fieldOf("dropped").forGetter(State::dropped)
		).apply(instance, dropped -> {
			State state = new State();
			state.dropped = dropped;
			return state;
		}));

		public boolean dropped() {
			return dropped;
		}

		public void setDropped(boolean value) {
			dropped = value;
			setDirty();
		}
	}

	private static final Identifier ID = TidesSMP.id("soul");
	public static final SavedDataType<State> TYPE = new SavedDataType<>(ID, State::new, State.CODEC, null);

	private SoulOfTheEndDrop() {}

	public static void init() {
		// If the record is unreadable, assume the Soul exists: a second one must never appear.
		ServerLifecycleEvents.SERVER_STARTED.register(server -> SavedDataFiles.load(server.getDataStorage(),
				server.getWorldPath(LevelResource.DATA), ID, TYPE, state -> state.setDropped(true)));
		// The dragon never goes through the usual death events. A killed dragon is removed as KILLED,
		// whether it was fought or removed by command.
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
			if (entity instanceof EnderDragon dragon && dragon.getRemovalReason() == Entity.RemovalReason.KILLED) {
				drop(level, dragon);
			}
		});
	}

	public static State state(MinecraftServer server) {
		return server.getDataStorage().computeIfAbsent(TYPE);
	}

	private static void drop(ServerLevel level, EnderDragon dragon) {
		State state = state(level.getServer());
		if (state.dropped()) {
			return;
		}
		Vec3 position = dragon.position();
		if (level.dimension() == Level.END) {
			// Beside the exit portal: an item falling into the portal would leave the End.
			BlockPos beside = dragon.getFightOrigin().offset(6, 0, 0);
			level.getChunkAt(beside);
			BlockPos surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, beside);
			if (surface.getY() > level.getMinY()) {
				position = Vec3.atBottomCenterOf(surface);
			}
		}
		ItemEntity soul = new ItemEntity(level, position.x, position.y, position.z,
				new ItemStack(TidesContent.SOUL_OF_THE_END), 0, 0, 0);
		// The only one of its kind must not despawn before anyone reaches it.
		soul.setUnlimitedLifetime();
		if (level.addFreshEntity(soul)) {
			state.setDropped(true);
			state.setDirty();
			level.getServer().getDataStorage().scheduleSave();
			TidesMoments.soulRises(level, position);
			TidesSMP.LOGGER.info("The Soul of the End dropped at {}", position);
		}
	}
}
