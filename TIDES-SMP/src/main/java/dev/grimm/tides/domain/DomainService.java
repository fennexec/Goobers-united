package dev.grimm.tides.domain;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.block.ShrineBlock;
import dev.grimm.tides.block.ShrineBlockEntity;
import dev.grimm.tides.config.TidesConfig;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import dev.grimm.tides.content.TidesComponents;
import dev.grimm.tides.data.SavedDataFiles;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.vfx.TidesMoments;
import net.minecraft.world.phys.Vec3;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.util.Iterator;
import java.util.Optional;
import java.util.UUID;

/**
 * Establishing Domains and finding whether a player stands in the one belonging to their Totem.
 *
 * <p>Charging counts only server ticks on which the structure was loaded, complete and holding the
 * Totem. Anything else, including a restart, starts the five minutes again.</p>
 */
public final class DomainService {

	public static final int CHARGE_TICKS = 5 * 60 * 20;
	public static final double RADIUS = 64;
	private static final int CHARGE_PULSE_TICKS = 40;
	/** Share by which ability cooldowns (not Soul cooldowns) are shortened inside a Domain. */
	public static final double COOLDOWN_REDUCTION = 0.10;

	public enum PlaceResult { SUCCESS, NOT_A_TOTEM, INCOMPLETE, OCCUPIED, TOTEM_HAS_DOMAIN }

	private DomainService() {}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> SavedDataFiles.load(server.getDataStorage(),
				server.getWorldPath(LevelResource.DATA), DomainStorage.TYPE.id(), DomainStorage.TYPE, storage -> {}));
		ServerTickEvents.END_SERVER_TICK.register(DomainService::tick);
		AbilityService.COOLDOWN_MODIFIER.register((player, ability, ticks) -> isInOwnDomain(player)
				? reduced(ticks, COOLDOWN_REDUCTION) : ticks);
	}

	static int reduced(int ticks, double reduction) {
		return (int) Math.ceil(ticks * (1 - reduction));
	}

	/** Ticks of charging so far. */
	public static int progress(MinecraftServer server, UUID totemId) {
		return storage(server).progress.getOrDefault(totemId, 0);
	}

	public static int chargeTicks() {
		return Math.max(1, TidesConfig.get().domain.chargeSeconds * 20);
	}

	/** Bring a Totem Shrine's appearance into line with its Domain record. */
	public static void refresh(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof ShrineBlockEntity shrine)) {
			return;
		}
		Domain domain = at(storage(level.getServer()), level, pos).orElse(null);
		shrine.show(domain == null ? ItemStack.EMPTY : domain.held);
		int charge = domain == null ? 0 : domain.established ? 2 : 1;
		for (int part = 0; part < ShrineBlock.HEIGHT; part++) {
			BlockState state = level.getBlockState(pos.above(part));
			if (state.getBlock() instanceof ShrineBlock && state.getValue(ShrineBlock.CHARGE) != charge) {
				level.setBlock(pos.above(part), state.setValue(ShrineBlock.CHARGE, charge), Block.UPDATE_CLIENTS);
			}
		}
	}

	public static DomainStorage storage(MinecraftServer server) {
		return server.getDataStorage().computeIfAbsent(DomainStorage.TYPE);
	}

	/** Put one Totem from {@code stack} into the structure at {@code pos} and start charging. */
	public static PlaceResult place(ServerPlayer player, BlockPos pos, Identifier structureId, ItemStack stack) {
		ServerLevel level = player.level();
		if (!(stack.getItem() instanceof TotemItem)) {
			return PlaceResult.NOT_A_TOTEM;
		}
		DomainStructure structure = DomainStructures.get(structureId);
		if (structure == null || !level.isLoaded(pos) || !structure.isComplete(level, pos)) {
			return PlaceResult.INCOMPLETE;
		}
		DomainStorage storage = storage(level.getServer());
		if (at(storage, level, pos).isPresent()) {
			return PlaceResult.OCCUPIED;
		}
		UUID totemId = stack.get(TidesComponents.TOTEM_ID);
		if (totemId != null && storage.domains.stream().anyMatch(d -> d.totemId.equals(totemId))) {
			return PlaceResult.TOTEM_HAS_DOMAIN;
		}
		ItemStack held = stack.copyWithCount(1);
		UUID id = totemId != null ? totemId : UUID.randomUUID();
		held.set(TidesComponents.TOTEM_ID, id);
		stack.shrink(1);
		storage.domains.add(new Domain(structureId, level.dimension(), pos.immutable(), id, player.getUUID(),
				held, false, true));
		storage.progress.remove(id);
		changed(level.getServer(), storage);
		return PlaceResult.SUCCESS;
	}

	/**
	 * Take the Totem back out. Only the player who put it in can. Before the Domain is established
	 * this cancels it; afterwards the Domain stays, bound to the same Totem.
	 *
	 * @return the Totem, or an empty stack
	 */
	public static ItemStack retrieve(ServerPlayer player, BlockPos pos) {
		ServerLevel level = player.level();
		DomainStorage storage = storage(level.getServer());
		Domain domain = at(storage, level, pos).orElse(null);
		if (domain == null || domain.held.isEmpty() || !domain.placer.equals(player.getUUID())) {
			return ItemStack.EMPTY;
		}
		ItemStack totem = domain.held;
		domain.held = ItemStack.EMPTY;
		if (!domain.established) {
			storage.domains.remove(domain);
		}
		storage.progress.remove(domain.totemId);
		changed(level.getServer(), storage);
		return totem;
	}

	public static Optional<Domain> at(DomainStorage storage, ServerLevel level, BlockPos pos) {
		return storage.domains.stream()
				.filter(d -> d.dimension.equals(level.dimension()) && d.pos.equals(pos)).findFirst();
	}

	/** True if the player is within the radius of the established Domain of their equipped Totem. */
	public static boolean isInOwnDomain(ServerPlayer player) {
		UUID totemId = EquipmentService.equipment(player).totem().get(TidesComponents.TOTEM_ID);
		return totemId != null && storage(player.level().getServer()).domains.stream().anyMatch(d ->
				d.totemId.equals(totemId) && d.established && d.intact
						&& d.dimension.equals(player.level().dimension())
						&& d.pos.closerToCenterThan(player.position(), RADIUS));
	}

	/** Advance charging and notice broken structures. Runs once per server tick. */
	public static void tick(MinecraftServer server) {
		DomainStorage storage = storage(server);
		if (server.getTickCount() % 10 == 0) {
			for (Domain domain : storage.domains) {
				ServerLevel level = server.getLevel(domain.dimension);
				if (level != null) {
					refresh(level, domain.pos);
				}
			}
		}
		for (Iterator<Domain> iterator = storage.domains.iterator(); iterator.hasNext();) {
			Domain domain = iterator.next();
			ServerLevel level = server.getLevel(domain.dimension);
			DomainStructure structure = DomainStructures.get(domain.structure);
			if (level == null || structure == null || !level.isLoaded(domain.pos)) {
				// Cannot be checked: an interruption, though an established Domain keeps its state.
				storage.progress.remove(domain.totemId);
				continue;
			}
			boolean complete = structure.isComplete(level, domain.pos);
			if (complete != domain.intact) {
				domain.intact = complete;
				changed(server, storage);
			}
			if (!complete) {
				storage.progress.remove(domain.totemId);
				if (!domain.held.isEmpty()) {
					// The Totem falls out of the broken structure; it is never lost.
					eject(level, domain);
					changed(server, storage);
				}
				if (!domain.established && domain.held.isEmpty()) {
					iterator.remove();
					changed(server, storage);
				}
				continue;
			}
			if (domain.established || domain.held.isEmpty()) {
				continue;
			}
			int progress = storage.progress.merge(domain.totemId, 1, Integer::sum);
			if (progress % CHARGE_PULSE_TICKS == 1) {
				TidesMoments.domainCharging(level, Vec3.atCenterOf(domain.pos));
			}
			if (progress >= chargeTicks()) {
				domain.established = true;
				storage.progress.remove(domain.totemId);
				changed(server, storage);
				TidesMoments.domainEstablished(level, Vec3.atCenterOf(domain.pos));
				ServerPlayer placer = server.getPlayerList().getPlayer(domain.placer);
				if (placer != null) {
					placer.sendSystemMessage(net.minecraft.network.chat.Component
							.translatable("message.tides.domain_established"));
				}
			}
		}
	}

	private static void eject(ServerLevel level, Domain domain) {
		ItemEntity item = new ItemEntity(level, domain.pos.getX() + 0.5, domain.pos.getY() + 1,
				domain.pos.getZ() + 0.5, domain.held);
		item.setDefaultPickUpDelay();
		if (level.addFreshEntity(item)) {
			domain.held = ItemStack.EMPTY;
		}
	}

	private static void changed(MinecraftServer server, DomainStorage storage) {
		storage.setDirty();
		server.getDataStorage().scheduleSave();
	}
}
